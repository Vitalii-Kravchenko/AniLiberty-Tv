package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.LibraryMarks
import com.anilibertytv.box.core.designsystem.LocalLibraryMarks
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.common.ReleaseGrid
import com.anilibertytv.box.feature.common.ReleaseGridCard
import com.anilibertytv.box.feature.home.HomeContent
import com.anilibertytv.box.feature.release.AccountActions
import com.anilibertytv.box.feature.release.ReleaseAccount
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.account.CollectionType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** ♥, коллекции и оценка на релизе, значки на постерах (этап 3, макеты 01, 05, 06). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class LibraryScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** Фокус на кнопку и OK с пульта: кнопки tv-material нажимаются клавишей, а не касанием. */
    private fun press(m: SemanticsMatcher) {
        compose.onNode(m and hasClickAction()).requestFocus()
        compose.waitForIdle()
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    private fun shot(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    private val release = Samples.release.copy(inPlanned = 494, inWatching = 625, inWatched = 77, inPostponed = 26, inAbandoned = 6)
    private val data = Samples.releaseData.copy(release = release)

    private val favorites = setOf(1, 10, 12, 15)
    private val collections = mapOf(1 to CollectionType.Watching, 11 to CollectionType.Planned, 12 to CollectionType.Watched, 14 to CollectionType.Postponed)

    @Composable
    private fun Marks(content: @Composable () -> Unit) {
        val f = remember { mutableStateOf(favorites) }
        val c = remember { mutableStateOf(collections) }
        CompositionLocalProvider(LocalLibraryMarks provides remember { LibraryMarks(f, c) }, content = content)
    }

    private fun release(account: ReleaseAccount, actions: AccountActions = AccountActions(), fontScale: Float = 1f, onLogin: () -> Unit = {}) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    AppScaffold(RailItem.Home, {}) {
                        ReleaseContent(UiState.Content(data), Samples.timecodes, {}, onLogin = onLogin, account = account, actions = actions)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private val user = ReleaseAccount(signedIn = true, favorite = true, favorites = 2_432, collection = CollectionType.Watching, rating = 8)

    @Test fun releaseSignedIn() {
        release(user)
        compose.onNode(hasText("Смотрю")).assertExists()
        compose.onNode(hasText("Ваша оценка 8")).assertExists()
        compose.onNode(hasText("2\u00A0432")).assertExists()
        shot("release-account")
    }

    @Test fun releaseGuestGoesToLogin() {
        var login = 0
        release(ReleaseAccount(), onLogin = { login++ })
        press(hasText("В коллекцию"))
        press(hasText("Оценить"))
        compose.waitForIdle()
        assertEquals(2, login)
        shot("release-guest")
    }

    @Test fun collectionSheet() {
        var picked: CollectionType? = CollectionType.Watching
        var acc by mutableStateOf(user)
        compose.setContent {
            AniLibertyTheme {
                AppScaffold(RailItem.Home, {}) {
                    ReleaseContent(
                        UiState.Content(data), Samples.timecodes, {}, account = acc,
                        actions = AccountActions(setCollection = { picked = it; acc = acc.copy(collection = it) }),
                    )
                }
            }
        }
        press(hasText("Смотрю"))
        compose.waitForIdle()
        compose.onNode(hasText("Добавить в коллекцию")).assertExists()
        compose.onNode(hasText("Убрать из коллекции")).assertExists()
        compose.onNode(hasText("625")).assertExists()
        shot("release-collection")
        press(hasText("Просмотрено"))
        compose.waitForIdle()
        assertEquals(CollectionType.Watched, picked)
        // панель закрылась, кнопка показывает новую коллекцию
        compose.onNode(hasText("Добавить в коллекцию")).assertDoesNotExist()
        compose.onNode(hasText("Просмотрено")).assertExists()
    }

    @Test fun ratingSheet() {
        var picked: Int? = 8
        release(user, AccountActions(setRating = { picked = it }))
        press(hasText("Ваша оценка 8"))
        compose.waitForIdle()
        compose.onNode(hasText("Снять оценку")).assertExists()
        shot("release-rating")
        press(hasText("Снять оценку"))
        compose.waitForIdle()
        assertEquals(null, picked)
    }

    @Test fun releaseAccountFont130() { release(user, fontScale = 1.3f); shot("release-account-font130") }

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun releaseAccount720p() { release(user); shot("release-account-720p") }

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun releaseAccount21x9() { release(user); shot("release-account-21x9") }

    // ── значки на постерах ──

    private fun grid(fontScale: Float = 1f) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme {
                    Marks {
                        AppScaffold(RailItem.Catalog, {}) {
                            ReleaseGrid(listOf(release) + Samples.others) { r, _, w -> ReleaseGridCard(r, w, onOpen = {}) }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test fun posterMarksGrid() { grid(); shot("poster-marks-grid") }

    @Test fun posterMarksGridFont130() { grid(1.3f); shot("poster-marks-grid-font130") }

    @Test fun posterMarksHome() {
        compose.setContent {
            AniLibertyTheme {
                Marks {
                    AppScaffold(RailItem.Home, {}) { HomeContent(UiState.Content(Samples.home), Samples.continueItems, loginHint = false, onRetry = {}, deviceOnly = false) }
                }
            }
        }
        compose.waitForIdle()
        shot("poster-marks-home")
    }
}
