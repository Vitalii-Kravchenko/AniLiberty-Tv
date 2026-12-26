package com.anilibertytv.shared.schedule

import com.anilibertytv.shared.model.ReleaseDto

/**
 * День недели (1 — Пн … 7 — Вс), по которому выходят серии; null — уже не выходят. Сайт хранит
 * `publish_day` и у давно законченных аниме (и у фильмов), поэтому одного его мало: релиз должен быть в
 * работе (`is_ongoing` — выходит само аниме, `is_in_production` — озвучка), а серии — ещё не все.
 */
val ReleaseDto.airDay: Int?
    get() {
        val day = publishDay?.value?.takeIf { it in 1..7 } ?: return null
        if (!isOngoing && !isInProduction) return null
        if (type?.value == "MOVIE") return null
        val total = episodesTotal?.takeIf { it > 0 } ?: return day
        // в списках серий нет, есть только последняя; её номер больше числа серий, если нумерация
        // продолжает прошлый сезон, — тогда по нему не судим
        val complete = if (episodes.isNotEmpty()) episodes.size >= total else latestEpisode?.ordinal?.toDouble() == total.toDouble()
        return day.takeIf { !complete }
    }
