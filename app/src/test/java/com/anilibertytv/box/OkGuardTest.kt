package com.anilibertytv.box

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.designsystem.OkGuard
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class OkGuardTest {
    private val ok = OkGuard()
    private fun stray(action: Int, repeat: Int = 0, key: Int = KeyEvent.KEYCODE_DPAD_CENTER) = ok.isStray(KeyEvent(0, 0, action, key, repeat))

    /** Нажатие, начатое в другом окне, — повторы и отпускание — не наше; следующее обычное — наше. */
    @Test fun pressFromOtherWindowIsSkipped() {
        assertEquals(listOf(true, true), listOf(stray(KeyEvent.ACTION_DOWN, 3), stray(KeyEvent.ACTION_UP)))
        assertEquals(listOf(false, false, false), listOf(stray(KeyEvent.ACTION_DOWN), stray(KeyEvent.ACTION_DOWN, 1), stray(KeyEvent.ACTION_UP)))
        assertEquals("второе отпускание без нажатия", true, stray(KeyEvent.ACTION_UP))
    }

    @Test fun otherKeysPass() {
        for (k in listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) assertEquals(false, stray(KeyEvent.ACTION_UP, key = k))
    }
}
