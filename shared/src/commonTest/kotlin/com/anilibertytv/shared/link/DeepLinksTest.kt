package com.anilibertytv.shared.link

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeepLinksTest {
    @Test
    fun siteLinks() {
        assertEquals(LinkTarget.Release("fool-night"), DeepLinks.parse("https://aniliberty.top/anime/releases/release/fool-night"))
        assertEquals(LinkTarget.Release("fool-night"), DeepLinks.parse("https://anilibria.top/anime/releases/release/fool-night/episodes"))
        assertEquals(LinkTarget.Release("fool-night"), DeepLinks.parse("https://www.aniliberty.top/anime/releases/release/fool-night?utm=x#top"))
    }

    @Test
    fun appScheme() {
        assertEquals(LinkTarget.Release("fool-night"), DeepLinks.parse("anilibertytv://release/fool-night"))
        assertEquals(
            LinkTarget.Player("fool-night", "9f2c-11", 754),
            DeepLinks.parse("anilibertytv://release/fool-night?episode=9f2c-11&t=754"),
        )
        assertEquals(LinkTarget.Player("fool-night", "e1"), DeepLinks.parse("anilibertytv://release/fool-night?episode=e1"))
    }

    @Test
    fun rejectsOthers() {
        assertNull(DeepLinks.parse(null))
        assertNull(DeepLinks.parse("https://evil.example/anime/releases/release/x"))
        assertNull(DeepLinks.parse("https://aniliberty.top/anime/catalog"))
        assertNull(DeepLinks.parse("https://aniliberty.top.evil.example/anime/releases/release/x"))
        assertNull(DeepLinks.parse("anilibertytv://release/"))
        assertNull(DeepLinks.parse("anilibertytv://release/bad%2Falias"))
        assertNull(DeepLinks.parse("javascript:alert(1)"))
    }
}
