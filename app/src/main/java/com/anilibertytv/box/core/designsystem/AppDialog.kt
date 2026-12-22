package com.anilibertytv.box.core.designsystem

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Диалог во весь экран. У окна диалога своя плотность из системы: без этой обёртки в нём не
 * действовал предел текста 130% (§3.7 п.8) и при крупном системном шрифте диалог мог вылезти
 * за края. Плотность берём у экрана, из которого диалог открыт.
 */
@Composable
fun AppDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    // окно диалога получает кнопки не сразу: «Назад» в этот миг уходило экрану под ним, и диалог
    // оставался открытым (проверка на эмуляторе, пункт 41.5)
    BackHandler(onBack = onDismissRequest)
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}
