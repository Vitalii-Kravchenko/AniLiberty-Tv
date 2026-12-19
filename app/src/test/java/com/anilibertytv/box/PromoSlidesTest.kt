package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.home.HomeViewModel
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.ads.AdAccount
import com.anilibertytv.shared.model.ImageSetDto
import com.anilibertytv.shared.model.PromotionDto
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Промо-слайды главной как на сайте (§4.3, §7.6): с релизом, объявления проекта и реклама с пометкой
 * «Реклама» и erid. Ссылка на ТВ — QR в окне; показ и переход рекламного слайда засчитываются.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class PromoSlidesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val img = ImageSetDto(preview = "/storage/media/promotions/images/a.jpg")
    private val ad = PromotionDto(
        "ad1", description = "Кристаллы сотворения на FunPay: пополнение за пару минут, без лишнего фарма", image = img,
        isAd = true, url = "https://funpay.com/go/anilib26", urlLabel = "Забрать кристаллы!", adErid = "2SDnjcVm7Nd",
    )
    private val tg = PromotionDto(
        "tg", title = "AniLiberty — Так звучит аниме!", description = "Подписывайтесь на наш Telegram-канал, чтобы быть в курсе всех новостей проекта!",
        image = img, url = "https://t.me/aniliberty_tv", urlLabel = "Подписаться на канал",
    )
    private val notice = PromotionDto("n", title = "Уважаемые пользователи!", description = "В настоящее время наши силы направлены…", image = img)
    private val withRelease = PromotionDto("r", image = img, release = Samples.release)

    @Test fun slidesInSiteOrder() {
        val s = HomeViewModel.slides(listOf(withRelease, ad, tg, notice), Samples.others)
        assertEquals(listOf("fool-night", "ad1", "tg", "n", "r0", "r1"), s.map { it.release?.alias ?: it.promo!!.id })
        // реклама — только если аккаунт её разрешает (гостю — всегда)
        val noAds = HomeViewModel.slides(listOf(withRelease, ad, tg), Samples.others, AdAccount(isAuthorized = true, withContentAds = false))
        assertEquals(listOf("fool-night", "tg", "r0", "r1", "r2", "r3"), noAds.map { it.release?.alias ?: it.promo!!.id })
        // «Объявления AniLiberty в баннере» выключены: остаются релизы и реклама (её — по разделу «Реклама»)
        val noProject = HomeViewModel.slides(listOf(withRelease, ad, tg, notice), Samples.others, projectPromos = false)
        assertEquals(listOf("fool-night", "ad1", "r0", "r1", "r2", "r3"), noProject.map { it.release?.alias ?: it.promo!!.id })
        // много промо — свежие эпизоды не добавляем, повторы релизов убираем
        val many = HomeViewModel.slides(List(7) { tg.copy(id = "t$it") } + withRelease, listOf(Samples.release) + Samples.others)
        assertEquals(8, many.size)
        assertEquals(1, many.count { it.release != null })
    }

    private fun focused(dialog: Boolean = false): String {
        val m = if (dialog) isFocused() and hasAnyAncestor(isDialog()) else isFocused()
        val c = compose.onNode(m).fetchSemanticsNode().config
        return c.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }
    }

    private fun shots(name: String, fontScale: Float) {
        val shown = mutableListOf<String>()
        val opened = mutableListOf<String>()
        val data = Samples.home.copy(slides = HomeViewModel.slides(listOf(ad, withRelease, tg), Samples.others))
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Home, {}) {
                        HomeContent(UiState.Content(data), Samples.continueItems, false, {}, onPromoShown = { shown += it.id }, onPromoOpened = { opened += it.id })
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.onNode(hasText("Реклама")).assertExists()
        compose.onNode(hasText("erid: 2SDnjcVm7Nd")).assertExists()
        assertEquals("Забрать кристаллы!", focused())
        assertEquals(listOf("ad1"), shown)
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        assertEquals(listOf("ad1"), opened)
        assertEquals("Закрыть", focused(dialog = true))
        compose.onNode(hasText("Наведите камеру телефона на код")).assertExists()
        captureScreenRoboImage("build/outputs/roborazzi/$name-dialog.png")
    }

    @Test fun adSlide() = shots("home-promo-ad", 1f)
    @Test fun adSlideFont130() = shots("home-promo-ad-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun adSlide720p() = shots("home-promo-ad-720p", 1f)

    /**
     * Жалоба с приставки: главная без нажатий — через какое-то время само раскрывалось боковое меню.
     * Слайды меняются каждые 8 с; у рекламного слайда другие кнопки, кнопка с фокусом исчезала,
     * и фокус уходил в меню. Фокус должен оставаться на кнопке слайда.
     */
    @Test fun autoSlidesKeepFocusInHero() {
        val data = Samples.home.copy(slides = HomeViewModel.slides(listOf(withRelease, ad, tg, notice), Samples.others))
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}) {
                    HomeContent(UiState.Content(data), Samples.continueItems, false, {})
                }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        assertEquals("Смотреть", focused())
        // и с «Подробнее»: у рекламного слайда её нет
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.mainClock.advanceTimeBy(300)
        assertEquals("Подробнее", focused())
        val seen = mutableListOf<String>()
        repeat(6) {
            compose.mainClock.advanceTimeBy(8_100)
            seen += focused()
        }
        assertEquals(seen.toString(), listOf("Забрать кристаллы!", "Подписаться на канал", "Подробнее", "Смотреть", "Смотреть", "Смотреть"), seen)
        // меню не раскрылось: подписей пунктов нет
        compose.onNode(hasText("Каталог")).assertDoesNotExist()
    }
}
