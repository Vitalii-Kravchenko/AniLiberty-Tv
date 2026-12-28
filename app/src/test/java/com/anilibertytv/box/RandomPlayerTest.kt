package com.anilibertytv.box

import com.anilibertytv.shared.player.Quality
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.datastore.SkipMode
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.feature.player.PLAYER_ROOT_TAG
import com.anilibertytv.box.feature.player.PlayerActions
import com.anilibertytv.box.feature.player.PlayerContent
import com.anilibertytv.box.feature.player.PlayerUi
import com.anilibertytv.box.feature.player.Problem
import com.anilibertytv.box.feature.player.Tick
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.model.SkipRangeDto
import com.anilibertytv.shared.player.PlaybackRules
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

/**
 * Случайный пульт в плеере, на компьютере: видео — подставное, но время идёт, начинаются и кончаются
 * опенинг с эндингом, появляется карточка следующей серии, моргает сеть. После каждой очереди нажатий
 * пульт должен работать: фокус один и виден, «Назад» выводит из плеера, меню само прячется, а следующая
 * серия включается, только если её и просили. Другая очередь: `REMOTE_SEED=5 ./gradlew … --rerun`.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class RandomPlayerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val episodes = Samples.episodes.map { it.copy(duration = DURATION, opening = SkipRangeDto(20, 60), ending = SkipRangeDto(DURATION - 40, DURATION - 5)) }
    private var ui by mutableStateOf(Samples.player.copy(episodes = episodes, episode = episodes[1], similar = Samples.others))
    private val tick = mutableStateOf(Tick(positionMs = 0, durationMs = DURATION * 1000L, isPlaying = true, buffering = false))
    private var backs = 0

    /** Подставной плеер: ведёт себя как PlayerViewModel, только серия длится 5 минут. */
    private inner class Fake : PlayerActions {
        val calls = mutableListOf<String>()
        var playing = true
        var pos = 0L
        var stall = 0
        var target: Long? = null
        var commitIn = -1L
        var dismissed = false
        var ended = false
        val skipped = mutableSetOf<PlaybackRules.Segment>()

        private fun shown() = target ?: pos
        private fun open(ep: EpisodeDto) { ui = ui.copy(episode = ep, finished = false, problem = null); pos = 0; playing = true; stall = 1_000; target = null; commitIn = -1; dismissed = false; ended = false; skipped.clear(); publish() }
        fun publish() {
            val ep = ui.episode!!
            val segment = PlaybackRules.segmentAt(pos / 1000.0, ep.opening, ep.ending)?.takeIf { it !in skipped }
            val near = pos >= PlaybackRules.nextCardFrom(DURATION, ep.ending, ui.settings.nextCountdownSec) * 1000L
            tick.value = Tick(
                positionMs = pos, durationMs = DURATION * 1000L, bufferedMs = pos + 20_000, isPlaying = playing && stall <= 0 && !ended && normal(),
                buffering = stall > 0, targetMs = target, segment = segment, nextCard = ui.next != null && !dismissed && near && ui.resumeAsk == null,
            )
        }
        private fun normal() = ui.problem == null && !ui.finished && ui.release != null && ui.resumeAsk == null
        fun step(ms: Long) {
            if (commitIn > 0) { commitIn -= ms; if (commitIn <= 0) { commitIn = -1; commitSeek() } }
            if (stall > 0) stall -= ms.toInt()
            else if (playing && normal() && !ended) {
                pos += ms
                if (pos >= DURATION * 1000L) {
                    ended = true
                    if (ui.next == null) ui = ui.copy(finished = true) else if (!dismissed && ui.settings.autoNext) playNext()
                }
            }
            publish()
        }
        override fun togglePlay() { calls += "toggle"; playing = !playing; answered(); publish() }
        /** ▶ на вопрос «Продолжить с …» — тот же ответ «Продолжить» (PlayerListener). */
        private fun answered() { if (playing && ui.resumeAsk != null) ui = ui.copy(resumeAsk = null) }
        override fun play() { calls += "play"; playing = true; answered(); publish() }
        override fun pause() { calls += "pause"; playing = false; publish() }
        override fun seekBy(deltaSec: Int) { scrub(deltaSec); commitIn = com.anilibertytv.box.feature.player.SEEK_APPLY_MS }
        override fun scrubBy(deltaSec: Int) { scrub(deltaSec); commitIn = -1 }
        private fun scrub(d: Int) { target = (shown() + d * 1000L).coerceIn(0, DURATION * 1000L - 1_000); publish() }
        override fun commitSeek() { val t = target ?: return; pos = t; target = null; commitIn = -1; ended = false; stall = 300; skipped.clear(); publish() }
        override fun cancelScrub() { target = null; commitIn = -1; publish() }
        override fun skip() { calls += "skip"; val s = tick.value.segment ?: return; val ep = ui.episode!!; pos = PlaybackRules.skipTarget(s, ep.opening, ep.ending)!! * 1000L; skipped += s; publish() }
        override fun answerResume(fromStart: Boolean) { calls += "resume"; ui = ui.copy(resumeAsk = null); if (fromStart) pos = 0; playing = true; publish() }
        override fun playNext() { calls += "next"; ui.next?.let(::open) }
        override fun playFromCard(id: String) { calls += "card"; if (ui.next?.id == id) open(ui.next!!) }
        override fun playPrevious() { calls += "previous"; ui.previous?.let(::open) }
        override fun playEpisode(ep: EpisodeDto) { calls += "episode"; open(ep) }
        override fun restartRelease() { calls += "restart"; open(episodes[0]) }
        override fun dismissNext() { calls += "dismiss"; dismissed = true; publish() }
        override fun retry() { calls += "retry"; ui = ui.copy(problem = null, release = Samples.release); stall = 500; publish() }
        override fun failedQuality(q: Quality) { calls += "lower"; ui = ui.copy(problem = null); stall = 500; publish() }
        override fun clearToast() { ui = ui.copy(toast = null) }
    }

    private val fake = Fake()

    private fun pass(ms: Long) {
        var left = ms
        while (left > 0) {
            val s = minOf(left, 100)
            fake.step(s)
            Snapshot.sendApplyNotifications()
            compose.mainClock.advanceTimeBy(s)
            left -= s
        }
    }

    private fun focus(): String {
        val n = compose.onAllNodes(isFocused()).fetchSemanticsNodes()
        if (n.size != 1) return "фокуса ${n.size}"
        val c = n[0].config
        if (c.getOrNull(SemanticsProperties.TestTag) == PLAYER_ROOT_TAG) return ROOT
        return (c.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + c.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString(" ").take(40)
    }

    private fun menu() = compose.onAllNodes(hasContentDescription("Пауза") or hasContentDescription("Смотреть"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun back() { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() } }

    private fun state() = "место ${fake.pos / 1000} с, ${if (fake.playing) "играет" else "пауза"}, ${if (ui.problem != null) "ошибка " else ""}${if (ui.finished) "конец " else ""}${if (ui.resumeAsk != null) "вопрос " else ""}" +
        "${tick.value.segment ?: ""}${if (tick.value.nextCard) " карточка" else ""}"

    private fun check(scale: Float = 1f, start: PlayerUi = ui) {
        ui = start
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                AniLibertyTheme { PlayerContent(ui, tick, fake, onBack = { backs++ }, onOpenRelease = {}) }
            }
        }
        pass(1_000)
        val seed = 7_00 + (System.getenv("REMOTE_SEED")?.toInt() ?: 0)
        val random = Random(seed)
        val bad = mutableListOf<String>()
        val places = sortedMapOf<String, Int>()
        val pressed = sortedMapOf<String, Int>()
        val keys = listOf(Key.DirectionCenter to "OK", Key.DirectionLeft to "←", Key.DirectionRight to "→", Key.DirectionUp to "↑", Key.DirectionDown to "↓", Key.MediaPlayPause to "⏯", Key.MediaNext to "⏭", Key.MediaFastForward to "⏩")
        repeat(System.getenv("REMOTE_ROUNDS")?.toInt() ?: 200) { round ->
            val from = focus() + ", " + state()
            val path = StringBuilder()
            repeat(random.nextInt(1, 9)) {
                val pause = random.nextLong(30, 700)
                when (random.nextInt(30)) {
                    0 -> { path.append("[время] "); fake.pos = listOf(15L, 55L, DURATION - 45L, DURATION - 12L).random(random) * 1000; fake.ended = false; fake.skipped.clear(); fake.publish(); pass(pause) }
                    1 -> { path.append("[сеть] "); if (ui.problem == null) { ui = ui.copy(problem = Problem.Playback("ERROR", offline = random.nextBoolean())); fake.publish() } else fake.retry(); pass(pause) }
                    2 -> { path.append("[грузит] "); fake.stall = random.nextInt(200, 3_000); pass(pause) }
                    3 -> if (random.nextInt(3) == 0) { path.append("[вопрос] "); fake.playing = false; ui = ui.copy(resumeAsk = 100); fake.publish(); pass(pause) }
                    4, 5, 6 -> { path.append("Назад$pause "); back(); pass(pause) }
                    else -> {
                        val (key, name) = keys[random.nextInt(100).let { if (it < 30) 0 else if (it < 45) 1 else if (it < 65) 2 else if (it < 80) 3 else if (it < 95) 4 else (5..7).random(random) }]
                        val was = focus(); val calls = fake.calls.size
                        path.append(name).append(pause).append(' ')
                        if (random.nextInt(12) == 0) {
                            path.append("(держим) ")
                            compose.onRoot().performKeyInput { keyDown(key); advanceEventTime(900); keyUp(key) }
                        } else compose.onRoot().performKeyInput { pressKey(key, random.nextLong(10, 120)) }
                        // что нажалось сразу, до того как время само что-то сделало
                        val did = fake.calls.drop(calls)
                        // «Пропустить» и карточка срабатывают и сами, когда кончился отсчёт
                        if (did.count { it != "skip" && it != "card" } > 1) bad += "№$round одно нажатие $name на «$was» — $did"
                        for (c in did) pressed.merge("$name на «$was» → $c", 1, Int::plus)
                        pass(pause)
                    }
                }
                path.append("‹").append(focus()).append("› ")
            }
            pass(1_200)
            // меню могло как раз гаснуть: фокус уже ушёл, а кнопки ещё видны
            if (focus() == ROOT && menu()) pass(600)
            val now = focus()
            places.merge(now, 1, Int::plus)
            if (now.startsWith("фокуса") || now.isEmpty()) bad += "№$round «$now»: $from → $path → ${state()}"
            if (now == ROOT && (menu() || ui.problem != null || ui.finished || ui.resumeAsk != null)) bad += "№$round фокус не на кнопке: $from → $path → ${state()}"
            // тишина: меню прячется само, а «Назад» выводит из плеера не позже пятого раза
            if (random.nextInt(4) == 0) {
                val before = backs
                var n = 0
                while (backs == before && n < 8) { back(); n++; pass(400) }
                if (n > 5) bad += "№$round «Назад» ×$n: $from → $path → ${state()}"
            }
            if (random.nextInt(6) == 0 && fake.playing && ui.problem == null && !ui.finished && ui.resumeAsk == null) {
                fake.pos = 100_000; fake.stall = 0; fake.ended = false
                val at = focus()
                pass(6_000)
                // открытая панель держит меню, пока её не закроют
                val panel = compose.onAllNodes(hasContentDescription("Выбрано"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() || compose.onAllNodes(hasText("Эпизоды") and !hasClickAction()).fetchSemanticsNodes().isNotEmpty()
                if (menu() && fake.target == null && !panel) bad += "№$round меню не спряталось само ($at → ${focus()}): $from → $path → ${state()}"
            }
        }
        println(places.entries.joinToString("\n") { "ФОКУС ${it.key}: ${it.value}" })
        println(pressed.entries.joinToString("\n") { "НАЖАТО ${it.key}: ${it.value}" })
        assertTrue("плохо ${bad.size}, очередь $seed\n" + bad.take(12).joinToString("\n"), bad.isEmpty())
    }

    @Test fun player() = check()

    /** Крупный текст, автопропуск, следующая серия — только по кнопке. */
    @Test fun playerOtherSettings() =
        check(1.3f, ui.copy(settings = ui.settings.copy(autoNext = false, skipOpening = SkipMode.Countdown, skipEnding = SkipMode.Countdown)))

    private companion object {
        const val DURATION = 300
        const val ROOT = "весь экран"
    }
}
