package com.anilibertytv.box

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.tv.material3.Text
import com.anilibertytv.box.core.designsystem.AppDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** «Назад» сразу после открытия: кнопку ещё получает экран под диалогом, а закрыться должен диалог. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AppDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun backBeforeDialogGetsFocusClosesIt() {
        var open by mutableStateOf(true)
        compose.setContent { if (open) AppDialog(onDismissRequest = { open = false }) { Text("Панель") } }
        compose.onNode(hasText("Панель")).assertExists()
        // именно окно экрана, а не диалога
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNode(hasText("Панель")).assertDoesNotExist()
    }

    /** Нажали «Назад» ещё на экране, отпустили уже в окне диалога: система такое нажатие теряла. */
    @Test fun backReleasedInDialogClosesIt() {
        var closed by mutableStateOf(0)
        compose.setContent { if (closed == 0) AppDialog(onDismissRequest = { closed++ }) { Text("Панель") } }
        compose.waitForIdle()
        val window = checkNotNull(ShadowDialog.getLatestDialog().window)
        compose.runOnUiThread { window.callback.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)) }
        compose.waitForIdle()
        assertEquals(1, closed)
        compose.onNode(hasText("Панель")).assertDoesNotExist()
    }

    /** Обычное «Назад» — нажали и отпустили в диалоге — закрывает один раз. */
    @Test fun usualBackClosesOnce() {
        var closed by mutableStateOf(0)
        compose.setContent { AppDialog(onDismissRequest = { closed++ }) { Text("Панель") } }
        compose.waitForIdle()
        val window = checkNotNull(ShadowDialog.getLatestDialog().window)
        compose.runOnUiThread {
            window.decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            window.decorView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        compose.waitForIdle()
        assertEquals(1, closed)
    }
}
