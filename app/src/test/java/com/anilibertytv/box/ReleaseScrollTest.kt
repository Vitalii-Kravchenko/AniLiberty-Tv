package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.getOrNull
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
import androidx.compose.ui.test.hasText
import org.junit.Assert.assertEquals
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

    /** Ряд серий прокрутили до 40-й и выбрали «51–100»: он начинается с 51-й, а не с 90-й. */
    @Test fun episodeRangeStartsFromItsFirst() {
        val many = (1..120).map { Samples.episodes[0].copy(id = "m$it", name = null, ordinal = it.toDouble(), sortOrder = it) }
        val data = Samples.releaseData.copy(release = Samples.release.copy(episodes = many, episodesTotal = 120))
        compose.setContent {
            AniLibertyTheme { AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(data), emptyMap(), {}) } }
        }
        compose.waitForIdle()
        fun words() = compose.onNode(isFocused()).fetchSemanticsNode().config.let { c ->
            (c.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text).orEmpty().map { it.text } +
                c.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
        }
        repeat(10) { if ("Эпизод 1" !in words()) press(Key.DirectionDown) }
        assertTrue(words(), "Эпизод 1" in words())
        repeat(39) { press(Key.DirectionRight) }
        assertTrue(words(), "Эпизод 40" in words())
        press(Key.DirectionUp)
        repeat(3) { if ("51–100" !in words()) press(Key.DirectionRight) }
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        assertTrue("после «51–100» фокус на: ${words()}", "Эпизод 51" in words())
        assertFocusedVisible("51-я серия")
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

    /**
     * Случайный пульт на эмуляторе: текст 130 %, длинное название и плашка «Нет соединения» — шапка
     * выше экрана, и описание в фокусе оставалось за нижним краем.
     */
    @Test fun tallHeaderIsScrolled() {
        val long = Samples.release.copy(
            name = Samples.release.name.copy(main = "Операция: Семейка Ёдзакура 2. Часть 2 и ещё одно длинное название"),
            description = "Описание аниме, которое занимает несколько строк. ".repeat(12), members = members,
        )
        val data = Samples.releaseData.copy(release = long, franchise = franchise, similar = Samples.others.drop(2), offline = true)
        compose.setContent {
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, 1.3f),
            ) {
                AniLibertyTheme { AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(data), Samples.timecodes, {}) } }
            }
        }
        compose.waitForIdle()
        val start = focusedBounds()
        assertFocusedVisible("сначала")
        repeat(8) { press(Key.DirectionDown); assertFocusedVisible("вниз #${it + 1}: ${focusedText().take(30)}") }
        repeat(8) { press(Key.DirectionUp); assertFocusedVisible("вверх #${it + 1}: ${focusedText().take(30)}") }
        // наверху страница снова с самого начала
        repeat(3) { press(Key.DirectionLeft) }
        press(Key.DirectionRight)
        assertFocusedVisible("снова наверху")
        assertEquals("страница не вернулась к началу", start.top, focusedBounds().top, 90f)
    }

    /** Название карточки в фокусе (первый текст внутри). */
    private fun focusedText(): String =
        compose.onNode(isFocused()).fetchSemanticsNode().let { n ->
            n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()
                ?: n.children.flatMap { c -> c.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }.orEmpty() }.joinToString()
        }

    /**
     * Жалоба с приставки (#11): в «Сезонах и частях» → на вторую карточку, ↓ в «Похожие», ↑ обратно —
     * ряды дёргались (если справа ещё есть карточки). Покадрово: при входе в ряд карточки ряда
     * не прыгают туда-обратно.
     */
    @Test fun returnToRowDoesNotJerk() {
        val fr = franchise.copy(totalReleases = 6, releases = (listOf(Samples.release) + Samples.others.take(5)).mapIndexed { i, r -> FranchiseReleaseDto(sortOrder = i, releaseId = r.id, release = r) })
        val data = Samples.releaseData.copy(release = Samples.release.copy(members = members), franchise = fr, similar = Samples.others.drop(5) + Samples.others.take(3).map { it.copy(id = it.id + 500, alias = it.alias + "x") })
        compose.setContent {
            AniLibertyTheme { AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(data), Samples.timecodes, {}) } }
        }
        compose.waitForIdle()
        var guard = 0
        while (!focusedText().contains("Вы здесь") && guard++ < 15) press(Key.DirectionDown)
        assertTrue("не дошли до «Сезонов и частей»", focusedText().contains("Вы здесь"))
        press(Key.DirectionRight)
        val second = focusedText()
        press(Key.DirectionDown)
        assertTrue("не ушли в «Похожие»", focusedText() != second)
        // ↑ — обратно на вторую карточку; первая карточка ряда («Вы здесь») не должна ехать по X
        compose.mainClock.autoAdvance = false
        compose.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        val xs = mutableListOf<Float>()
        repeat(30) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodes(hasText("Вы здесь", substring = true)).fetchSemanticsNodes().firstOrNull()?.let { xs += it.positionInRoot.x }
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals("вернулись не на прежнюю карточку", second, focusedText())
        assertTrue("ряд дёргался по X: $xs", xs.isNotEmpty() && xs.max() - xs.min() <= 1f)
    }
}
