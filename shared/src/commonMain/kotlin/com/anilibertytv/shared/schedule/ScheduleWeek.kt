package com.anilibertytv.shared.schedule

import com.anilibertytv.shared.model.ScheduleItemDto

/**
 * Расписание на неделю (§4.9): релизы по дням 1 (Пн) … 7 (Вс) по `release.publish_day.value`.
 * Внутри дня порядок API сохраняется. Релизы без дня выхода не показываем.
 */
fun groupByDay(items: List<ScheduleItemDto>): Map<Int, List<ScheduleItemDto>> {
    val days = (1..7).associateWith { mutableListOf<ScheduleItemDto>() }
    val seen = mutableSetOf<Int>()
    items.forEach { item ->
        val day = item.release.publishDay?.value ?: return@forEach
        if (day in 1..7 && seen.add(item.release.id)) days.getValue(day) += item
    }
    return days
}

/** Номер дня недели для расписания: 1 — понедельник … 7 — воскресенье (как `DayOfWeek.value`). */
fun isoDay(dayOfWeek: Int): Int = ((dayOfWeek - 1).mod(7)) + 1
