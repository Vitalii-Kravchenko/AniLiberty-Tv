package com.anilibertytv.box.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anilibertytv.box.R

/** Значок приложения: белая монограмма «AL» на красном квадрате (как PWA-иконка сайта). */
@Composable
fun AppLogoBadge(modifier: Modifier = Modifier, size: Dp = 36.dp) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(AppColors.Brand),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.logo_white), contentDescription = "AniLiberty", modifier = Modifier.padding(size * 0.14f))
    }
}
