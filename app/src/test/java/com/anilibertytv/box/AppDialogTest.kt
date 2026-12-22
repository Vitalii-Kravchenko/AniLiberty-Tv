package com.anilibertytv.box

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.tv.material3.Text
import com.anilibertytv.box.core.designsystem.AppDialog
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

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
}
