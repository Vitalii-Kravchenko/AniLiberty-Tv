package com.anilibertytv.box

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.feature.player.FrameRateMath.Mode
import com.anilibertytv.box.feature.player.HomeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** Экран возвращается в режим, который был до первой серии (0.8.32). */
@RunWith(AndroidJUnit4::class)
class HomeModeTest {
    private val window = Robolectric.buildActivity(ComponentActivity::class.java).setup().get().window
    private fun wait(s: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(s))
    private fun asked() = window.attributes.preferredDisplayModeId

    private val uhd60 = Mode(7, 3840, 2160, 60f)
    private val fhd120 = Mode(3, 1920, 1080, 120f)

    @Test fun `после серии — прежний режим, потом просьба снята`() {
        HomeMode.leave(uhd60)
        HomeMode.back(window)
        assertEquals(7, asked())
        wait(9)
        assertEquals(0, asked())
        assertNull(HomeMode.mode)
    }

    @Test fun `следующий сезон открыл новый плеер — помним режим до первой серии`() {
        HomeMode.leave(uhd60)
        HomeMode.back(window)
        wait(3)
        HomeMode.leave(fhd120)
        window.attributes = window.attributes.also { it.preferredDisplayModeId = 3 }
        wait(20)
        assertEquals("просьба нового плеера цела", 3, asked())
        assertEquals(uhd60, HomeMode.mode)
        HomeMode.back(window)
        assertEquals(7, asked())
        wait(9)
        assertNull(HomeMode.mode)
    }

    @Test fun `экран не переключали — ничего не просим`() {
        HomeMode.back(window)
        wait(9)
        assertEquals(0, asked())
    }
}
