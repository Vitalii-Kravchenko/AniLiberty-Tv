package com.anilibertytv.shared.catalog

import com.anilibertytv.shared.model.FranchiseDto

/**
 * Что смотреть после последней серии (§5.2): следующая часть франшизы по порядку сайта
 * (`sort_order`) — сезон, фильм или OVA, как их расставила команда AniLiberty.
 */
object NextSeason {
    /** id следующего релиза франшизы после [releaseId]; null — это последняя часть или франшизы нет. */
    fun after(franchises: List<FranchiseDto>, releaseId: Int): Int? {
        // релиз может входить в несколько франшиз: берём первую, где после него что-то есть
        for (f in franchises) {
            val ordered = f.releases.sortedBy { it.sortOrder }
            val i = ordered.indexOfFirst { it.releaseId == releaseId }
            if (i < 0) continue
            ordered.drop(i + 1).firstOrNull { it.releaseId != releaseId && it.releaseId > 0 }?.let { return it.releaseId }
        }
        return null
    }
}
