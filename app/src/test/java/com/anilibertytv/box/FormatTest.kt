package com.anilibertytv.box

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.util.AppLocale
import com.anilibertytv.box.core.util.Format
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Тексты из strings.xml и русское множественное число (§3.4).
 * Приставка нарочно на английском: язык приложения закреплён, «2 эпизода» не должно стать «2 эпизодов».
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class FormatTest {

    private val res = AppLocale.wrap(ApplicationProvider.getApplicationContext<Context>()).resources

    @Test fun episodesPlural() {
        assertEquals("1 эпизод", Format.episodes(res, 1))
        assertEquals("2 эпизода", Format.episodes(res, 2))
        assertEquals("5 эпизодов", Format.episodes(res, 5))
        assertEquals("11 эпизодов", Format.episodes(res, 11))
        assertEquals("21 эпизод", Format.episodes(res, 21))
        assertEquals("24 эпизода", Format.episodes(res, 24))
    }

    @Test fun votesPlural() {
        assertEquals("1284 оценки зрителей", res.getQuantityString(R.plurals.fmt_votes, 1284, 1284))
        assertEquals("1000 оценок зрителей", res.getQuantityString(R.plurals.fmt_votes, 1000, 1000))
        assertEquals("31 оценка зрителей", res.getQuantityString(R.plurals.fmt_votes, 31, 31))
    }

    @Test fun ago() {
        val now = 10_000_000_000L
        assertEquals("только что", Format.ago(res, now - 20_000, now))
        assertEquals("5 минут назад", Format.ago(res, now - 5 * 60_000, now))
        assertEquals("3 часа назад", Format.ago(res, now - 3 * 3_600_000, now))
        assertEquals("1 день назад", Format.ago(res, now - 25 * 3_600_000, now))
    }

    @Test fun days() {
        val today = LocalDate.of(2026, 12, 16)
        val day = { d: Int -> Format.relativeDay(res, "2026-12-${d}T12:00:00+00:00", today, ZoneOffset.UTC) }
        assertEquals("сегодня", day(16))
        assertEquals("вчера", day(15))
        assertEquals("позавчера", day(14))
        assertEquals("13 дек", day(13))
        assertEquals(null, Format.relativeDay(res, "не дата", today, ZoneOffset.UTC))
    }

    @Test fun sizes() {
        assertEquals("18,4 МБ", Format.megabytes(res, 19_293_184))
        assertEquals("26 мин", Format.minutes(res, 1_542))
        assertEquals("5 040", Format.thousands(5040))
    }
}
