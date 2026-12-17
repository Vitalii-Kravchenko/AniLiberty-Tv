package com.anilibertytv.box.core.util

import android.content.res.Resources
import com.anilibertytv.box.R
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Форматирование для интерфейса на русском. Тексты — из strings.xml,
 * поэтому функции принимают [Resources] (в Compose: LocalResources.current).
 */
object Format {
    private val ru = AppLocale.RU

    /** 19293184 → «18,4 МБ». */
    fun megabytes(res: Resources, bytes: Long): String = String.format(ru, res.getString(R.string.fmt_megabytes), bytes / 1048576.0)

    /** 19293184 → «18,4» (без единицы — для «18,4 из 120,0 МБ»). */
    fun megabytesNumber(bytes: Long): String = String.format(ru, "%.1f", bytes / 1048576.0)

    /** «только что», «5 минут назад», «3 часа назад», «2 дня назад». */
    fun ago(res: Resources, thenMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val min = ((nowMs - thenMs).coerceAtLeast(0) / 60000).toInt()
        return when {
            min < 1 -> res.getString(R.string.fmt_just_now)
            min < 60 -> res.getQuantityString(R.plurals.fmt_minutes_ago, min, min)
            min < 60 * 24 -> (min / 60).let { res.getQuantityString(R.plurals.fmt_hours_ago, it, it) }
            else -> (min / 1440).let { res.getQuantityString(R.plurals.fmt_days_ago, it, it) }
        }
    }

    private val dayMonth = DateTimeFormatter.ofPattern("d MMM", ru)

    /** Сколько дней назад была дата API (0 — сегодня). null, если дату не разобрать. */
    fun daysAgo(iso: String?, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Long? {
        val date = iso?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone).toLocalDate() }.getOrNull() }
            ?: return null
        return today.toEpochDay() - date.toEpochDay()
    }

    /** ISO-дата API → «сегодня», «вчера», «позавчера» или «13 дек». null, если дату не разобрать. */
    fun relativeDay(res: Resources, iso: String?, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String? {
        val days = daysAgo(iso, today, zone) ?: return null
        return when (days) {
            0L -> res.getString(R.string.fmt_today)
            1L -> res.getString(R.string.fmt_yesterday)
            2L -> res.getString(R.string.fmt_day_before)
            else -> dayMonth.format(today.minusDays(days)).removeSuffix(".")
        }
    }

    /**
     * Когда вышла серия (`published_at`): «сегодня в 14:30», «вчера в 09:10», «позавчера» или
     * «13 дек». Старше [maxDays] дней — null: дата давней серии зрителю ничего не говорит.
     */
    fun published(
        res: Resources,
        iso: String?,
        maxDays: Long = 6,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String? {
        val t = iso?.let { runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone) }.getOrNull() } ?: return null
        val days = today.toEpochDay() - t.toLocalDate().toEpochDay()
        if (days !in 0..maxDays) return null
        val time = hhmm.format(t)
        return when (days) {
            0L -> res.getString(R.string.fmt_today_at, time)
            1L -> res.getString(R.string.fmt_yesterday_at, time)
            else -> relativeDay(res, iso, today, zone)
        }
    }

    private val hhmm = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * Плашка на кадре серии: «вчера в 21:40 · 24 мин» у вышедшей за неделю, иначе «24 мин».
     * Варианты — от длинного к короткому: карточка берёт первый, что влезает.
     */
    fun episodeChip(
        res: Resources,
        durationSec: Int,
        publishedIso: String?,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<String> {
        val dur = if (durationSec > 0) minutes(res, durationSec) else null
        val pub = published(res, publishedIso, today = today, zone = zone)
        return listOfNotNull(if (pub != null && dur != null) "$pub · $dur" else null, pub, dur)
    }

    /** «26 мин» из секунд. */
    fun minutes(res: Resources, sec: Int): String = res.getString(R.string.fmt_minutes, (sec + 30) / 60)

    /** «5 эпизодов». */
    fun episodes(res: Resources, n: Int): String = res.getQuantityString(R.plurals.fmt_episodes, n, n)

    /** «30 154 просмотра». */
    fun views(res: Resources, n: Int): String = res.getQuantityString(R.plurals.fmt_views, n, thousands(n))

    /** «3 части» — части франшизы. */
    fun parts(res: Resources, n: Int): String = res.getQuantityString(R.plurals.fmt_parts, n, n)

    /** «120 релизов». */
    fun releases(res: Resources, n: Int): String = res.getQuantityString(R.plurals.fmt_releases, n, n)

    /** 5040 → «5 040» (неразрывный пробел между разрядами, как на сайте). */
    fun thousands(n: Int): String = String.format(ru, "%,d", n).replace(',', '\u00A0').replace(' ', '\u00A0')
}
