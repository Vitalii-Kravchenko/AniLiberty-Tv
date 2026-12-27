package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.datastore.HomeRow
import com.anilibertytv.box.core.datastore.KeyboardPref
import com.anilibertytv.box.core.datastore.PlayerSettings
import com.anilibertytv.box.core.datastore.SkipMode
import com.anilibertytv.box.core.datastore.TextSize
import com.anilibertytv.box.core.datastore.ScreensaverStyle
import com.anilibertytv.box.core.datastore.UiSettings
import com.anilibertytv.box.core.datastore.VoicePref
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.feature.settings.NetworkActions
import com.anilibertytv.box.feature.settings.NetworkState
import com.anilibertytv.box.feature.settings.NoStorageActions
import com.anilibertytv.box.feature.settings.PrefsActions
import com.anilibertytv.box.feature.settings.StorageActions
import com.anilibertytv.box.feature.settings.StorageState
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.mirror.MirrorCheck
import androidx.compose.ui.test.hasClickAction
import com.anilibertytv.box.feature.settings.PrefsState
import com.anilibertytv.box.feature.settings.SettingsAccount
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.player.Quality
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Разделы настроек этапа 5 (§7.5, макеты 24 и 27): что видно и что меняет пульт. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class AppSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun key(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    /** Настройки в памяти: действия сразу меняют состояние, как DataStore. */
    private class FakePrefs(initial: PrefsState) : PrefsActions {
        var state by mutableStateOf(initial)
        private fun p(f: (PlayerSettings) -> PlayerSettings) { state = state.copy(player = f(state.player)) }
        private fun u(f: (UiSettings) -> UiSettings) { state = state.copy(ui = f(state.ui)) }
        override fun setQuality(q: Quality?) = p { it.copy(quality = q) }
        override fun setSpeed(v: Float) = p { it.copy(speed = v) }
        override fun setFill(on: Boolean) = p { it.copy(fillScreen = on) }
        override fun setSeekStep(sec: Int) = p { it.copy(seekStepSec = sec) }
        override fun setEndTime(on: Boolean) = p { it.copy(showEndTime = on) }
        override fun setSkipOpening(on: Boolean) = p { it.copy(skipOpening = if (on) SkipMode.Countdown else SkipMode.Manual) }
        override fun setSkipEnding(on: Boolean) = p { it.copy(skipEnding = if (on) SkipMode.Countdown else SkipMode.Manual) }
        override fun setSkipInstant(on: Boolean) = p { it.copy(instantSkip = on) }
        override fun setAutoNext(on: Boolean) = p { it.copy(autoNext = on) }
        override fun setCountdown(sec: Int) = p { it.copy(nextCountdownSec = sec) }
        override fun setLoginHint(on: Boolean) { state = state.copy(loginHint = on) }
        override fun setPromos(on: Boolean) = u { it.copy(projectPromos = on) }
        override fun setHomeRows(rows: List<Pair<HomeRow, Boolean>>) = u { it.copy(homeRows = rows) }
        override fun setTextSize(v: TextSize) = u { it.copy(textSize = v) }
        override fun setKeyboard(v: KeyboardPref) = u { it.copy(keyboard = v) }
        override fun setVoice(v: VoicePref) = u { it.copy(voice = v) }
        override fun setPauseSaver(on: Boolean) = p { it.copy(pauseScreensaver = on) }
        override fun setScreensaver(v: ScreensaverStyle) = u { it.copy(screensaver = v) }
    }

    private fun settings(
        section: SettingsSection,
        initial: PrefsState = PrefsState(systemKeyboard = "Gboard"),
        fontScale: Float = 1f,
        signedIn: Boolean = false,
    ): FakePrefs {
        val fake = FakePrefs(initial)
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme(textScale = fake.state.ui.textSize.factor) {
                    AppScaffold(RailItem.Settings, {}) {
                        SettingsContent(
                            UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                            initial = section, account = SettingsAccount(signedIn), prefs = fake.state, prefsActions = fake,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        return fake
    }

    private class FakeNet(initial: NetworkState) : NetworkActions {
        var state by mutableStateOf(initial)
        var checks = 0
        override fun choose(url: String?) { state = state.copy(pinned = url, current = url ?: state.current) }
        override fun check() {
            checks++
            state = state.copy(checks = mapOf(
                "https://aniliberty.top" to MirrorCheck.Ok(184),
                "https://anilibria.top" to MirrorCheck.Failed,
                ApiConfig.CDN_HOST to MirrorCheck.Checking,
            ))
        }
    }

    private fun systemPane(section: SettingsSection, net: FakeNet = FakeNet(NetworkState()), storage: StorageState = StorageState(), storageActions: StorageActions = NoStorageActions, fontScale: Float = 1f) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Settings, {}) {
                        SettingsContent(
                            UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                            initial = section, network = net.state, networkActions = net, storage = storage, storageActions = storageActions,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun networkPane() {
        val net = FakeNet(NetworkState())
        systemPane(SettingsSection.Network, net)
        compose.onNode(hasText("Авто")).assertExists()
        focusRow("Проверить соединение")
        key(Key.DirectionCenter)
        assertEquals(1, net.checks)
        compose.onNode(hasText("184 мс")).assertExists()
        compose.onNode(hasText("Не отвечает")).assertExists()
        compose.onNode(hasText("Проверяем…")).assertExists()
        shot("settings-network")
        // выбор зеркала вручную
        compose.onNode(hasText("Зеркало API") and hasClickAction()).requestFocus()
        key(Key.DirectionCenter)
        shot("settings-network-mirror")
        // фокус на «Авто» (выбрано), ниже aniliberty.top и anilibria.top
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals("https://anilibria.top", net.state.pinned)
        compose.onNode(hasText("Запросы идут только через это зеркало, без переключения")).assertExists()
    }

    @Test fun storagePane() {
        var loads = 0
        var cleared = 0
        val actions = object : StorageActions {
            override fun load() { loads++ }
            override fun clearCache() { cleared++ }
        }
        val gb = 1_000_000_000L
        systemPane(SettingsSection.Storage, storage = StorageState(total = 32 * gb, free = 16_800_000_000L, cache = 300_000_000L, episodes = 1_700_000_000L, loaded = true), storageActions = actions)
        assertEquals(1, loads)
        compose.onNode(hasText("Система и приложения 13,2 ГБ")).assertExists()
        compose.onNode(hasText("Запас системы 3,2 ГБ")).assertExists()
        compose.onNode(hasText("Свободно 13,6 ГБ")).assertExists()
        shot("settings-storage")
        focusRow("Картинки и данные · 0,3 ГБ")
        key(Key.DirectionCenter)
        assertEquals(1, cleared)
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun storage720pFont130() {
        systemPane(SettingsSection.Storage, storage = StorageState(total = 8_000_000_000L, free = 1_200_000_000L, cache = 45_000_000L, loaded = true), fontScale = 1.3f)
        compose.onNode(hasText("Свободно 0 МБ")).assertExists()
        shot("settings-storage-720p-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun network720pFont130() {
        val net = FakeNet(NetworkState())
        net.check()
        systemPane(SettingsSection.Network, net, fontScale = 1.3f)
        shot("settings-network-720p-font130")
    }

    private fun focusRow(text: String) {
        compose.onNode(hasText(text)).requestFocus()
        compose.waitForIdle()
    }

    @Test fun playerPane() {
        val f = settings(SettingsSection.Player)
        compose.onNode(hasText("Качество по умолчанию")).assertExists()
        focusRow("Заполнить экран")
        key(Key.DirectionCenter)
        assertEquals(true, f.state.player.fillScreen)
        // шаг перемотки — выбор справа: ✓ на 10 с, вниз на 15 с
        focusRow("Шаг перемотки")
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals(15, f.state.player.seekStepSec)
        shot("settings-player")
    }

    @Test fun playerQualityAndSpeed() {
        val f = settings(SettingsSection.Player)
        focusRow("Качество по умолчанию")
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals(Quality.P1080, f.state.player.quality)
        focusRow("Скорость воспроизведения")
        key(Key.DirectionCenter)
        shot("settings-player-speed")
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals(1.25f, f.state.player.speed)
    }

    @Test fun playerFont130() { settings(SettingsSection.Player, fontScale = 1.3f); shot("settings-player-font130") }

    @Test fun skipsPane() {
        val f = settings(SettingsSection.Skips)
        focusRow("Автопропуск опенингов")
        key(Key.DirectionCenter)
        assertEquals(SkipMode.Countdown, f.state.player.skipOpening)
        focusRow("Моментальный автопропуск")
        key(Key.DirectionCenter)
        assertEquals(true, f.state.player.instantSkip)
        shot("settings-skips")
    }

    @Test fun instantNeedsAutoSkip() {
        val f = settings(SettingsSection.Skips)
        // без автопропуска строка серая и не меняется
        compose.onNode(hasText("Моментальный автопропуск")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(false, f.state.player.instantSkip)
    }

    @Test fun autoplayPane() {
        val f = settings(SettingsSection.Autoplay)
        compose.onNode(hasText("Отсчёт 10 с в конце серии")).assertExists()
        focusRow("Длительность отсчёта")
        key(Key.DirectionCenter)
        key(Key.DirectionUp)
        key(Key.DirectionCenter)
        assertEquals(5, f.state.player.nextCountdownSec)
        compose.onNode(hasText("Отсчёт 5 с в конце серии")).assertExists()
        shot("settings-autoplay")
    }

    @Test fun homePane() {
        val f = settings(SettingsSection.HomePage)
        compose.onNode(hasText("Подсказка о входе")).assertExists()
        focusRow("Сегодня в расписании")
        key(Key.DirectionCenter)
        assertEquals(false, f.state.ui.homeRows.first { it.first == HomeRow.Today }.second)
        shot("settings-home")
    }

    @Test fun homePaneSignedInHasNoHint() {
        settings(SettingsSection.HomePage, signedIn = true)
        compose.onNode(hasText("Подсказка о входе")).assertDoesNotExist()
    }

    @Test fun homeOrderMovesRow() {
        val f = settings(SettingsSection.HomePage)
        focusRow("Изменить порядок")
        key(Key.DirectionCenter)
        // фокус на первом ряду; берём «Продолжить просмотр» и опускаем на две строки
        compose.onNode(hasText("Продолжить просмотр") and isFocused()).assertExists()
        key(Key.DirectionCenter)
        compose.onNode(hasText("↑ ↓ — переместить, OK — поставить")).assertExists()
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        shot("settings-home-order")
        compose.onNode(hasText("Продолжить просмотр") and isFocused()).assertExists()
        key(Key.DirectionCenter)
        // Назад закрывает окно и сохраняет порядок (окно — диалог: Назад приходит в его окно)
        androidx.test.espresso.Espresso.pressBack()
        compose.waitForIdle()
        assertEquals(
            listOf(HomeRow.Latest, HomeRow.Today, HomeRow.Continue),
            f.state.ui.homeRows.take(3).map { it.first },
        )
    }

    @Test fun interfacePane() {
        val f = settings(SettingsSection.Interface)
        compose.onNode(hasText("Своя: ЙЦУКЕН и QWERTY · системная: Gboard")).assertExists()
        shot("settings-interface")
        focusRow("Размер текста")
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals(TextSize.Large, f.state.ui.textSize)
        focusRow("Голосовой ввод")
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals(VoicePref.Off, f.state.ui.voice)
        focusRow("Клавиатура")
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals(KeyboardPref.System, f.state.ui.keyboard)
        // «Крупный» текст сразу на экране
        shot("settings-interface-large")
    }

    @Test fun screensaverStyle() {
        val f = settings(SettingsSection.Interface)
        compose.onNode(hasText("Заставка") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("adb shell settings put secure screensaver_components", substring = true)).assertExists()
        shot("settings-screensaver")
        // фокус на «Постеры» (выбрано), ниже «Стена постеров»
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals(ScreensaverStyle.Wall, f.state.ui.screensaver)
    }

    /** Крупный текст: список стилей длиннее экрана, но до команды adb под ним пульт доходит. */
    @Test fun screensaverStyleFont130() {
        settings(SettingsSection.Interface, fontScale = 1.3f)
        compose.onNode(hasText("Заставка") and hasClickAction()).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        repeat(4) { key(Key.DirectionDown) }
        shot("settings-screensaver-font130-last")
        repeat(4) { key(Key.DirectionDown) }
        shot("settings-screensaver-font130-note")
        val note = compose.onNode(hasText("adb shell settings put secure screensaver_components", substring = true))
        val full = note.fetchSemanticsNode().size.height
        assertEquals(full.toFloat(), note.fetchSemanticsNode().boundsInRoot.height, 2f)
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun interface720p() {
        settings(SettingsSection.Interface)
        shot("settings-interface-720p")
    }

    @Test fun homeRowsCodec() {
        assertEquals((HomeRow.entries - HomeRow.Downloads).map { it to true }, HomeRow.decode(null))
        // скачанное — не ряд из настроек: только без интернета и всегда первым
        assertEquals(HomeRow.decode(null), HomeRow.decode("-Downloads"))
        val rows = HomeRow.decode("Today,-Latest,Unknown,Today")
        // свои ряды первыми, неизвестный и повтор пропущены, остальные — в конец видимыми
        assertEquals(HomeRow.Today to true, rows[0])
        assertEquals(HomeRow.Latest to false, rows[1])
        assertEquals(HomeRow.entries.size - 1, rows.size)
        assertEquals(rows, HomeRow.decode(HomeRow.encode(rows)))
    }
}
