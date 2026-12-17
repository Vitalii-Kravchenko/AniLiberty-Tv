package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.FranchiseDto
import com.anilibertytv.shared.model.FranchiseReleaseDto
import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.shared.model.ValueDto
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Жалоба с приставки: внизу релиза «Похожие» обрезались (если есть и франшиза), а вверх от
 * «Похожих» и «Команды» фокус уходил за край экрана, и экран не ехал за ним.
 * Проверяем: на каждом шаге вниз и вверх элемент в фокусе виден целиком.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class ReleaseScrollTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val members = listOf(
        "voicing" to "Озвучка" to listOf("Розовый стакан", "Malevich", "Гусь Борис", "Abe", "Hekomi"),
        "timing" to "Работа со звуком" to listOf("Alkhorus"),
        "translating" to "Перевод и адаптация" to listOf("dream_minseok"),
        "decorating" to "Оформление" to listOf("Kuraokami"),
    ).flatMap { (role, nicks) -> nicks.map { MemberDto("${role.first}:$it", ValueDto(role.first, role.second), it) } }

    private val franchise = FranchiseDto(
        id = "f1", name = "Ночь дурака", totalReleases = 3,
        releases = (listOf(Samples.release) + Samples.others.take(2)).mapIndexed { i, r -> FranchiseReleaseDto(sortOrder = i, releaseId = r.id, release = r) },
    )

    /** Настоящие границы, без обрезки краем экрана: за краем boundsInRoot сжимаются в 0..0. */
    private fun focusedBounds(): androidx.compose.ui.geometry.Rect {
        val n = compose.onNode(isFocused()).fetchSemanticsNode()
        val p = n.positionInRoot
        return androidx.compose.ui.geometry.Rect(p.x, p.y, p.x + n.size.width, p.y + n.size.height)
    }

    private fun assertFocusedVisible(step: String) {
        val b = focusedBounds()
        val h = compose.onRoot().fetchSemanticsNode().size.height
        // запас на увеличение карточки в фокусе
        assertTrue("$step: фокус за краем экрана (${b.top}..${b.bottom} из $h)", b.top >= -4f && b.bottom <= h + 4f)
    }

    private fun press(k: Key) {
        compose.onRoot().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    @Test fun focusedRowAlwaysVisible() {
        val data = Samples.releaseData.copy(release = Samples.release.copy(members = members), franchise = franchise, similar = Samples.others.drop(2))
        compose.setContent {
            AniLibertyTheme { AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(data), Samples.timecodes, {}) } }
        }
        compose.waitForIdle()
        var last = focusedBounds()
        var downs = 0
        // вниз до самого конца страницы
        repeat(20) {
            press(Key.DirectionDown)
            assertFocusedVisible("вниз #${it + 1}")
            val b = focusedBounds()
            if (b != last) downs++
            last = b
        }
        assertTrue("дошли до низа: $downs шагов", downs >= 6)
        // и обратно наверх
        repeat(20) {
            press(Key.DirectionUp)
            assertFocusedVisible("вверх #${it + 1}")
        }
    }
}
