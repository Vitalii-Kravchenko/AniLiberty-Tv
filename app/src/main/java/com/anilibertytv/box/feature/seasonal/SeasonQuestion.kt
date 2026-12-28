package com.anilibertytv.box.feature.seasonal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.feature.common.DialogPanel

/**
 * «Оставить сезонное оформление?» (§3.8): один раз — при первом запуске или после обновления до 1.0.
 * [still] — на слабой приставке украшения неподвижны ([SeasonHost.still]), о рывках говорить незачем.
 * Главная под окном затемнена не до конца: оформление, о котором речь, видно за ним. Назад = «Оставить».
 */
@Composable
fun SeasonQuestion(still: Boolean, onKeep: () -> Unit, onTurnOff: () -> Unit) {
    AppDialog(onDismissRequest = onKeep) { SeasonQuestionContent(still, onKeep, onTurnOff) }
}

/** Содержимое без окна диалога (для скриншот-тестов). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeasonQuestionContent(still: Boolean, onKeep: () -> Unit, onTurnOff: () -> Unit) {
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        DialogPanel(maxWidth = 540.dp) {
            Column {
                Text(stringResource(R.string.season_question), style = AppType.H2)
                Spacer(Modifier.height(10.dp))
                Text(stringResource(if (still) R.string.season_question_still else R.string.season_question_text), style = AppType.Body, color = AppColors.Muted)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(if (still) R.string.season_question_still_more else R.string.season_question_lags), style = AppType.Body, color = AppColors.Muted)
                Spacer(Modifier.height(22.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppButton(stringResource(R.string.season_question_keep), onKeep, Modifier.focusRequester(focus), icon = AppIcons.Check)
                    AppButton(stringResource(R.string.season_question_off), onTurnOff)
                }
                Spacer(Modifier.height(18.dp))
                Text(stringResource(R.string.season_question_later), style = AppType.Caption, color = AppColors.Faint)
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
}
