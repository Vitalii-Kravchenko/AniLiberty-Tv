package com.anilibertytv.box.feature.placeholder

import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppType

/** Заглушка раздела, который появится на следующих этапах (PLAN §10). */
@Composable
fun PlaceholderScreen(title: String, stage: Int) {
    Column(Modifier.fillMaxSize().padding(horizontal = AppDimens.SafeH, vertical = AppDimens.SafeV)) {
        Text(title, style = AppType.H1)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.stage_placeholder, stage), style = AppType.BodyL, color = AppColors.Muted)
    }
}
