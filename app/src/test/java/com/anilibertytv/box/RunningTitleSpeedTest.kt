package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.AniLibertyTheme
import com.anilibertytv.box.core.designsystem.AppMotionScale
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.RunningTitle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Анимации в Android замедлены (так снимаем записи для README) — бегущая строка вместе с ними; ускорены — как обычно. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class RunningTitleSpeedTest {
    private val scale = AppMotionScale()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>(effectContext = scale)

    /** Когда строка побежала и сколько бежала один проход, мс. */
    private fun run(factor: Float): Pair<Int, Int> {
        scale.set(factor)
        val running = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent { AniLibertyTheme { RunningTitle("Небеса у берегов Красной реки и ещё немного", { true }, AppType.BodyL, Modifier.width(200.dp), runs = 1, running = running) } }
        fun until(value: Boolean): Int { var ms = 0; while (running.value != value && ms < 120_000) { compose.mainClock.advanceTimeBy(100); ms += 100 }; return ms }
        return until(true) to until(false)
    }

    @Test fun usual() = check(1f, 1f)
    @Test fun slowed() = check(5f, 5f)
    @Test fun faster() = check(0.5f, 1f)
    @Test fun off() = check(0f, 1f)

    private fun check(factor: Float, times: Float) {
        val (start, pass) = run(factor)
        assertEquals("начало", 900f * times, start.toFloat(), 100f + 100f * times)
        assertEquals("проход: $pass", PASS_MS * times, pass.toFloat(), 0.05f * PASS_MS * times + 200f)
    }

    private companion object { const val PASS_MS = 8_200f }
}
