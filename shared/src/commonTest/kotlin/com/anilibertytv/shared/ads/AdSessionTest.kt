package com.anilibertytv.shared.ads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Проигрыватель для тестов: сам ролик «проигрывает» тест через [emit]. */
private class FakePlayer(val log: MutableList<String>) : AdCreativePlayer {
    var events: ((CreativeEvent) -> Unit)? = null
    lateinit var media: MediaFile
    override fun load(media: MediaFile, events: (CreativeEvent) -> Unit) { this.media = media; this.events = events; log += "load ${media.url}" }
    override fun start() { log += "start" }
    override fun pause() { log += "pause"; events?.invoke(CreativeEvent.Paused) }
    override fun resume() { log += "resume"; events?.invoke(CreativeEvent.Playing) }
    override fun stop() { log += "stop" }
    override fun destroy() { log += "destroy" }
    fun emit(e: CreativeEvent) = events?.invoke(e)
}

@OptIn(ExperimentalCoroutinesApi::class)
class AdSessionTest {
    private val fired = mutableListOf<String>()
    private val log = mutableListOf<String>()
    private val players = mutableListOf<FakePlayer>()

    private fun TestScope.session(docs: Map<String, String>, slow: Set<String> = emptySet(), scope: CoroutineScope = backgroundScope) = AdSession(
        scope = scope,
        tagUrl = "https://al.test/manifest.xml",
        fetch = { url ->
            if (url in slow) delay(60_000)
            docs[url] ?: error("404 $url")
        },
        fire = { fired += it },
        createPlayer = { FakePlayer(log).also { players += it } },
        canPlay = { it == "video/mp4" || Vast.isHls(it) },
        preferredWidth = 1920,
        macros = MacroContext(domain = "anilibria.top"),
    )

    /** Проиграть текущий ролик до конца: загрузка, кадры, время по секунде. */
    private fun TestScope.playThrough(p: FakePlayer, duration: Double, upTo: Double = duration) {
        p.emit(CreativeEvent.Loaded(duration))
        p.emit(CreativeEvent.Playing)
        var t = 0.0
        while (t < upTo) { t += 1.0; p.emit(CreativeEvent.Time(t, duration)); advanceTimeBy(1_000) }
        if (upTo >= duration) p.emit(CreativeEvent.Ended)
        runCurrent()
    }

    @Test fun waterfallPlaysFirstWorkingAd() = runTest {
        val s = session(
            mapOf(
                "https://al.test/manifest.xml" to vast(wrapper("A", "https://net1.test/v"), wrapper("B", "https://net2.test/v")),
                // первая сеть ничего не дала
                "https://net1.test/v" to vast(),
                "https://net2.test/v" to vast(inline("n2")),
            ),
        )
        val outcome = async { s.run() }
        runCurrent()
        val p = players.single()
        assertEquals("https://cdn.test/ad-720.mp4", p.media.url)
        assertTrue(fired.any { it.startsWith("https://al.test/err?A&c=303") }, fired.toString())
        playThrough(p, 20.0)
        assertEquals(AdOutcome.Completed, outcome.await())
        // impression обёртки AniLiberty и сети, старт, квартили, прогресс, конец — по разу
        for (u in listOf("https://al.test/show?B", "https://t.test/imp?n2", "https://t.test/start?n2", "https://t.test/q1?n2",
            "https://t.test/mid?n2", "https://t.test/q3?n2", "https://t.test/p5?n2", "https://t.test/complete?n2")) {
            assertEquals(1, fired.count { it == u }, "$u: $fired")
        }
        // одно объявление водопада — дальше обёртки не запрашиваются
        assertEquals(1, players.size)
        assertEquals(AdState(), s.state.value)
    }

    @Test fun skipAfterCountdown() = runTest {
        val s = session(mapOf("https://al.test/manifest.xml" to vast(inline("x", duration = "00:00:30", skip = "00:00:05"))))
        val outcome = async { s.run() }
        runCurrent()
        val p = players.single()
        p.emit(CreativeEvent.Loaded(30.0))
        p.emit(CreativeEvent.Playing)
        assertEquals(5, s.state.value.secondsUntilSkippable)
        assertEquals(false, s.state.value.loading)
        repeat(3) { p.emit(CreativeEvent.Time(it + 1.0, 30.0)) }
        assertEquals(2, s.state.value.secondsUntilSkippable)
        s.skip() // ещё нельзя
        assertTrue(!s.state.value.skippable)
        repeat(2) { p.emit(CreativeEvent.Time(it + 4.0, 30.0)) }
        assertTrue(s.state.value.skippable)
        assertNull(s.state.value.secondsUntilSkippable)
        s.skip()
        assertEquals(AdOutcome.Skipped, outcome.await())
        assertTrue("https://t.test/skip?x" in fired)
        assertTrue("https://t.test/complete?x" !in fired)
    }

    @Test fun podPlaysInSequence() = runTest {
        val s = session(
            mapOf(
                "https://al.test/manifest.xml" to vast(wrapper("A", "https://net.test/pod", attrs = """ allowMultipleAds="true"""")),
                "https://net.test/pod" to vast(inline("p2", sequence = 2), inline("p1", sequence = 1), inline("p3", sequence = 3)),
            ),
        )
        val outcome = async { s.run() }
        runCurrent()
        assertEquals(AdPod(1, 3), s.state.value.pod)
        playThrough(players[0], 10.0)
        assertEquals(AdPod(2, 3), s.state.value.pod)
        assertEquals(true, s.state.value.loading)
        playThrough(players[1], 10.0)
        assertEquals(AdPod(3, 3), s.state.value.pod)
        playThrough(players[2], 10.0)
        assertEquals(AdOutcome.Completed, outcome.await())
        assertEquals(listOf("p1", "p2", "p3"), fired.filter { it.startsWith("https://t.test/complete?") }.map { it.substringAfter('?') })
    }

    @Test fun brokenFileFallsBackToNext() = runTest {
        val s = session(
            mapOf(
                "https://al.test/manifest.xml" to vast(inline("f", files = """
                    <MediaFile type="video/mp4" width="1920"><![CDATA[https://cdn.test/broken.mp4]]></MediaFile>
                    <MediaFile type="video/mp4" width="1280"><![CDATA[https://cdn.test/ok.mp4]]></MediaFile>""")),
            ),
        )
        val outcome = async { s.run() }
        runCurrent()
        players[0].emit(CreativeEvent.Failed(VastError.FILE_NOT_FOUND))
        runCurrent()
        // запасной файл того же объявления: ошибку первого не отправляем
        assertTrue(fired.none { it.startsWith("https://t.test/err?f") }, fired.toString())
        assertEquals("https://cdn.test/ok.mp4", players[1].media.url)
        playThrough(players[1], 10.0)
        assertEquals(AdOutcome.Completed, outcome.await())
        assertEquals(1, fired.count { it == "https://t.test/imp?f" })
    }

    @Test fun nothingPlayableFails() = runTest {
        val s = session(
            mapOf(
                "https://al.test/manifest.xml" to vast(wrapper("A", "https://dead.test/v"), wrapper("B", "https://net.test/v")),
                "https://net.test/v" to vast(inline("v", files = """<MediaFile type="video/webm"><![CDATA[https://cdn.test/a.webm]]></MediaFile>""")),
            ),
        )
        assertEquals(AdOutcome.Failed, s.run())
        assertTrue(fired.any { it == "https://al.test/err?A&c=301" }, fired.toString())
        assertTrue(fired.any { it == "https://al.test/err?B&c=403" }, fired.toString())
        assertTrue(players.isEmpty())
    }

    /** Для журнала ошибок: какая сеть что ответила — только хосты, без адресов с IP и UA. */
    @Test fun traceNamesHostsAndReasons() = runTest {
        val s = session(
            mapOf(
                "https://al.test/manifest.xml" to vast(wrapper("A", "https://dead.test/v"), wrapper("B", "https://empty.test/v"), wrapper("C", "https://net.test/v")),
                "https://empty.test/v" to """<VAST version="4.1"></VAST>""",
                "https://net.test/v" to vast(inline("v", files = """<MediaFile type="video/webm"><![CDATA[https://cdn.test/a.webm]]></MediaFile>""")),
            ),
        )
        assertEquals(AdOutcome.Failed, s.run())
        assertEquals(VastError.NO_ADS, s.finalCode)
        assertEquals(
            listOf("dead.test: 404 https://dead.test/v", "empty.test: объявлений нет", "net.test: нет подходящего файла (video/webm)"),
            s.trace,
        )
    }

    @Test fun slowNetworkHitsBudget() = runTest {
        val s = session(mapOf("https://al.test/manifest.xml" to vast(wrapper("A", "https://slow.test/v"))), slow = setOf("https://slow.test/v"))
        val outcome = async { s.run() }
        advanceTimeBy(5_001)
        runCurrent()
        // документ сети не пришёл за 5 с — ошибка 301 в обёртку AniLiberty
        assertTrue("https://al.test/err?A&c=301" in fired, fired.toString())
        assertEquals(AdOutcome.Failed, outcome.await())
    }

    @Test fun stalledVideoFails() = runTest {
        val s = session(mapOf("https://al.test/manifest.xml" to vast(inline("st", duration = "00:00:20"))))
        val outcome = async { s.run() }
        runCurrent()
        val p = players.single()
        p.emit(CreativeEvent.Loaded(20.0))
        p.emit(CreativeEvent.Playing)
        p.emit(CreativeEvent.Time(1.0, 20.0))
        // непропускаемый ролик стоит 5 с — сбой 400
        advanceTimeBy(5_001)
        assertEquals(AdOutcome.Failed, outcome.await())
        assertTrue("https://t.test/err?st&c=400" in fired, fired.toString())
    }

    @Test fun pauseStopsStallWatch() = runTest {
        val s = session(mapOf("https://al.test/manifest.xml" to vast(inline("ps", duration = "00:00:20"))))
        val outcome = async { s.run() }
        runCurrent()
        val p = players.single()
        p.emit(CreativeEvent.Loaded(20.0))
        p.emit(CreativeEvent.Playing)
        s.pause()
        assertTrue(s.state.value.paused)
        advanceTimeBy(60_000)
        assertTrue(!outcome.isCompleted)
        s.resume()
        assertTrue(!s.state.value.paused)
        assertTrue("https://t.test/pause?ps" in fired)
        s.abort()
        assertEquals(AdOutcome.Aborted, outcome.await())
    }

    @Test fun dismissCountsAsFailedWithoutErrors() = runTest {
        val s = session(mapOf("https://al.test/manifest.xml" to vast(wrapper("A", "https://slow.test/v"))), slow = setOf("https://slow.test/v"))
        val outcome = async { s.run() }
        advanceTimeBy(4_000)
        assertTrue(s.state.value.loading)
        s.dismiss()
        assertEquals(AdOutcome.Failed, outcome.await())
        assertTrue(fired.isEmpty(), fired.toString())
        assertTrue(AdRules.countsAsWatched(AdOutcome.Failed))
    }

    @Test fun refusedVideoIsRefused() = runTest {
        val s = session(mapOf("https://al.test/manifest.xml" to vast(inline("rf"))))
        val outcome = async { s.run() }
        runCurrent()
        val p = players.single()
        p.emit(CreativeEvent.Loaded(20.0))
        p.emit(CreativeEvent.Playing)
        p.emit(CreativeEvent.Failed(VastError.MEDIA_DISPLAY))
        assertEquals(AdOutcome.Failed, outcome.await())
        assertTrue("https://t.test/err?rf&c=405" in fired, fired.toString())
    }

    @Test fun wrapperDepthLimit() = runTest {
        val docs = (0..6).associate { "https://w.test/$it" to vast(wrapper("W$it", "https://w.test/${it + 1}")) } +
            ("https://al.test/manifest.xml" to vast(wrapper("A", "https://w.test/0")))
        val s = session(docs)
        assertEquals(AdOutcome.Failed, s.run())
        assertTrue(fired.any { it.contains("c=302") }, fired.toString())
    }
}
