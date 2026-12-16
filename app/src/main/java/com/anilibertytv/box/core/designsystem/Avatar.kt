package com.anilibertytv.box.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.anilibertytv.shared.team.TeamDirectory

/** Градиенты аватаров (макеты 08, 21): цвет выбирается по нику, у одного человека он всегда один. */
private val AvatarGradients = listOf(
    Color(0xFF7B4FD6) to Color(0xFFE0418A),
    Color(0xFFE5484D) to Color(0xFFF59E0B),
    Color(0xFF14946E) to Color(0xFF3FA7E0),
    Color(0xFFB0249C) to Color(0xFFF0413D),
    Color(0xFF6D5AE6) to Color(0xFFB84FC9),
    Color(0xFFE8484A) to Color(0xFFF07A2E),
)

/** Круг с инициалом вместо аватара: аватаров API не отдаёт (§4.4). */
@Composable
fun InitialAvatar(nickname: String, size: Dp, modifier: Modifier = Modifier) {
    val (a, b) = AvatarGradients[Math.floorMod(nickname.lowercase().hashCode(), AvatarGradients.size)]
    Box(
        modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(a, b))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            TeamDirectory.initial(nickname),
            style = AppType.H1.copy(fontSize = (size.value * 0.42f).sp, lineHeight = (size.value * 0.5f).sp, fontWeight = FontWeight.Bold),
            color = Color.White,
            maxLines = 1,
        )
    }
}
