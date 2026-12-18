package com.anilibertytv.shared.ads

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Предварительная проверка рекламы (§7.6): водопад без показа и без трекеров. */
class AdProbeTest {
    private val requested = mutableListOf<String>()

    private fun probe(docs: Map<String, String>, dead: Set<String> = emptySet(), slow: Set<String> = emptySet()) = AdProbe(
        fetch = { url ->
            requested += url
            if (url in slow) delay(60_000)
            docs[url] ?: error("404 $url")
        },
        canPlay = { it == "video/mp4" || Vast.isHls(it) },
        reachable = { it.url !in dead },
        preferredWidth = 1920,
        macros = MacroContext(domain = "anilibria.top"),
    )

    @Test fun findsAdAndStops() = runTest {
        val p = probe(
            mapOf(
                "https://al.test/manifest.xml" to vast(wrapper("A", "https://net1.test/v"), wrapper("B", "https://net2.test/v"), wrapper("C", "https://net3.test/v")),
                "https://net1.test/v" to vast(),
                "https://net2.test/v" to vast(inline("n2")),
                "https://net3.test/v" to vast(inline("n3")),
            ),
        )
        assertEquals(AdProbeResult.Available, p.run("https://al.test/manifest.xml"))
        // нашли во второй сети — третью не спрашиваем; ни трекеров, ни ошибок (их отправлять некуда)
        assertTrue(requested.none { it.startsWith("https://net3.test") }, requested.toString())
        assertTrue(requested.none { "imp" in it || "err" in it }, requested.toString())
    }

    @Test fun emptyWaterfallIsNoFill() = runTest {
        val p = probe(
            mapOf(
                "https://al.test/manifest.xml" to vast(wrapper("A", "https://net1.test/v"), wrapper("B", "https://dead.test/v")),
                "https://net1.test/v" to vast(),
            ),
        )
        assertEquals(AdProbeResult.NoFill, p.run("https://al.test/manifest.xml"))
        assertEquals(listOf("net1.test: объявлений нет", "dead.test: 404 https://dead.test/v"), p.trace)
    }

    @Test fun unreachableFileIsNoFill() = runTest {
        val p = probe(
            mapOf(
                "https://al.test/manifest.xml" to vast(wrapper("A", "https://net.test/v")),
                "https://net.test/v" to vast(inline("v")),
            ),
            dead = setOf("https://cdn.test/ad-720.mp4", "https://cdn.test/ad-1080.mp4", "https://cdn.test/ad.m3u8"),
        )
        assertEquals(AdProbeResult.NoFill, p.run("https://al.test/manifest.xml"))
        assertTrue(p.trace.any { "файл ролика не отвечает" in it }, p.trace.toString())
    }

    @Test fun slowNetworksAreNoFill() = runTest {
        val p = probe(
            mapOf("https://al.test/manifest.xml" to vast(wrapper("A", "https://slow.test/v"))),
            slow = setOf("https://slow.test/v"),
        )
        assertEquals(AdProbeResult.NoFill, p.run("https://al.test/manifest.xml"))
    }

    @Test fun noNetworkIsUnknown() = runTest {
        assertEquals(AdProbeResult.Unknown, probe(emptyMap()).run("https://al.test/manifest.xml"))
    }
}
