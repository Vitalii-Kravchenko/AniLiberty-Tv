package com.anilibertytv.box.core.ads

import com.anilibertytv.box.core.account.Session
import com.anilibertytv.shared.ads.AdAccount

/**
 * Флаги рекламы из профиля (§7.6). Гостю — всегда реклама. Вошедшему, пока профиль не загружен, —
 * значения сайта по умолчанию: видеореклама раз в 40 мин, промо на главной.
 */
fun Session.adAccount(): AdAccount {
    val user = this as? Session.User ?: return AdAccount()
    val p = user.profile
    return AdAccount(
        isAuthorized = true,
        withVideoAds = p?.isWithVideoAds ?: true,
        withVideoAdsAlways = p?.isWithVideoAdsAlways ?: false,
        withContentAds = p?.isWithContentAds ?: true,
    )
}
