package com.anilibertytv.box

import com.anilibertytv.box.core.designsystem.AnimationMode
import com.anilibertytv.box.core.diag.VideoStats
import com.anilibertytv.box.core.diag.DeviceStats
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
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
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.diag.ReportDraft
import com.anilibertytv.box.core.diag.ReportResult
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.feature.common.ErrorState
import com.anilibertytv.box.feature.report.LocalReportProblem
import com.anilibertytv.box.feature.report.DescribeForm
import com.anilibertytv.box.feature.report.ReportDescribeActions
import com.anilibertytv.box.feature.report.ReportDialog
import com.anilibertytv.box.core.designsystem.KeyboardEvent
import com.anilibertytv.shared.diag.DescribeResult
import com.anilibertytv.box.feature.report.ReportStep
import com.anilibertytv.box.core.diag.FrameStats
import com.anilibertytv.box.feature.settings.DiagActions
import com.anilibertytv.box.feature.settings.FrameOverlay
import com.anilibertytv.box.feature.settings.DiagState
import com.anilibertytv.box.feature.settings.LogSheet
import com.anilibertytv.box.feature.settings.NoDiagActions
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.diag.DeviceInfo
import com.anilibertytv.shared.diag.DiagEntry
import com.anilibertytv.shared.diag.Reports
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Отчёты о проблемах и журнал ошибок (§6.8, §7.5 «О приложении»). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ReportTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun key(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    private val device = DeviceInfo(
        app = "0.6.0 (60)", device = "Xiaomi MiTV-AFKR0", android = "11 (API 30)",
        screen = "1920×1080 (960×540 dp)", fontScale = 1f, network = "Wi-Fi", mirror = "anilibria.top", deviceId = "3f9c1a2e",
    )
    private val log = List(12) { "2026-12-17 21:0$it:00 W net: aniliberty.top/api/v1/anime/releases/latest: SocketTimeoutException" }
    private val crash = "0.6.0 · 2026-12-17 21:14:03 · main\njava.lang.IllegalStateException: boom\n\tat com.anilibertytv.box.feature.player.PlayerViewModel.next(PlayerViewModel.kt:120)"

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme { AppScaffold(RailItem.Settings, {}) { content() } }
            }
        }
        compose.waitForIdle()
    }

    @Test fun reviewThenSend() {
        var step by mutableStateOf<ReportStep>(ReportStep.Review(ReportDraft("R-7K3Q", device, log, null)))
        var sent = 0
        var closed = 0
        show { ReportDialog(step, onSend = { sent++ }, onDismiss = { closed++ }) }
        compose.onNode(hasText("Технический журнал: 12 записей")).assertExists()
        compose.onNode(hasText("Сеть Wi-Fi · зеркало anilibria.top")).assertExists()
        // фокус на «Отправить»: отчёт пользователь открыл сам
        compose.onNode(hasText("Отправить") and isFocused()).assertExists()
        shot("report-review")
        key(Key.DirectionCenter)
        assertEquals(1, sent)
        step = ReportStep.Done(ReportResult.Sent("R-7K3Q", "https://reports.example.workers.dev/r/R-7K3Q"))
        compose.waitForIdle()
        compose.onNode(hasText("Отчёт R-7K3Q отправлен")).assertExists()
        shot("report-sent")
        compose.onNode(hasText("Готово") and isFocused()).assertExists()
        key(Key.DirectionCenter)
        assertEquals(1, closed)
    }

    @Test fun crashPrompt() {
        var skipped = 0
        show { ReportDialog(ReportStep.CrashPrompt(ReportDraft("R-M4XP", device, log.take(1), crash)), onSend = {}, onDismiss = { skipped++ }) }
        compose.onNode(hasText("Приложение закрылось с ошибкой")).assertExists()
        compose.onNode(hasText("Технический журнал: 1 запись и стек последнего падения")).assertExists()
        shot("report-crash")
        compose.onNode(hasText("Не отправлять") and hasClickAction()).requestFocus()
        key(Key.DirectionCenter)
        assertEquals(1, skipped)
    }

    @Test fun fallbackAndLimit() {
        var step by mutableStateOf<ReportStep>(
            ReportStep.Done(ReportResult.Fallback("R-7K3Q", Reports.githubIssueUrl("owner/repo", "R-7K3Q", device, log, null, maxUrl = 1_200))),
        )
        show { ReportDialog(step, onSend = {}, onDismiss = {}) }
        compose.onNode(hasText("Отчёт R-7K3Q готов")).assertExists()
        shot("report-fallback")
        step = ReportStep.Done(ReportResult.Limit)
        compose.waitForIdle()
        compose.onNode(hasText("Отчётов на сегодня достаточно")).assertExists()
        shot("report-limit")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun review720pFont130() {
        show(1.3f) { ReportDialog(ReportStep.CrashPrompt(ReportDraft("R-7K3Q", device.copy(fontScale = 1.3f), log, crash)), onSend = {}, onDismiss = {}) }
        shot("report-crash-720p-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun sent720pFont130() {
        show(1.3f) { ReportDialog(ReportStep.Done(ReportResult.Sent("R-7K3Q", "https://reports.example.workers.dev/r/R-7K3Q")), onSend = {}, onDismiss = {}) }
        shot("report-sent-720p-font130")
    }

    private val sentResult = ReportResult.Sent("R-7K3Q", "https://reports.example.workers.dev/r/R-7K3Q")
    private val text = "При переходе к следующей серии плеер показывает чёрный экран, звук идёт."

    @Test fun writeHereOpensDescribe() {
        var opened = 0
        var step by mutableStateOf<ReportStep>(ReportStep.Done(sentResult))
        val actions = object : ReportDescribeActions {
            override fun openDescribe() { opened++ }
        }
        show { ReportDialog(step, onSend = {}, onDismiss = {}, describe = actions) }
        compose.onNode(hasText("Написать здесь") and hasClickAction()).requestFocus()
        key(Key.DirectionCenter)
        assertEquals(1, opened)
        // без сервера с адресом кнопки нет: описывать некуда
        step = ReportStep.Done(ReportResult.Fallback("R-7K3Q", "https://github.com/x"))
        compose.waitForIdle()
        compose.onNode(hasText("Написать здесь")).assertDoesNotExist()
    }

    @Test fun describeFormKeys() {
        var f = DescribeForm(sentResult)
        assertEquals(false, f.canSend)
        f = f.onKey(KeyboardEvent.Type('п')).onKey(KeyboardEvent.Type('р'))
        assertEquals("Пр", f.input.text)
        assertEquals(true, f.canSend)
        f = f.onKey(KeyboardEvent.Lang)
        assertEquals(com.anilibertytv.shared.input.KeyboardLayout.Latin, f.layout)
        f = f.onKey(KeyboardEvent.Symbols).onKey(KeyboardEvent.Symbols)
        assertEquals(com.anilibertytv.shared.input.KeyboardLayout.Latin, f.layout)
        f = f.copy(error = DescribeResult.Failed).onKey(KeyboardEvent.Type(' '))
        assertEquals(null, f.error)
        assertEquals(false, f.copy(sending = true).canSend)
        assertEquals(false, f.withText("   ").canSend)
        assertEquals(4_000, f.withText("я".repeat(5_000)).input.text.length)
    }

    @Test fun describeSubmitFlow() {
        var step by mutableStateOf<ReportStep>(ReportStep.Describe(DescribeForm(sentResult).withText(text)))
        var submitted = 0
        var closed = 0
        val actions = object : ReportDescribeActions {
            override fun submitDescribe() { submitted++ }
            override fun closeDescribe() { closed++ }
        }
        show { ReportDialog(step, onSend = {}, onDismiss = {}, describe = actions) }
        compose.onNode(hasText("Опишите, что случилось")).assertExists()
        compose.onNode(hasText("${text.length} из 4000")).assertExists()
        shot("report-describe")
        // «Отправить» и под полем, и на клавише клавиатуры: обе отправляют
        val send = compose.onAllNodes(hasText("Отправить") and hasClickAction())
        send.assertCountEquals(2)
        send[0].requestFocus()
        key(Key.DirectionCenter)
        send[1].requestFocus()
        key(Key.DirectionCenter)
        assertEquals(2, submitted)
        step = ReportStep.Describe(DescribeForm(sentResult).withText(text).copy(error = DescribeResult.Expired))
        compose.waitForIdle()
        compose.onNode(hasText("Отчёт устарел", substring = true)).assertExists()
        shot("report-describe-error")
        step = ReportStep.Described("R-7K3Q")
        compose.waitForIdle()
        compose.onNode(hasText("Описание прикреплено к отчёту R-7K3Q")).assertExists()
        shot("report-described")
        assertEquals(0, closed)
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun describe720pFont130() {
        show(1.3f) { ReportDialog(ReportStep.Describe(DescribeForm(sentResult).withText(text)), onSend = {}, onDismiss = {}) }
        compose.onNode(hasText("Опишите, что случилось")).assertExists()
        shot("report-describe-720p-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun describeEmpty720pFont130() {
        show(1.3f) { ReportDialog(ReportStep.Describe(DescribeForm(sentResult)), onSend = {}, onDismiss = {}) }
        shot("report-describe-empty-720p-font130")
    }

    private val entries = listOf(
        DiagEntry(1_797_000_000_000, 'E', "player", "frieren · эпизод 3 · 1080p: ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"),
        DiagEntry(1_796_999_000_000, 'E', "load", "сервер AniLiberty ответил ошибкой 503: /anime/releases/latest"),
        DiagEntry(1_796_998_000_000, 'E', "update", "обновление 0.8.18: файл не прошёл проверку (размер, SHA-256 или подпись)"),
    )

    @Test fun aboutSupportAndLog() {
        var reports = 0
        var auto by mutableStateOf(false)
        var cleared = 0
        val actions = object : DiagActions {
            override fun setAutoCrash(on: Boolean) { auto = on }
            override fun clearLog() { cleared++ }
        }
        show {
            CompositionLocalProvider(LocalReportProblem provides { reports++ }) {
                SettingsContent(
                    UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                    initial = SettingsSection.About, diag = DiagState(auto, entries), diagActions = actions,
                )
            }
        }
        compose.onNode(hasText("Отправлять отчёты о сбоях автоматически")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        assertEquals(true, auto)
        shot("settings-about-support")
        key(Key.DirectionUp)
        key(Key.DirectionCenter)
        assertEquals(1, reports)
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        compose.onNode(hasText("Очистить журнал")).assertExists()
        shot("settings-error-log")
        key(Key.DirectionDown)
        // кнопки — над списком; → с любой записи сразу на «Очистить журнал», не листая журнал
        // (жалоба с приставки: после вечера без сети до кнопки было сотни записей)
        key(Key.DirectionRight)
        compose.onNode(hasText("Очистить журнал") and isFocused()).assertExists()
        key(Key.DirectionCenter)
        assertEquals(1, cleared)
    }

    /** OK на разделе слева — как →: фокус на первом пункте справа (вопрос с приставки). */
    @Test fun okOnSectionEntersPane() {
        show {
            SettingsContent(
                UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {},
                initial = SettingsSection.About, diag = DiagState(false, entries), diagActions = NoDiagActions,
            )
        }
        compose.onNode(hasText("О приложении")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Проверить сейчас") and isFocused()).assertExists()
    }

    /** 7 нажатий OK на версии включают счётчик кадров; с 3-го подпись считает оставшиеся. */
    @Test fun sevenTapsToggleFrameCounter() {
        var toggles = 0
        val actions = object : DiagActions {
            override fun setAutoCrash(on: Boolean) {}
            override fun toggleFrameCounter() { toggles++ }
        }
        show {
            SettingsContent(
                UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {},
                initial = SettingsSection.About, diag = DiagState(false, entries), diagActions = actions,
            )
        }
        compose.onNode(hasText("Проверить сейчас")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionUp)
        repeat(3) { key(Key.DirectionCenter) }
        compose.onNode(hasText("Ещё 4 нажатия", substring = true)).assertExists()
        repeat(4) { key(Key.DirectionCenter) }
        assertEquals(1, toggles)
        compose.onNode(hasText("Счётчик кадров", substring = true)).assertExists()
    }

    /** → с раздела ведёт на первый пункт справа, а не на ближайший по высоте (баг с приставки). */
    @Test fun rightFromSectionFocusesFirstRow() {
        show {
            SettingsContent(
                UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {},
                initial = SettingsSection.About, diag = DiagState(false, entries), diagActions = NoDiagActions,
            )
        }
        // раздел «О приложении» внизу списка: раньше → попадал в нижние строки
        compose.onNode(hasText("О приложении")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionRight)
        compose.onNode(hasText("Проверить сейчас") and isFocused()).assertExists()
    }

    /** После «Очистить журнал» фокус на «Закрыть»: OK сразу закрывает окно (баг с приставки). */
    @Test fun clearLogKeepsFocusOnClose() {
        var list by mutableStateOf(entries)
        val actions = object : DiagActions {
            override fun setAutoCrash(on: Boolean) {}
            override fun clearLog() { list = emptyList() }
        }
        show {
            SettingsContent(
                UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                initial = SettingsSection.About, diag = DiagState(false, list), diagActions = actions,
            )
        }
        compose.onNode(hasText("Журнал ошибок")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Очистить журнал")).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNode(hasText("Закрыть") and isFocused()).assertExists()
        key(Key.DirectionCenter)
        compose.onNode(hasText("Очистить журнал")).assertDoesNotExist()
        compose.onNode(hasText("Закрыть")).assertDoesNotExist()
        compose.onNode(hasText("Журнал ошибок") and isFocused()).assertExists()
    }

    /** Скрытый счётчик кадров: 7 нажатий OK на версию, с 3-го подпись считает остаток. */
    @Test fun versionSevenTapsTogglesFrameCounter() {
        var counting by mutableStateOf(false)
        val actions = object : DiagActions {
            override fun toggleFrameCounter() { counting = !counting }
        }
        show {
            SettingsContent(
                UpdateState.Idle, UpdateSettings(), true, UpdateActions(), {}, {}, {},
                initial = SettingsSection.About, diag = DiagState(frameCounter = counting), diagActions = actions,
            )
        }
        compose.onNode(hasClickAction() and hasText("AniLiberty для Android TV", substring = true)).requestFocus()
        compose.waitForIdle()
        repeat(6) { key(Key.DirectionCenter) }
        compose.onNode(hasText("Ещё 1 нажатие — счётчик кадров")).assertExists()
        assertEquals(false, counting)
        key(Key.DirectionCenter)
        assertEquals(true, counting)
        compose.onNode(hasText("Счётчик кадров включён до перезапуска")).assertExists()
        shot("settings-about-frames-on")
        repeat(7) { key(Key.DirectionCenter) }
        assertEquals(false, counting)
    }

    @Test fun frameOverlay() {
        show { FrameOverlay(FrameStats(fps = 58, janky = 12, total = 1400, worstMs = 41)) }
        compose.onNode(hasText("58 к/с · рывков 12 (0,9 %) · макс 41 мс")).assertExists()
        shot("frame-overlay")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun frameOverlay720pFont130() {
        show(1.3f) { FrameOverlay(FrameStats(fps = 60, janky = 123, total = 10_000, worstMs = 67)) }
        shot("frame-overlay-720p-font130")
    }

    private val screen60 = DeviceStats(3840, 2160, 60f, appMb = 310, freeMb = 540)

    /** Экран и приложение; в плеере — ещё серия и поток (просьба с приставки: в каких герцах монитор и аниме). */
    @Test fun frameOverlayShowsScreenAndVideo() {
        var device by mutableStateOf(screen60)
        var video by mutableStateOf<VideoStats?>(null)
        var compiled by mutableStateOf<Boolean?>(false)
        show { FrameOverlay(FrameStats(fps = 58, janky = 12, total = 1400, worstMs = 41), device = device, video = video, compiled = compiled, animations = AnimationMode.Full) }
        compose.onNode(hasText("Экран 3840×2160 · 60 Гц · анимации полные")).assertExists()
        compose.onNode(hasText("Память 310 МБ · свободно 540 МБ · код ещё не скомпилирован")).assertExists()
        compose.onNode(hasText("Аниме", substring = true)).assertDoesNotExist()
        shot("frame-overlay-screen")
        compiled = true
        video = VideoStats(1920, 1080, fps = 23.976f, codec = "H.264", dropped = 3, bufferSec = 32, netMbps = 45.4f)
        compose.waitForIdle()
        compose.onNode(hasText("Аниме 1920×1080 · 23,976 к/с · на 60 Гц неровно")).assertExists()
        compose.onNode(hasText("H.264 · потеряно кадров 3 · буфер 32 с · сеть 45 Мбит/с")).assertExists()
        shot("frame-overlay-video")
        device = screen60.copy(refreshHz = 23.976f)
        compose.waitForIdle()
        compose.onNode(hasText("Аниме 1920×1080 · 23,976 к/с · ровно, ×1")).assertExists()
        video = VideoStats(1920, 1080, codec = "H.265", software = true)
        compose.waitForIdle()
        compose.onNode(hasText("Аниме 1920×1080 · к/с измеряем")).assertExists()
        compose.onNode(hasText("H.265 на процессоре", substring = true)).assertExists()
        video = VideoStats(1920, 1080, varying = true)
        compose.waitForIdle()
        compose.onNode(hasText("Аниме 1920×1080 · частота кадров переменная")).assertExists()
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun frameOverlayVideo720pFont130() {
        show(1.3f) {
            FrameOverlay(
                FrameStats(fps = 60, janky = 123, total = 10_000, worstMs = 67), device = screen60.copy(refreshHz = 59.94f),
                video = VideoStats(1920, 1080, fps = 23.976f, codec = "H.265", software = true, dropped = 1234, bufferSec = 40, netMbps = 145f),
                compiled = false, animations = AnimationMode.Reduced,
            )
        }
        shot("frame-overlay-video-720p-font130")
    }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun emptyLog720pFont130() {
        show(1.3f) { LogSheet(emptyList(), onClear = {}, onClose = {}) }
        compose.onNode(hasText("Ошибок нет")).assertExists()
        shot("settings-error-log-empty-720p-font130")
    }

    @Test fun errorScreenOffersReport() {
        var reports = 0
        show {
            CompositionLocalProvider(LocalReportProblem provides { reports++ }) {
                ErrorState("Не удалось загрузить", "Проверьте подключение к интернету.", onRetry = {})
            }
        }
        key(Key.DirectionRight)
        key(Key.DirectionCenter)
        assertEquals(1, reports)
        shot("error-report-button")
    }
}
