package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.feature.release.ReleaseContent
import com.anilibertytv.box.feature.team.TeamContent
import com.anilibertytv.box.navigation.AppScaffold
import com.anilibertytv.box.navigation.RailItem
import com.anilibertytv.shared.model.MemberDto
import com.anilibertytv.shared.model.TeamDto
import com.anilibertytv.shared.model.TeamRoleDto
import com.anilibertytv.shared.model.TeamUserDto
import com.anilibertytv.shared.model.ValueDto
import com.anilibertytv.shared.team.TeamDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Команда AniLiberty (§4.14, макет 21), команда релиза и карточка участника (§4.4, макет 08). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class TeamScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val teams = listOf("0 Лига", "I Лига", "II Лига", "III Лига", "IV Лига", "Академия", "Не поддаётся классификации лиговой системы")
        .mapIndexed { i, t -> TeamDto("t$i", t, sortOrder = i) }
    private val roles = listOf("Актёр", "Звукорежиссёр", "Дизайнер", "Редактор", "Руководитель релизёров", "Графический локализатор", "Переводчик")
        .mapIndexed { i, r -> TeamRoleDto("r$i", r, sortOrder = i) }
    private val nicks = listOf(
        "Itashi", "Amikiri", "Dejz", "Crowley", "Malevich", "RENIE", "Abe", "Shelt", "Quin", "SwiXit", "Tuxoid", "GFriend",
        "Evrey or Zizika", "Noktum", "Rossik666", "Spiny", "GeeKaZ0iD", "Quld", "Hekomi", "Kuraokami", "dikobraz", "Alkhorus",
    )
    private val users = nicks.mapIndexed { i, n ->
        TeamUserDto(
            id = "u$i", nickname = n, sortOrder = i, team = teams[if (i < 12) 2 else i % teams.size],
            roles = when {
                i % 5 == 3 -> listOf(roles[2], roles[3], roles[6])
                i == 10 || i == 11 -> listOf(roles[4])
                i == 15 -> listOf(roles[5])
                else -> listOf(roles[i % 2])
            },
            isVacation = i == 15, isIntern = i == 17,
        )
    }
    private val dir = TeamDirectory(teams, roles, users)

    private fun focused(): String {
        val c = compose.onAllNodes(isFocused()).onLast().fetchSemanticsNode().config
        return (c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + c.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString(" ")
    }

    private fun key(k: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(k) }
        compose.waitForIdle()
    }

    private fun SemanticsNodeInteraction.press() {
        requestFocus()
        compose.waitForIdle()
        key(Key.DirectionCenter)
    }

    private fun showTeam(fontScale: Float = 1f) {
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme { AppScaffold(RailItem.Settings, {}) { TeamContent(UiState.Content(dir), {}) } }
            }
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
    }

    private fun shot(name: String) = captureScreen("build/outputs/roborazzi/$name.png")

    private fun teamShots(name: String, fontScale: Float = 1f) {
        showTeam(fontScale)
        // как на макете: открыта «II Лига»
        compose.onNode(hasText("II Лига")).requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        shot(name)
    }

    @Test fun team() {
        teamShots("team")
        compose.onNode(hasContentDescription("Spiny", substring = true)).assertDoesNotExist()
        compose.onNode(hasContentDescription("Malevich, Актёр")).assertExists()
    }

    @Test fun teamFont130() = teamShots("team-font130", 1.3f)

    @Config(qualifiers = "ru-w960dp-h540dp-land-television-tvdpi")
    @Test fun team720p() = teamShots("team-720p")

    @Config(qualifiers = "ru-w1260dp-h540dp-land-television-xhdpi")
    @Test fun teamWide() = teamShots("team-21x9")

    @Test fun startsOnAll() {
        showTeam()
        assertEquals(true, focused().startsWith("Все"))
    }

    /** Система закрыла приложение, вернулись: открыта та же лига, и фокус на ней. */
    @Test fun sameTeamAfterProcessDeath() {
        val again = StateRestorationTester(compose)
        val state = mutableStateOf<UiState<TeamDirectory>>(UiState.Content(dir))
        again.setContent { AniLibertyTheme { AppScaffold(RailItem.Settings, {}) { TeamContent(state.value, {}) } } }
        compose.waitForIdle()
        compose.onNode(hasText("II Лига")).requestFocus()
        compose.waitForIdle()
        val was = focused()
        state.value = UiState.Loading
        again.emulateSavedInstanceStateRestore()
        state.value = UiState.Content(dir)
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        assertEquals(was, focused())
    }

    @Test fun badgesAndMoreRoles() {
        showTeam()
        compose.onNode(hasContentDescription("Spiny, Графический локализатор, В отпуске")).assertExists()
        compose.onNode(hasContentDescription("Quld, Звукорежиссёр, Стажёр")).assertExists()
        compose.onNode(hasContentDescription("Crowley, Дизайнер +2")).assertExists()
    }

    @Test fun roleFilter() {
        showTeam()
        compose.onNode(hasText("Все роли")).press()
        compose.mainClock.advanceTimeBy(400)
        shot("team-roles")
        compose.onAllNodes(hasText("Дизайнер")).onLast().press()
        compose.mainClock.advanceTimeBy(400)
        compose.onNode(hasContentDescription("Crowley, Дизайнер +2")).assertExists()
        compose.onNode(hasContentDescription("Malevich, Актёр")).assertDoesNotExist()
    }

    /** Выбрана роль внизу списка — панель открывается сразу на ней, а не с фокусом за краем. */
    @Test fun rolesOpenOnPicked() {
        val many = (0 until 16).map { TeamRoleDto("m$it", "Роль $it", sortOrder = it) }
        val people = many.mapIndexed { i, r -> TeamUserDto(id = "p$i", nickname = "ник$i", sortOrder = i, team = teams[2], roles = listOf(r)) }
        compose.setContent { AniLibertyTheme { AppScaffold(RailItem.Settings, {}) { TeamContent(UiState.Content(TeamDirectory(teams, many, people)), {}) } } }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(400)
        compose.onNode(hasText("Все роли")).press()
        compose.mainClock.advanceTimeBy(400)
        repeat(16) { key(Key.DirectionDown) }
        assertTrue(focused(), "Роль 15" in focused())
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onAllNodes(hasText("Роль 15")).onFirst().press()
        compose.mainClock.advanceTimeBy(1_500)
        assertTrue(focused(), "Роль 15" in focused())
        val row = compose.onAllNodes(isFocused()).onLast().fetchSemanticsNode()
        assertTrue("видна целиком: ${row.boundsInRoot}", row.boundsInRoot.height >= row.size.height - 1)
    }

    // ——— команда релиза ———

    private val members = listOf(
        "voicing" to "Озвучка" to listOf("Розовый стакан", "Malevich", "Гусь Борис", "Abe", "Hekomi"),
        "timing" to "Работа со звуком" to listOf("Alkhorus"),
        "translating" to "Перевод и адаптация" to listOf("dream_minseok"),
        "decorating" to "Оформление" to listOf("Kuraokami"),
        "hevc" to "Кодирование HEVC" to listOf("dikobraz"),
    ).flatMap { (role, nicks) -> nicks.map { MemberDto("${role.first}:$it", ValueDto(role.first, role.second), it) } }

    private fun showRelease(fontScale: Float = 1f) {
        val data = Samples.releaseData.copy(release = Samples.release.copy(members = members), team = dir)
        compose.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                AniLibertyTheme { AppScaffold(RailItem.Home, {}) { ReleaseContent(UiState.Content(data), Samples.timecodes, {}) } }
            }
        }
        compose.waitForIdle()
        // как с пульта: вниз до команды, затем вправо на второй ник
        repeat(8) { if (!focused().contains("Розовый стакан")) key(Key.DirectionDown) }
        assertEquals(true, focused().contains("Розовый стакан"))
        key(Key.DirectionRight)
        compose.mainClock.advanceTimeBy(600)
    }

    @Test fun releaseTeam() {
        showRelease()
        compose.onNode(hasText("Кодирование HEVC")).assertExists()
        shot("release-team")
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(400)
        compose.onNode(hasText("II Лига")).assertExists()
        compose.onNode(hasText("Вся команда")).assertExists()
        assertEquals(true, focused().contains("Вся команда"))
        shot("release-member")
    }

    @Test fun releaseMemberFont130() {
        showRelease(1.3f)
        shot("release-team-font130")
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(400)
        shot("release-member-font130")
    }

    @Test fun memberNotInTeam() {
        showRelease()
        key(Key.DirectionRight)
        assertEquals(true, focused().contains("Гусь Борис"))
        key(Key.DirectionCenter)
        compose.mainClock.advanceTimeBy(400)
        compose.onNode(hasText("В ЭТОМ РЕЛИЗЕ")).assertExists()
        compose.onNode(hasText("РОЛИ")).assertDoesNotExist()
    }

    @Test fun similarRowEndStaysPut() {
        showRelease()
        // вниз до «Похожих» и вправо до конца: с последней карточки фокус не прыгает наверх на озвучку
        repeat(6) { if (!focused().contains("Магическая битва")) key(Key.DirectionDown) }
        assertEquals(true, focused().contains("Магическая битва"))
        repeat(Samples.others.size + 2) { key(Key.DirectionRight) }
        compose.mainClock.advanceTimeBy(600)
        assertEquals(focused(), true, focused().contains(Samples.others.last().name.main))
    }
}
