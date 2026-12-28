package com.anilibertytv.box.feature.seasonal

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** «Оставить сезонное оформление?» с пульта: фокус на «Оставить», → на «Выключить», «Назад» — оставить. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
class SeasonQuestionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val answers = mutableListOf<String>()

    @Before fun show() {
        compose.setContent { SeasonQuestion(still = false, onKeep = { answers += "оставить" }, onTurnOff = { answers += "выключить" }) }
        compose.waitForIdle()
        button("Оставить").assertIsFocused()
    }

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun press(key: Int) {
        val window = checkNotNull(ShadowDialog.getLatestDialog().window)
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) compose.runOnUiThread { window.callback.dispatchKeyEvent(KeyEvent(action, key)) }
        compose.waitForIdle()
    }

    @Test fun okKeeps() { press(KeyEvent.KEYCODE_DPAD_CENTER); assertEquals(listOf("оставить"), answers) }

    @Test fun rightThenOkTurnsOff() {
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        button("Выключить").assertIsFocused()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("выключить"), answers)
    }

    @Test fun backKeeps() { press(KeyEvent.KEYCODE_BACK); assertEquals(listOf("оставить"), answers) }
}
