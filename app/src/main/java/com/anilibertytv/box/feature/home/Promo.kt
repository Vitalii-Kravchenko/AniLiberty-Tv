package com.anilibertytv.box.feature.home

import com.anilibertytv.box.feature.update.notesKeys
import com.anilibertytv.box.feature.update.bottomFade
import com.anilibertytv.box.feature.update.CloseRow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.anilibertytv.box.core.designsystem.rememberImageRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.qr.QrCode
import com.anilibertytv.box.feature.common.DialogPanel
import com.anilibertytv.shared.image.ImageUrlResolver
import com.anilibertytv.shared.model.PromotionDto
import java.net.URI

/** Пропорции баннеров промо сайта (2496×700). */
private const val BannerRatio = 2496f / 700f

/** Слайд hero из промо без релиза: баннер вместо текста, фон — тот же баннер. */
fun promoInfo(s: HeroSlide): HeroInfo? {
    val p = s.promo ?: return null
    return HeroInfo(
        overline = "",
        title = p.title.orEmpty(),
        meta = AnnotatedString(""),
        genres = "",
        description = p.description,
        backdrop = s.backdrop,
        promo = p,
    )
}

/** Пометка рекламы, как на сайте: рамка «Реклама» и рядом erid и источник. */
@Composable
private fun AdMark(p: PromotionDto) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .border(1.dp, AppColors.Text.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(stringResource(R.string.ad_title), style = AppType.Caption, maxLines = 1)
        }
        val facts = listOfNotNull(p.adErid?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.ad_erid, it) }, p.adOrigin?.takeIf { it.isNotBlank() })
        if (facts.isNotEmpty()) {
            Spacer(Modifier.width(10.dp))
            Text(facts.joinToString(" · "), style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Верх главной для промо без релиза: надзаголовок (или пометка «Реклама»), баннер целиком —
 * в нём свой текст, обрезать нельзя — и строка заголовка или описания.
 */
@Composable
fun PromoBlock(p: PromotionDto, modifier: Modifier = Modifier) {
    Column(modifier) {
        if (p.isAd) {
            AdMark(p)
        } else {
            Text(stringResource(R.string.home_over_project), style = AppType.Overline, color = AppColors.BrandSoft, maxLines = 1)
        }
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val w = minOf(maxWidth, maxHeight * BannerRatio)
            AsyncImage(
                model = rememberImageRequest(ImageUrlResolver.resolve(p.image?.best())),
                contentDescription = p.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(w).height(w / BannerRatio).clip(RoundedCornerShape(10.dp)).background(AppColors.Card),
            )
        }
        val line = p.title?.takeIf { it.isNotBlank() } ?: p.description?.replace(Regex("\\s+"), " ")?.trim()
        if (!line.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(line, style = AppType.BodyL, color = AppColors.Text.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Окно промо: текст объявления и QR со ссылкой — браузера на ТВ нет. */
@Composable
fun PromoDialog(p: PromotionDto, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val scroll = rememberScrollState()
    AppDialog(onDismissRequest = onClose) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            DialogPanel(Modifier.heightIn(max = 480.dp).notesKeys(scroll), maxWidth = 720.dp) {
                Column {
                    if (p.isAd) {
                        AdMark(p)
                        Spacer(Modifier.height(10.dp))
                    }
                    p.title?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = AppType.H2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(1f, fill = false).bottomFade(scroll).verticalScroll(scroll)) {
                            Text(p.description.orEmpty().trim(), style = AppType.BodyL, color = AppColors.Muted)
                        }
                        p.url?.let { url ->
                            Column(Modifier.width(180.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                QrCode(url, 160.dp)
                                Spacer(Modifier.height(8.dp))
                                Text(stringResource(R.string.promo_qr_hint), style = AppType.Caption, color = AppColors.Faint, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                                runCatching { URI(url).host }.getOrNull()?.removePrefix("www.")?.let {
                                    Text(it, style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    CloseRow(scroll, focus, onClose)
                }
            }
        }
        // фокус — изнутри окна диалога, после его первого кадра
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}
