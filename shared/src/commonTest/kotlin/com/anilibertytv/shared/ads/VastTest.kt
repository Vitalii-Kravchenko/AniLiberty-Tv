package com.anilibertytv.shared.ads

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun inline(
    id: String = "in1",
    duration: String = "00:00:20",
    skip: String? = null,
    files: String = """<MediaFile type="video/mp4" width="1280" height="720"><![CDATA[https://cdn.test/ad-720.mp4]]></MediaFile>""",
    sequence: Int? = null,
    extensions: String = "",
) = """<Ad id="$id"${sequence?.let { " sequence=\"$it\"" } ?: ""}><InLine>
  <AdSystem>test</AdSystem><Impression><![CDATA[https://t.test/imp?$id]]></Impression>
  <Error><![CDATA[https://t.test/err?$id&c=[ERRORCODE]]]></Error>$extensions
  <Creatives><Creative><Linear${skip?.let { " skipoffset=\"$it\"" } ?: ""}>
    <Duration>$duration</Duration>
    <TrackingEvents>
      <Tracking event="start"><![CDATA[https://t.test/start?$id]]></Tracking>
      <Tracking event="firstQuartile"><![CDATA[https://t.test/q1?$id]]></Tracking>
      <Tracking event="midpoint"><![CDATA[https://t.test/mid?$id]]></Tracking>
      <Tracking event="thirdQuartile"><![CDATA[https://t.test/q3?$id]]></Tracking>
      <Tracking event="complete"><![CDATA[https://t.test/complete?$id]]></Tracking>
      <Tracking event="skip"><![CDATA[https://t.test/skip?$id]]></Tracking>
      <Tracking event="pause"><![CDATA[https://t.test/pause?$id]]></Tracking>
      <Tracking event="progress" offset="00:00:05"><![CDATA[https://t.test/p5?$id]]></Tracking>
    </TrackingEvents>
    <VideoClicks><ClickThrough><![CDATA[https://shop.test/]]></ClickThrough></VideoClicks>
    <MediaFiles>$files</MediaFiles>
  </Linear></Creative></Creatives>
</InLine></Ad>"""

internal fun vast(vararg ads: String) = """<?xml version="1.0" encoding="UTF-8"?><VAST version="4.1">${ads.joinToString("")}</VAST>"""

internal fun wrapper(id: String, tag: String, attrs: String = "", extensions: String = "") =
    """<Ad id="$id"><Wrapper$attrs><Error><![CDATA[https://al.test/err?$id&c=[ERRORCODE]]]></Error><Impression><![CDATA[https://al.test/show?$id]]></Impression>$extensions<VASTAdTagURI><![CDATA[$tag]]></VASTAdTagURI></Wrapper></Ad>"""

class VastTest {
    @Test fun parsesRealManifest() {
        val doc = Vast.parse(ManifestFixture)
        assertEquals(7, doc.ads.size)
        val first = assertIs<VastAd.Wrapper>(doc.ads.first())
        assertEquals("9cb752d5-c1e2-46b0-aac8-37277d024140", first.id)
        assertEquals("https://vast.ufouxbwn.com/vast.php?partner_id=7863779&set=8343426&format=2&referrer=anilibria.top", first.adTagUri)
        assertTrue(first.trackers.impressions.single().contains("event_type=AD_VAST_SHOW"))
        assertTrue(first.trackers.errors.single().contains("event_type=AD_VAST_REQUEST"))
        assertTrue(first.followsAdditionalWrappers)
        assertTrue(doc.ads.all { it.sequence == null })
    }

    @Test fun parsesInline() {
        val doc = Vast.parse(vast(inline(skip = "00:00:05", files = """
            <MediaFile type="video/mp4" width="1920"><![CDATA[https://cdn.test/1080.mp4]]></MediaFile>
            <MediaFile apiFramework="VPAID" type="application/javascript"><![CDATA[https://cdn.test/vpaid.js]]></MediaFile>
            <MediaFile width="640"><![CDATA[https://cdn.test/360.mp4?x=1]]></MediaFile>
            <MediaFile type="application/x-mpegURL"><![CDATA[https://cdn.test/a.m3u8]]></MediaFile>""")))
        val ad = assertIs<VastAd.InLine>(doc.ads.single())
        assertEquals(20.0, ad.durationSec)
        assertEquals(VastOffset.Seconds(5.0), ad.skipOffset)
        assertEquals("https://shop.test/", ad.clickThrough)
        // VPAID на ТВ не исполняется — отброшен; тип без атрибута — по расширению
        assertEquals(listOf("video/mp4", "video/mp4", "application/x-mpegurl"), ad.mediaFiles.map { it.mimeType })
        assertEquals(listOf(ProgressTracker(VastOffset.Seconds(5.0), "https://t.test/p5?in1")), ad.trackers.progress)
    }

    @Test fun mediaOrderLikeSite() {
        val files = listOf(
            MediaFile("a", "video/mp4", 640), MediaFile("b", "video/mp4", 1920), MediaFile("c", "video/mp4", 1280),
            MediaFile("h", "application/x-mpegurl", null), MediaFile("w", "video/webm", 1280),
        )
        val canPlay = { m: String -> m != "video/webm" }
        // экран 1280: сначала самый узкий не уже экрана, потом следующий; HLS в конце
        assertEquals(listOf("c", "b", "a", "h"), Vast.orderMedia(files, canPlay, 1280).map { it.url })
        // экран шире всех файлов: с самого широкого
        assertEquals(listOf("b", "c", "a", "h"), Vast.orderMedia(files, canPlay, 3840).map { it.url })
    }

    @Test fun timeAndOffsets() {
        assertEquals(15.5, Vast.parseTime("00:00:15.5"))
        assertEquals(75.0, Vast.parseTime("01:15"))
        assertEquals(3725.0, Vast.parseTime("1:02:05"))
        assertNull(Vast.parseTime("abc"))
        assertEquals(VastOffset.Percents(25.0), Vast.parseOffset("25%"))
        assertEquals(VastOffset.Seconds(5.0), Vast.parseOffset(" 00:00:05 "))
        assertNull(Vast.parseOffset(""))
    }

    @Test fun badDocuments() {
        assertFailsWith<VastParseException> { Vast.parse("<html>не vast</html>") }
        assertFailsWith<VastParseException> { Vast.parse("<VAST><Ad>") }
        assertEquals(0, Vast.parse("  ").ads.size)
    }

    @Test fun xmlEntitiesAndNamespaces() {
        val n = Xml.parse("""<?xml version="1.0"?><!-- c --><v:VAST a="x&amp;y"><v:Ad>A &lt;b&gt; &#1055;&#x440;</v:Ad></v:VAST>""")
        assertEquals("VAST", n.localName)
        assertEquals("x&y", n.attr("a"))
        assertEquals("A <b> Пр", n.kids("Ad").single().text)
    }

    @Test fun skipRuleLikeSite() {
        assertEquals(5.0, AdRules.skipAfter(20.0, VastOffset.Seconds(5.0)))
        assertEquals(10.0, AdRules.skipAfter(40.0, VastOffset.Percents(25.0)))
        // без skipoffset: ≥60 с — сразу, ≥30 с — после четверти, короче — после трёх четвертей
        assertEquals(0.0, AdRules.skipAfter(90.0, null))
        assertEquals(10.0, AdRules.skipAfter(40.0, null))
        assertEquals(15.0, AdRules.skipAfter(20.0, null))
        // пропуск не раньше конца ролика — пропуска нет
        assertNull(AdRules.skipAfter(20.0, VastOffset.Seconds(20.0)))
        assertNull(AdRules.skipAfter(null, null))
    }

    @Test fun showRuleLikeSite() {
        val now = 10_000_000L
        val guest = AdAccount(isAuthorized = false, withVideoAds = false)
        assertTrue(AdRules.shouldWatch(guest, now - 1_000, now))
        val user = AdAccount(isAuthorized = true, withVideoAds = true)
        assertTrue(AdRules.shouldWatch(user, null, now))
        assertTrue(!AdRules.shouldWatch(user, now - 39 * 60_000L, now))
        assertTrue(AdRules.shouldWatch(user, now - 41 * 60_000L, now))
        assertTrue(AdRules.shouldWatch(user.copy(withVideoAdsAlways = true), now - 1_000, now))
        assertTrue(!AdRules.shouldWatch(AdAccount(isAuthorized = true, withVideoAds = false), null, now))
        assertTrue(!AdRules.countsAsWatched(AdOutcome.Aborted))
        assertTrue(AdRules.countsAsWatched(AdOutcome.Failed))
    }

    @Test fun noFillPausesWaterfall() {
        val now = 10_000_000_000L
        val guest = AdAccount(isAuthorized = false)
        // недавно водопад был пустым — гость не ждёт его снова, даже следующую серию через 25 мин
        assertTrue(!AdRules.shouldWatch(guest, null, now, noFillAtMs = now - 60_000L))
        assertTrue(!AdRules.shouldWatch(guest, null, now, noFillAtMs = now - 25 * 60_000L))
        assertTrue(!AdRules.shouldWatch(guest, null, now, noFillAtMs = now - 59 * 60_000L))
        // через час — снова пробуем
        assertTrue(AdRules.shouldWatch(guest, null, now, noFillAtMs = now - 60 * 60_000L))
        // часы ушли назад — паузы нет
        assertTrue(AdRules.shouldWatch(guest, null, now, noFillAtMs = now + 60_000L))
    }

    @Test fun macros() {
        val c = MacroContext(deviceUa = "Mozilla/5.0 (Linux; Android 14)", domain = "anilibria.top", code = 402, playheadSec = 65.25)
        val r = VastMacros.forTracker(
            "https://t.test/e?c=[ERRORCODE]&ua=[DEVICEUA]&cb=[CACHEBUSTING]&p=%5BADPLAYHEAD%5D&ip=[DEVICEIP]&x=[ENCODED_URL]&f=[APIFRAMEWORKS]",
            c, Random(1),
        )
        assertTrue(r.startsWith("https://t.test/e?c=402&ua=Mozilla%2F5.0%20(Linux%3B%20Android%2014)&cb="), r)
        assertTrue(r.contains("&p=00%3A01%3A05.250&ip=-1&x=[ENCODED_URL]&f=-1"), r)
        // в адрес VAST-запроса — только «запросные» макросы
        assertEquals("https://v.test/?d=anilibria.top&e=-1", VastMacros.forRequest("https://v.test/?d=[DOMAIN]&e=[ERRORCODE]", c))
    }

    @Test fun trackerSendsOnce() {
        val sent = mutableListOf<String>()
        val t = VastTrackers(
            impressions = listOf("i"), errors = listOf("e?[ERRORCODE]"),
            tracking = mapOf("start" to listOf("s"), "pause" to listOf("p")),
        )
        val shared = mutableSetOf<String>()
        val a = AdTracker(t, { sent += it }, { MacroContext() }, sentErrors = shared)
        a.impression(); a.impression()
        a.event("start"); a.event("start")
        a.event("pause"); a.event("pause")
        a.error(405); a.error(400)
        // второй трекер того же показа: адрес ошибки обёртки уже отправлен
        AdTracker(t, { sent += it }, { MacroContext() }, sentErrors = shared).error(401)
        assertEquals(listOf("i", "s", "p", "p", "e?405"), sent)
    }
}
