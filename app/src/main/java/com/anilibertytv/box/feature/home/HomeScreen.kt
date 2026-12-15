package com.anilibertytv.box.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.FocusScale
import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.ReleaseShortDto

@Composable
fun HomeScreen(viewModel: HomeViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeContent(state, onRetry = viewModel::load)
}

/** Главная этапа 0: проверка сети, зеркал и картинок. Полная главная — этап 2. */
@Composable
fun HomeContent(state: UiState<HomeData>, onRetry: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(top = AppDimens.SafeV, bottom = AppDimens.SafeV),
    ) {
        Text("Главная", style = AppType.H1, modifier = Modifier.padding(start = AppDimens.SafeH))
        Spacer(Modifier.height(8.dp))
        when (state) {
            UiState.Loading -> StatusLine(AppColors.Faint, "Подключение к AniLiberty…")
            UiState.Empty -> StatusLine(AppColors.Warning, "Сервер ответил, но список пуст")
            is UiState.Error -> ErrorBlock(state.message, onRetry)
            is UiState.Content -> {
                val d = state.data
                StatusLine(
                    AppColors.Success,
                    buildString {
                        append("Подключено: ").append(d.mirror.removePrefix("https://"))
                        d.country?.let { append(" · ").append(it) }
                    },
                )
                Spacer(Modifier.height(AppDimens.RowGap))
                Text("Новые эпизоды", style = AppType.RowTitle, modifier = Modifier.padding(start = AppDimens.SafeH))
                Spacer(Modifier.height(16.dp))
                PosterRow(d.latest)
            }
        }
    }
}

@Composable
private fun StatusLine(color: androidx.compose.ui.graphics.Color, text: String) {
    Row(Modifier.padding(start = AppDimens.SafeH), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(10.dp))
        Text(text, style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ErrorBlock(message: String, onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.padding(start = AppDimens.SafeH, top = 48.dp).width(560.dp)) {
        Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.Brand, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(16.dp))
        Text("Нет соединения", style = AppType.H2)
        Spacer(Modifier.height(8.dp))
        Text(
            "Сайт и все зеркала недоступны. Проверьте интернет и попробуйте ещё раз.",
            style = AppType.Body,
            color = AppColors.Muted,
        )
        Spacer(Modifier.height(6.dp))
        Text(message, style = AppType.Caption, color = AppColors.Faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier.focusRequester(focus),
            scale = ButtonDefaults.scale(focusedScale = FocusScale.Button),
            shape = ButtonDefaults.shape(RoundedCornerShape(AppDimens.RadiusButton)),
            colors = ButtonDefaults.colors(
                containerColor = AppColors.Brand,
                contentColor = AppColors.Text,
                focusedContainerColor = AppColors.Text,
                focusedContentColor = AppColors.Bg,
            ),
        ) {
            Icon(AppIcons.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Повторить", style = AppType.Label)
        }
    }
}

@Composable
private fun PosterRow(items: List<ReleaseShortDto>) {
    LazyRow(
        // запас сверху/снизу, чтобы увеличенная карточка и рамка не обрезались
        contentPadding = PaddingValues(horizontal = AppDimens.SafeH, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(AppDimens.CardGap),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(items, key = { it.id }) { PosterCard(it) }
    }
}

@Composable
fun PosterCard(release: ReleaseShortDto, onClick: () -> Unit = {}) {
    val shape = RoundedCornerShape(AppDimens.RadiusCard)
    Column(Modifier.width(AppDimens.PosterW)) {
        Card(
            onClick = onClick,
            modifier = Modifier.size(AppDimens.PosterW, AppDimens.PosterH),
            shape = CardDefaults.shape(shape),
            scale = CardDefaults.scale(focusedScale = FocusScale.Poster),
            border = CardDefaults.border(
                focusedBorder = androidx.tv.material3.Border(
                    androidx.compose.foundation.BorderStroke(AppDimens.FocusRing, AppColors.Text),
                    shape = shape,
                ),
            ),
            colors = CardDefaults.colors(containerColor = AppColors.Card),
        ) {
            AsyncImage(
                model = ImageUrlResolver.resolve(release.poster?.best()),
                contentDescription = release.name.main,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            release.name.main,
            // длинные слова переносятся по слогам с дефисом, а не рвутся посередине
            style = AppType.Caption.copy(
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                hyphens = androidx.compose.ui.text.style.Hyphens.Auto,
                lineBreak = androidx.compose.ui.text.style.LineBreak.Paragraph,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = listOfNotNull(release.year?.toString(), release.type?.description).joinToString(" · ")
        if (meta.isNotEmpty()) {
            Text(meta, style = AppType.Caption.copy(fontSize = AppType.Overline.fontSize), color = AppColors.Faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
