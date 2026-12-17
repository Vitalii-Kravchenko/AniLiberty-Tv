package com.anilibertytv.box

import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.ads.adAccount
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.ads.AdAccount
import com.anilibertytv.shared.ads.AdRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Флаги рекламы из профиля попадают в правило pre-roll (§7.6). */
class AdAccountsTest {
    private val now = 10_000_000_000L
    private val recent = now - 5 * 60_000L

    @Test fun guestAlwaysWatches() {
        assertEquals(AdAccount(), Session.Guest.adAccount())
        assertTrue(AdRules.shouldWatch(Session.Guest.adAccount(), recent, now))
    }

    @Test fun userWithoutProfileGetsSiteDefaults() {
        val a = Session.User(null).adAccount()
        assertEquals(AdAccount(isAuthorized = true, withVideoAds = true, withVideoAdsAlways = false, withContentAds = true), a)
        assertFalse(AdRules.shouldWatch(a, recent, now))
        assertTrue(AdRules.shouldWatch(a, now - 41 * 60_000L, now))
    }

    @Test fun flagsFromProfile() {
        fun user(video: Boolean, always: Boolean, content: Boolean) = Session.User(
            ProfileDto(id = 1, login = "l", nickname = "n", isWithVideoAds = video, isWithVideoAdsAlways = always, isWithContentAds = content),
        ).adAccount()
        assertFalse(AdRules.shouldWatch(user(video = false, always = false, content = false), null, now))
        assertTrue(AdRules.shouldWatch(user(video = false, always = true, content = false), recent, now))
        assertFalse(user(video = true, always = false, content = false).withContentAds)
    }
}
