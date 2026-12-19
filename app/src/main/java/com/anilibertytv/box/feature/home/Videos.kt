package com.anilibertytv.box.feature.home

import androidx.core.net.toUri
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.anilibertytv.box.R
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import com.anilibertytv.box.core.qr.QrCode
import com.anilibertytv.box.feature.common.DialogPanel
import com.anilibertytv.shared.model.VideoDto

/** Адрес ролика: из ответа API, иначе собранный по `video_id`. */
fun VideoDto.watchUrl(): String? = url?.takeIf { it.isNotBlank() } ?: videoId?.let { "https://www.youtube.com/watch?v=$it" }

/**
 * Открыть ролик (§4.3). Сначала обычная ссылка `https://www.youtube.com/watch?v=…` прямо в
 * приложение YouTube для ТВ (потом — в обычное YouTube): на Google TV ссылку `vnd.youtube:<id>`
 * YouTube принимал, но открывал только свою главную, а не ролик (жалоба с приставки, 0.8.10).
 * Дальше — `vnd.youtube:<id>` и ссылка в любом приложении, которое её примет.
 * false — открыть нечем, тогда показываем QR.
 */
fun openVideo(context: Context, v: VideoDto): Boolean {
    val web = v.watchUrl()?.toUri()
    val intents = listOfNotNull(
        web?.let { Intent(Intent.ACTION_VIEW, it).setPackage(YOUTUBE_TV) },
        web?.let { Intent(Intent.ACTION_VIEW, it).setPackage(YOUTUBE) },
        v.videoId?.let { Intent(Intent.ACTION_VIEW, "vnd.youtube:$it".toUri()) },
        web?.let { Intent(Intent.ACTION_VIEW, it) },
    )
    for (i in intents) {
        try {
            context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    return false
}

private const val YOUTUBE_TV = "com.google.android.youtube.tv"
private const val YOUTUBE = "com.google.android.youtube"

/** Нет ни YouTube, ни браузера: QR со ссылкой на ролик, чтобы открыть на телефоне. */
@Composable
fun VideoQrDialog(v: VideoDto, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val url = v.watchUrl() ?: return
    AppDialog(onDismissRequest = onClose) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
            DialogPanel(Modifier.widthIn(max = 640.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QrCode(url, 160.dp)
                    Spacer(Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.video_qr_title), style = AppType.H2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        Text(v.title, style = AppType.BodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.video_qr_text), style = AppType.Body, color = AppColors.Muted)
                        Spacer(Modifier.height(16.dp))
                        AppButton(stringResource(R.string.action_close), onClick = onClose, modifier = Modifier.focusRequester(focus))
                    }
                }
            }
        }
        LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
    }
}
