package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.release.ReleaseAccount
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.account.CollectionType
import com.anilibertytv.shared.progress.LocalTimecode
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Кнопки на странице аниме — в одну строку (макет 05), какой бы длинной ни была первая. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ButtonLineTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val airing = Samples.release.copy(isOngoing = true, isInProduction = true, episodesTotal = 24)
        .let { r -> r.copy(episodes = r.episodes.dropLast(1) + r.episodes.last().copy(ordinal = 12.0)) }

    private fun at(positionSec: Int, watched: Boolean) = airing.episodes.last().let { e ->
        mapOf(e.id to LocalTimecode(e.id, airing.id, airing.alias, airing.name.main, null, e.number, null, null, positionSec, 1420, watched, 10))
    }

    private fun one() {
        var seen by mutableStateOf(at(1420, true))
        var account by mutableStateOf(ReleaseAccount())
        var scale by mutableStateOf(1f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                AniLibertyTheme { AppScaffold(RailItem.My, {}) { ReleaseContent(UiState.Content(Samples.releaseData.copy(release = airing)), seen, {}, account = account) } }
            }
        }
        val collections = listOf(null) + CollectionType.entries
        for (s in listOf(1f, 1.15f, 1.3f)) for ((name, tc) in listOf("Пересмотреть Э" to at(1420, true), "Продолжить" to at(751, false))) for (c in collections) {
            scale = s; seen = tc; account = ReleaseAccount(signedIn = true, favorite = true, favorites = 9_966, collection = c)
            compose.waitForIdle()
            val main = compose.onNode(hasText(name, substring = true) and hasClickAction())
            val fav = compose.onNode(hasText("9\u00A0966") and hasClickAction())
            val col = compose.onNode(hasContentDescription(label(c)) and hasClickAction())
            fun SemanticsNodeInteraction.box() = getUnclippedBoundsInRoot()
            val what = "$name, ${label(c)}, шрифт $s: ${main.box()} ${fav.box()} ${col.box()}"
            println(what)
            assertTrue("в одну строку — $what", kotlin.math.abs((main.box().top - col.box().top).value) < 1f)
            assertTrue("в безопасной зоне — $what", col.box().right <= 912.5.dp)
            assertTrue("не налезает — $what", col.box().left >= fav.box().right + 7.dp)
            if (c == null) captureScreen("build/outputs/roborazzi/buttons-${name.take(5)}-$s.png")
        }
    }

    private fun label(c: CollectionType?) = when (c) {
        null -> "В коллекцию"
        CollectionType.Watching -> "Смотрю"
        CollectionType.Planned -> "Запланировано"
        CollectionType.Watched -> "Просмотрено"
        CollectionType.Postponed -> "Отложено"
        CollectionType.Abandoned -> "Брошено"
    }

    @Test fun oneLine() = one()
}
