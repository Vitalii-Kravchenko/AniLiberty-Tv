package com.anilibertytv.box

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.home.HomeData
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.NameDto
import com.anilibertytv.shared.model.ReleaseShortDto
import com.anilibertytv.shared.model.ValueDto
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Скриншоты каркаса на ТВ 1080p (960×540 dp, xhdpi). Картинки не грузятся — видна подложка карточек.
 * Запуск: ./gradlew :app:recordRoborazziDebug, результат в app/build/outputs/roborazzi.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private val sample = HomeData(
        mirror = "https://aniliberty.top",
        country = "Украина",
        latest = listOf(
            "Магическая битва" to "ТВ",
            "Поднятие уровня в одиночку: Восстание из тени — очень длинное название для проверки" to "ТВ",
            "Провожающая в последний путь Фрирен" to "ТВ",
            "Ван-Пис" to "ТВ",
            "Клинок, рассекающий демонов" to "Фильм",
            "Дандадан" to "ТВ",
            "Атака титанов" to "ТВ",
            "Семья шпиона" to "ТВ",
        ).mapIndexed { i, (n, t) -> ReleaseShortDto(id = i, name = NameDto(n), year = 2024 + i % 2, type = ValueDto("TV", t)) },
    )

    private fun shot(name: String, fontScale: Float = 1f, focus: (() -> Unit)? = null, content: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme { content() }
            }
        }
        focus?.let {
            it()
            compose.mainClock.advanceTimeBy(600) // анимации фокуса успевают закончиться
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun homeContent() = shot("home") {
        AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(sample), {}) }
    }

    @Test fun homeRailExpanded() = shot("home-rail-expanded") {
        AppScaffold(RailItem.Home, {}, forceExpanded = true) { HomeContent(UiState.Content(sample), {}) }
    }

    @Test fun homeError() = shot("home-error") {
        AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Error("Unable to resolve host aniliberty.top"), {}) }
    }

    @Test fun homeFont130() = shot("home-font130", fontScale = 1.3f) {
        AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(sample), {}) }
    }

    @Test fun railExpandedFont130() = shot("rail-expanded-font130", fontScale = 1.3f) {
        AppScaffold(RailItem.Settings, {}, forceExpanded = true) { HomeContent(UiState.Error("timeout"), {}) }
    }

    @Test fun homeCardFocused() = shot("home-card-focused", focus = {
        clickable(sample.latest[1].name.main).requestFocus()
    }) {
        AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(sample), {}) }
    }

    @Test fun railFocused() = shot("rail-focused", focus = {
        clickable("Каталог").requestFocus()
    }) {
        AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(sample), {}) }
    }

    /**
     * Экраны ТВ (PLAN §3.7): 720p = tvdpi, 1080p = xhdpi, 4K = xxxhdpi — у всех 960×540 dp;
     * 21:9 (2560×1080) — 1280×540 dp. Каждый — с текстом 100% и 130%.
     */
    @Config(qualifiers = "w960dp-h540dp-land-television-tvdpi")
    @Test fun screen720p() = bothScales("res-720p")

    @Config(qualifiers = "w960dp-h540dp-land-television-xxxhdpi")
    @Test fun screen4k() = bothScales("res-4k")

    @Config(qualifiers = "w1280dp-h540dp-land-television-xhdpi")
    @Test fun screenUltraWide() = bothScales("res-21x9")

    private fun bothScales(name: String) {
        for (scale in listOf(1f, 1.3f)) {
            shotOnce(name + if (scale > 1f) "-font130" else "", scale) {
                AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(sample), {}) }
            }
        }
    }

    // setContent можно вызвать один раз за тест, поэтому для серии снимков меняем содержимое через состояние
    private var current by androidx.compose.runtime.mutableStateOf<Pair<Float, @Composable () -> Unit>?>(null)

    private fun shotOnce(name: String, fontScale: Float, content: @Composable () -> Unit) {
        if (current == null) {
            compose.setContent {
                current?.let { (fs, body) ->
                    val d = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(d.density, fs)) { AniLibertyTheme { body() } }
                }
            }
        }
        current = fontScale to content
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    /** Кликабельный элемент (карточка, пункт меню) по описанию внутри него. */
    private fun clickable(description: String) =
        compose.onNode(hasClickAction() and hasContentDescription(description))
}
