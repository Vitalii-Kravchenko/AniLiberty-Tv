package com.anilibertytv.shared.ads

/** Флаги рекламы из профиля (§7.6). Гостю — не важны: реклама всегда. */
data class AdAccount(
    val isAuthorized: Boolean = false,
    /** «Показывать видео рекламу». */
    val withVideoAds: Boolean = true,
    /** «Показывать рекламу перед каждым эпизодом». */
    val withVideoAdsAlways: Boolean = false,
    /** «Баннеры и промо»: рекламные слайды на главной. Гостю — да, как на сайте. */
    val withContentAds: Boolean = true,
)

/** Чем закончился показ (как у плеера сайта). */
enum class AdOutcome {
    /** Показ не нужен по правилу. */
    None,
    /** Прервали (ушли из плеера, приложение свернули). */
    Aborted,
    /** Ролик не дал себя запустить. */
    Refused,
    /** Ошибка, таймаут или «Продолжить без рекламы». */
    Failed,
    Completed,
    Skipped,
    Ended,
}

object AdRules {
    /** Интервал для «Видеорекламы» без «перед каждым эпизодом», мин. */
    const val INTERVAL_MIN = 40

    /**
     * Нужен ли pre-roll — дословно правило сайта (стор `app.ads`):
     * гость — всегда; «перед каждым эпизодом» — всегда; «видеореклама» — не чаще раза в 40 мин.
     */
    fun shouldWatch(account: AdAccount, lastWatchedAtMs: Long?, nowMs: Long, noFillAtMs: Long? = null): Boolean =
        !recentNoFill(noFillAtMs, nowMs) && (
            !account.isAuthorized || account.withVideoAdsAlways ||
                (account.withVideoAds && (lastWatchedAtMs == null || (nowMs - lastWatchedAtMs) / 60_000.0 > INTERVAL_MIN))
            )

    /** Пауза после пустого водопада, мин: дольше серии (~24 мин), иначе ожидание повторялось каждую серию. */
    const val NO_FILL_PAUSE_MIN = 60

    /**
     * Водопад недавно закончился без единого запущенного ролика: сети ответили «объявлений нет»
     * (код 303) или не ответили вовремя. Так бывает в странах, куда рекламу не продают (Польша):
     * каждая серия 10–15 с показывала «Реклама загружается», кнопку «Продолжить без рекламы»
     * и запускалась сама. Ролика всё равно не было бы; через час пробуем снова.
     */
    fun recentNoFill(noFillAtMs: Long?, nowMs: Long): Boolean =
        noFillAtMs != null && nowMs >= noFillAtMs && nowMs - noFillAtMs < NO_FILL_PAUSE_MIN * 60_000L

    /** Запоминать ли время показа: да, кроме «не было», «прервали» и «не запустился». */
    fun countsAsWatched(outcome: AdOutcome) = outcome !in setOf(AdOutcome.None, AdOutcome.Aborted, AdOutcome.Refused)

    /**
     * Через сколько секунд можно пропустить. `skipoffset` из VAST — как есть; без него — правило
     * сайта: ролик от 60 с — сразу, от 30 с — после четверти, короче — после трёх четвертей.
     * Если пропуск наступил бы не раньше конца ролика — пропуска нет (null).
     */
    fun skipAfter(durationSec: Double?, offset: VastOffset?): Double? {
        val raw = when {
            offset is VastOffset.Seconds -> offset.value
            durationSec == null || durationSec <= 0 -> null
            offset is VastOffset.Percents -> durationSec * offset.value / 100
            durationSec >= 60 -> 0.0
            durationSec >= 30 -> durationSec / 4
            else -> 0.75 * durationSec
        }
        return if (raw != null && durationSec != null && durationSec > 0 && raw >= durationSec) null else raw
    }
}
