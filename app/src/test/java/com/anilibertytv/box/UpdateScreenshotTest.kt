package com.anilibertytv.box

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.feature.update.UpdateDialog
import com.anilibertytv.box.feature.update.UpdatePermissionScreen
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.update.VersionInfo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.ui.test.ExperimentalTestApi
import org.junit.Assert.assertTrue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.hasText

/** Экраны обновления (макеты 38–41, PLAN §6.9): все состояния, текст 100% и 130%, 720p/4K/21:9. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class UpdateScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private val info = VersionInfo(
        versionCode = 500, versionName = "0.5.0", apkUrl = "https://example.test/a.apk",
        size = 31_457_280, sha256 = "0".repeat(64),
        notes = listOf(
            "Пропуск опенинга и эндинга одной кнопкой",
            "Быстрая прокрутка постеров, если держать кнопку пульта",
            "Исправлено зависание при смене качества видео на некоторых приставках",
        ),
    )

    private val states = listOf(
        "checking" to UpdateState.Checking,
        "uptodate" to UpdateState.UpToDate(System.currentTimeMillis() - 3 * 60_000),
        "available" to UpdateState.Available(info, mandatory = false),
        "downloading" to UpdateState.Downloading(info, false, 12_000_000, info.size),
        "ready" to UpdateState.Ready(info, false, File("x.apk")),
        "installing" to UpdateState.Installing(info),
        "nospace" to UpdateState.Failed(UpdateState.Reason.NoSpace, info),
        "network" to UpdateState.Failed(UpdateState.Reason.Network),
    )

    @Composable private fun About(state: UpdateState, installable: Boolean = true) =
        AppScaffold(RailItem.Settings, {}, dotOn = if (state is UpdateState.Ready) RailItem.Settings else null) {
            SettingsContent(state, UpdateSettings(), installable, UpdateActions(), {}, {}, {}, initial = SettingsSection.About)
        }

    @Test fun aboutAllStates() {
        for (scale in listOf(1f, 1.3f)) {
            val sfx = if (scale > 1f) "-font130" else ""
            for ((name, s) in states) shot("upd-about-$name$sfx", scale) { About(s) }
            shot("upd-about-debug$sfx", scale) { About(UpdateState.Available(info, false), installable = false) }
        }
    }

    @Test fun dialog() {
        for (scale in listOf(1f, 1.3f)) {
            val sfx = if (scale > 1f) "-font130" else ""
            shot("upd-dialog$sfx", scale) {
                AppScaffold(RailItem.Home, {}) {}
                UpdateDialog(info, "0.4.0", mandatory = false, downloaded = true, {}, {}, {}, {})
            }
            shot("upd-dialog-mandatory$sfx", scale) {
                AppScaffold(RailItem.Home, {}) {}
                UpdateDialog(info.copy(minSupportedVersionCode = 500), "0.4.0", mandatory = true, downloaded = false, {}, {}, {}, {})
            }
        }
    }

    /** Файл ещё качается, не прошёл проверку или загрузка выключена — окно не обещает «уже загружено». */
    @Test fun dialogSaysDownloadedOnlyWhenItIs() {
        var downloaded by mutableStateOf(false)
        compose.setContent { AniLibertyTheme { UpdateDialog(info, "0.4.0", mandatory = false, downloaded = downloaded, {}, {}, {}, {}) } }
        compose.onNodeWithText("уже загружено", substring = true).assertDoesNotExist()
        downloaded = true
        compose.onNodeWithText("уже загружено", substring = true).assertExists()
    }

    /** Жалоба с приставки: в «Что нового» 0.8.2 (11 пунктов) низ обрезался и не листался. */
    @Test fun dialogLongNotesScroll() {
        val long = info.copy(notes = (1..14).map { "Пункт номер $it: длинное описание исправления, чтобы строка переносилась на две" })
        shot("upd-dialog-long", 1.3f) {
            AppScaffold(RailItem.Home, {}) {}
            UpdateDialog(long, "0.4.0", mandatory = false, downloaded = true, {}, {}, {}, {})
        }
        val last = compose.onNode(hasText("Пункт номер 14", substring = true))
        val h = compose.onRoot().fetchSemanticsNode().size.height
        fun bottom() = last.fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }
        assertTrue("список влез целиком — тест ничего не проверяет", bottom() > h)
        compose.onNode(hasText("↑ ↓ ЛИСТАТЬ")).assertExists()
        repeat(25) { compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }; compose.waitForIdle() }
        compose.mainClock.advanceTimeBy(600)
        compose.onRoot().captureChecked("build/outputs/roborazzi/upd-dialog-long-end.png")
        assertTrue("последний пункт так и не показался: ${bottom()} > $h", bottom() <= h)
        // лишние ↓ после конца списка переводят фокус по кнопкам, но не теряют его
        compose.onNode(isFocused()).assertExists()
    }

    @Test fun permission() {
        for (scale in listOf(1f, 1.3f)) {
            shot("upd-permission" + if (scale > 1f) "-font130" else "", scale) { UpdatePermissionScreen("0.5.0", {}, {}) }
        }
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun screen720p() = resolutions("upd-720p")

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xxxhdpi")
    @Test fun screen4k() = resolutions("upd-4k")

    @Config(qualifiers = "ru-w1280dp-h540dp-land-television-xhdpi")
    @Test fun screenUltraWide() = resolutions("upd-21x9")

    private fun resolutions(name: String) {
        for (scale in listOf(1f, 1.3f)) {
            val sfx = if (scale > 1f) "-font130" else ""
            shot("$name-about$sfx", scale) { About(UpdateState.Ready(info, false, File("x.apk"))) }
            shot("$name-dialog$sfx", scale) {
                AppScaffold(RailItem.Home, {}) {}
                UpdateDialog(info, "0.4.0", mandatory = false, downloaded = true, {}, {}, {}, {})
            }
            shot("$name-permission$sfx", scale) { UpdatePermissionScreen("0.5.0", {}, {}) }
        }
    }

    // setContent — один раз за тест; дальше меняем содержимое через состояние
    private var current by mutableStateOf<Pair<Float, @Composable () -> Unit>?>(null)

    private fun shot(name: String, fontScale: Float, content: @Composable () -> Unit) {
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
        compose.mainClock.advanceTimeBy(600)
        compose.onRoot().captureChecked("build/outputs/roborazzi/$name.png")
    }
}
