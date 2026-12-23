package com.anilibertytv.shared.catalog

/**
 * Сколько всего серий — для подписи «[shown] из N». У 85 аниме число на сайте меньше вышедших серий
 * (OVA в общем списке) или их номеров (нумерация продолжает прошлый сезон): выходило «13 из 12» и
 * «500 из 450». Тогда null — пишем без «из».
 */
fun totalFor(shown: Number, total: Int?): Int? = total?.takeIf { it > 0 && it >= shown.toDouble() }
