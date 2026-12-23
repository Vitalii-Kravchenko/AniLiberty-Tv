package com.anilibertytv.box.core.util

import android.content.Context

/**
 * Часы приставки. После пропажи питания она забывает время и, пока не выйдет в сеть, живёт датой своей
 * прошивки — отстаёт на месяцы. Серия, досмотренная в это время без интернета, записывалась «прошлым
 * годом»: «Продолжить просмотр» звал на старую серию, аккаунт возвращал старое место, а серии,
 * скачанные заранее, стирались как давно не нужные.
 */
class BoxClock(private val installedAt: () -> Long) {
    constructor(context: Context) : this({
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
    })

    private val installed by lazy(installedAt)

    /** Раньше, чем поставили эту версию приложения, быть не может: часы отстали. */
    fun behind(at: Long): Boolean = at < installed

    /** Время записи: [at], а если часы отстали — сразу после самой свежей прежней записи [latest]. */
    inline fun stamp(at: Long, latest: () -> Long): Long = if (behind(at)) after(latest()) else at

    @PublishedApi
    internal fun after(latest: Long): Long = maxOf(installed, latest + 1)

    companion object {
        /** Часам верим всегда (тесты). */
        val Trusted = BoxClock { 0L }
    }
}
