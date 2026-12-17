package com.anilibertytv.box

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.data.CoverEntry
import com.anilibertytv.box.core.data.CoverRules
import com.anilibertytv.box.core.util.AppLocale
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.box.feature.release.dubbingTag
import com.anilibertytv.shared.model.BackgroundCoverDto
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.ReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/** Что взяли из API сверх прежнего: фоновые кадры, дата выхода серий, статус озвучки. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class ApiExtrasTest {
    private val res = AppLocale.wrap(ApplicationProvider.getApplicationContext<Context>()).resources
    private val today = LocalDate.of(2026, 12, 17)

    @Test fun `дата выхода серии`() {
        val z = ZoneOffset.UTC
        assertEquals("сегодня в 14:30", Format.published(res, "2026-12-17T14:30:00+00:00", today = today, zone = z))
        assertEquals("вчера в 09:05", Format.published(res, "2026-12-16T09:05:00+00:00", today = today, zone = z))
        assertEquals("позавчера", Format.published(res, "2026-12-15T23:00:00+00:00", today = today, zone = z))
        assertEquals("11 дек", Format.published(res, "2026-12-11T10:00:00+00:00", today = today, zone = z))
        assertNull(Format.published(res, "2026-12-01T10:00:00+00:00", today = today, zone = z))
        assertNull(Format.published(res, null, today = today, zone = z))
        // часовой пояс зрителя: 23:30 UTC — уже завтра по Москве
        assertEquals("сегодня в 02:30", Format.published(res, "2026-12-16T23:30:00+00:00", today = today, zone = java.time.ZoneId.of("Europe/Moscow")))
    }

    @Test fun `плашка серии`() {
        val z = ZoneOffset.UTC
        assertEquals(listOf("вчера в 21:40 · 24 мин", "вчера в 21:40", "24 мин"), Format.episodeChip(res, 1420, "2026-12-16T21:40:00+00:00", today, z))
        assertEquals(listOf("24 мин"), Format.episodeChip(res, 1420, "2026-10-05T13:32:59+00:00", today, z))
        assertEquals(listOf("сегодня в 08:00"), Format.episodeChip(res, 0, "2026-12-17T08:00:00+00:00", today, z))
        assertTrue(Format.episodeChip(res, 0, null, today, z).isEmpty())
    }

    @Test fun `статус озвучки как на сайте`() {
        val ep = EpisodeDto("e1")
        assertEquals(R.string.release_dubbing, dubbingTag(ReleaseDto(1, isInProduction = true)))
        assertEquals(R.string.release_dubbing_done, dubbingTag(ReleaseDto(1, episodes = listOf(ep))))
        assertEquals(R.string.release_dubbing_done, dubbingTag(ReleaseDto(1, isBlockedByGeo = true)))
        assertEquals(R.string.release_announce, dubbingTag(ReleaseDto(1)))
        assertEquals("Онгоинг", res.getString(R.string.release_ongoing))
    }

    @Test fun `фоновые кадры`() {
        val r = ReleaseDto(7, backgroundCovers = listOf(BackgroundCoverDto(preview = ""), BackgroundCoverDto("/a.jpg", "/a_t.jpg")))
        assertEquals(CoverEntry("/a.jpg", "/a_t.jpg", 5), CoverRules.entryOf(r, 5))
        // кадра нет — тоже запоминаем, чтобы не спрашивать снова каждую минуту
        assertNull(CoverRules.entryOf(ReleaseDto(8), 5).preview)
        assertTrue(CoverRules.fresh(CoverEntry(at = 1_000), 1_000 + CoverRules.TTL_MS - 1))
        assertFalse(CoverRules.fresh(CoverEntry(at = 1_000), 1_000 + CoverRules.TTL_MS))
        assertFalse(CoverRules.fresh(null, 0))
        val big = (1..CoverRules.KEEP + 10).associateWith { CoverEntry(at = it.toLong()) }
        val kept = CoverRules.trim(big)
        assertEquals(CoverRules.KEEP, kept.size)
        assertFalse(1 in kept)
        assertTrue(CoverRules.KEEP + 10 in kept)
    }
}
