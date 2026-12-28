package com.anilibertytv.box.feature.seasonal

import androidx.annotation.StringRes
import com.anilibertytv.box.R
import com.anilibertytv.box.core.datastore.SeasonChoice
import java.time.LocalDate
import java.time.MonthDay

/** Оформление на экране (§16). [NewYear] — зима с 15 декабря по 14 января, в настройках отдельно не выбирается. */
enum class Season(@StringRes val label: Int, @StringRes val hello: Int, val helloColor: Long) {
    Winter(R.string.season_winter, R.string.season_winter_hello, 0xFFD6E9FF),
    NewYear(R.string.season_winter, R.string.season_newyear_hello, 0xFFF6D9A0),
    Spring(R.string.season_spring, R.string.season_spring_hello, 0xFFFFC9D9),
    Summer(R.string.season_summer, R.string.season_summer_hello, 0xFFFFE3A3),
    Autumn(R.string.season_autumn, R.string.season_autumn_hello, 0xFFFFC489),
    ;

    companion object {
        private val newYearFrom = MonthDay.of(12, 15)
        private val newYearTo = MonthDay.of(1, 14)

        fun on(date: LocalDate): Season = when (date.monthValue) {
            in 3..5 -> Spring
            in 6..8 -> Summer
            in 9..11 -> Autumn
            else -> winterOn(date)
        }

        /** Зима: в праздники — новогодняя, в остальные дни — обычная (в том числе выбранная вручную летом). */
        fun winterOn(date: LocalDate): Season =
            MonthDay.from(date).let { if (it >= newYearFrom || it <= newYearTo) NewYear else Winter }

        /**
         * Что показывать при таких настройках; null — украшений нет.
         * [date] = null — дата приставки явно неверная: по календарю времени года не узнать.
         */
        fun shown(on: Boolean, choice: SeasonChoice, date: LocalDate?): Season? = if (!on) null else when (choice) {
            SeasonChoice.Calendar -> date?.let(::on)
            SeasonChoice.Winter -> date?.let(::winterOn) ?: Winter
            SeasonChoice.Spring -> Spring
            SeasonChoice.Summer -> Summer
            SeasonChoice.Autumn -> Autumn
        }
    }
}
