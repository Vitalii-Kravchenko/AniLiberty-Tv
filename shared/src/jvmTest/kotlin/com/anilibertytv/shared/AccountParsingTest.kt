package com.anilibertytv.shared

import com.anilibertytv.shared.account.HistoryPageDto
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.account.UserSessionDto
import com.anilibertytv.shared.api.ApiJson
import com.anilibertytv.shared.model.PageDto
import com.anilibertytv.shared.model.ReleaseDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Настоящие ответы аккаунта (тестовый аккаунт, 16.12.2026; почта и ключи заменены). */
class AccountParsingTest {
    private fun read(name: String): String = requireNotNull(javaClass.getResource("/api/$name")) { name }.readText()

    @Test fun profile() {
        val p = ApiJson.decodeFromString<ProfileDto>(read("account_profile.json"))
        assertEquals("Animeshnik", p.displayName)
        // у нового аккаунта аватара нет — круг с инициалом
        assertNull(p.avatar?.best())
        // торренты null у нового аккаунта не ломают разбор
        assertEquals(0, p.torrents?.uploaded)
        assertNotNull(p.isWithVideoAds)
        assertNotNull(p.isWithContentAds)
    }

    @Test fun history() {
        val h = ApiJson.decodeFromString<HistoryPageDto>(read("account_history.json"))
        assertTrue(h.data.isNotEmpty())
        val first = h.data.first()
        assertEquals("2", first.episode?.number)
        assertFalse(first.isWatched)
        assertEquals(312.0, first.time)
        val r = assertNotNull(first.episode?.release)
        assertTrue(r.name.main.isNotEmpty())
        assertNotNull(r.poster?.best())
        assertEquals(h.data.size, h.meta.counts?.let { it.watched + it.unwatched })
    }

    @Test fun favoritesPage() {
        val p = ApiJson.decodeFromString<PageDto<ReleaseDto>>(read("account_favorites.json"))
        assertEquals(9433, p.data.single().id)
        assertEquals(1, p.meta.pagination.total)
    }

    /** Сессии (17.12.2026): у телевизора устройство — `false`, у телефона версии — числа. */
    @Test fun sessions() {
        val list = ApiJson.decodeFromString<List<UserSessionDto>>(read("account_sessions.json"))
        assertEquals(2, list.size)
        val tv = list[0]
        assertTrue(tv.isCurrent)
        assertNull(tv.title)
        assertNull(tv.deviceName)
        assertEquals("Netherlands", tv.country)
        val phone = list[1]
        assertEquals("Safari 27.2 · iPhone", phone.title)
        assertEquals("iOS", phone.platform)
        assertTrue(phone.isMobile)
        assertEquals("2026-12-17T00:03:10+00:00", phone.lastActive)
    }
}
