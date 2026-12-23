package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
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
import com.anilibertytv.box.core.update.UpdateSettings
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.feature.login.LoginCodeContent
import com.anilibertytv.shared.account.OtpState
import com.anilibertytv.box.feature.profile.ProfileContent
import com.anilibertytv.box.feature.profile.ProfileStats
import com.anilibertytv.box.feature.settings.NetworkState
import com.anilibertytv.box.feature.settings.PrefetchItem
import com.anilibertytv.box.feature.settings.PrefetchUi
import com.anilibertytv.box.feature.settings.SettingsAccount
import com.anilibertytv.box.feature.settings.SettingsContent
import com.anilibertytv.box.feature.settings.SettingsSection
import com.anilibertytv.box.feature.settings.StorageState
import com.anilibertytv.box.feature.update.UpdateActions
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.mirror.MirrorCheck
import com.anilibertytv.shared.storage.StorageMath.GB
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Края разделов настроек: то, на что нельзя встать (полоса памяти сверху, результаты проверки и
 * пояснения снизу), всё равно можно увидеть стрелками, а ↑ с верхней строки не уводит в другой раздел.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SettingsEdgesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun key(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private val now = System.currentTimeMillis()
    private val storage = StorageState(
        total = 32 * GB, free = 16_800_000_000L, cache = 300_000_000L, episodes = 1_700_000_000L, loaded = true,
        prefetch = PrefetchUi(
            limit = 3_500_000_000L, available = 15_300_000_000L, perEpisode = 700_000_000L, height = 1080, used = 1_700_000_000L,
            items = (1..4).map { PrefetchItem(it, "Аниме $it", null, listOf("5", "6"), 1080, 400_000_000L, now - 60_000) },
        ),
    )
    private val network = NetworkState(checks = (ApiConfig.defaultMirrors + ApiConfig.CDN_HOST).associateWith { MirrorCheck.Ok(120) })

    private fun show(section: SettingsSection, fontScale: Float) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Settings, {}) {
                        SettingsContent(
                            UpdateState.UpToDate(0), UpdateSettings(), true, UpdateActions(), {}, {}, {},
                            initial = section, storage = storage, network = network,
                            account = SettingsAccount(signedIn = true, profile = ProfileDto(id = 1, nickname = "Animeshnik")),
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun words() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { n ->
        (n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }
    private fun inPane() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().all { it.boundsInRoot.left > 380 * 2 }

    /** Сколько пикселей узла с текстом не видно. */
    private fun hidden(text: String): Float {
        val n = compose.onAllNodes(hasText(text, substring = true, ignoreCase = true)).onLast().fetchSemanticsNode()
        return n.size.height - n.boundsInRoot.height
    }

    /** Раздел: верхний и нижний текст, на которые встать нельзя. */
    private fun check(section: SettingsSection, title: String, top: String, bottom: String?, fontScale: Float) {
        show(section, fontScale)
        compose.onAllNodes(hasText(title)).onLast()
        compose.onNode(hasText(title) and androidx.compose.ui.test.hasClickAction()).requestFocus()
        compose.waitForIdle()
        key(Key.DirectionRight)
        val problems = mutableListOf<String>()
        if (!inPane()) problems += "→ не вошёл в раздел: ${words()}"
        repeat(16) { key(Key.DirectionDown) }
        if (!inPane()) problems += "↓ увёл из раздела: ${words()}"
        else if (bottom != null && hidden(bottom) > 1f) problems += "внизу не видно «$bottom»: ${hidden(bottom)} px"
        repeat(20) { key(Key.DirectionUp) }
        if (!inPane()) problems += "↑ увёл из раздела: ${words()}"
        else if (hidden(top) > 1f) problems += "сверху не видно «$top»: ${hidden(top)} px"
        assertEquals("$section, текст $fontScale", emptyList<String>(), problems)
    }

    @Test fun storage() = check(SettingsSection.Storage, "Память и кэш", "Память устройства", "«Картинки и данные»", 1f)
    @Test fun storageLarge() = check(SettingsSection.Storage, "Память и кэш", "Память устройства", "«Картинки и данные»", 1.3f)
    @Test fun network() = check(SettingsSection.Network, "Сеть и зеркала", "Зеркало", "Список зеркал приходит", 1f)
    @Test fun networkLarge() = check(SettingsSection.Network, "Сеть и зеркала", "Зеркало", "Список зеркал приходит", 1.3f)
    @Test fun skips() = check(SettingsSection.Skips, "Опенинги и эндинги", "Опенинги и эндинги", "Отметки опенингов", 1.3f)
    @Test fun ads() = check(SettingsSection.Ads, "Реклама", "Реклама", "Настройки общие", 1.3f)
    @Test fun about() = check(SettingsSection.About, "О приложении", "AniLiberty", null, 1.3f)

    private fun plain(fontScale: Float, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) { AniLibertyTheme { content() } }
        }
        compose.waitForIdle()
    }

    /** Вход: слева только текст, встать не на что — он должен помещаться целиком. */
    private fun login(fontScale: Float) {
        plain(fontScale) { LoginCodeContent(OtpState.Code("482915", 107), onPassword = {}) }
        assertEquals("текст $fontScale", 0f, hidden("Нет аккаунта"), 1f)
    }

    @Test fun login() = login(1f)
    @Test fun loginLarge() = login(1.3f)

    /** Профиль: имя и счётчики над первой строкой возвращаются по ↑. */
    private fun profile(fontScale: Float) {
        plain(fontScale) {
            AppScaffold(RailItem.Settings, {}) {
                ProfileContent(ProfileDto(id = 1, nickname = "Animeshnik"), ProfileStats(favorites = 18), onSignOut = {})
            }
        }
        repeat(8) { key(Key.DirectionDown) }
        val down = words()
        repeat(10) { key(Key.DirectionUp) }
        assertEquals("текст $fontScale, внизу «$down», вверху «${words()}»", 0f, hidden("Animeshnik"), 1f)
    }

    @Test fun profile() = profile(1f)
    @Test fun profileLarge() = profile(1.3f)
}
