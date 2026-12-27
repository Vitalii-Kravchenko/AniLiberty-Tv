package com.anilibertytv.box.feature.common

import com.anilibertytv.box.core.util.UiState
import com.anilibertytv.box.core.designsystem.followFocus
import com.anilibertytv.box.core.designsystem.AppDialog
import com.anilibertytv.box.core.designsystem.requestFocusAfterFrame
import androidx.compose.ui.text.style.TextAlign
import com.anilibertytv.box.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import com.anilibertytv.box.core.designsystem.edgeKeys
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.anilibertytv.box.core.util.hasInternet
import com.anilibertytv.box.core.util.isOnline
import com.anilibertytv.shared.mirror.AllMirrorsFailedException
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.anilibertytv.box.core.util.networkBack
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppType

/**
 * «Повторить» после ошибки: пока идёт новая попытка, на экране остаётся ошибка с фокусом на
 * кнопке. Раньше на её месте на мгновение появлялся скелет без фокусируемых элементов — фокус
 * уходил в боковое меню, оно мигало, а потом ошибка возвращалась (жалоба с приставки без сети).
 */
@Composable
fun <T> UiState<T>.keepErrorWhileLoading(): UiState<T> {
    val last = remember { arrayOfNulls<UiState.Error>(1) }
    if (this is UiState.Error) last[0] = this else if (this !is UiState.Loading) last[0] = null
    return if (this is UiState.Loading) last[0] ?: this else this
}

/** То же для списков со страницами: ошибка [error] держится, пока идёт повтор ([loading]). */
@Composable
fun keepErrorWhileLoading(error: String?, loading: Boolean): String? {
    val last = remember { arrayOfNulls<String>(1) }
    if (error != null) last[0] = error else if (!loading) last[0] = null
    return error ?: if (loading) last[0] else null
}

/**
 * Пока на экране ошибка или плашка «Нет соединения»: сеть вернулась — [action], без «Повторить».
 * Слушаем, только пока экран виден; ушли из приложения и вернулись уже с сетью (Wi-Fi включили в
 * настройках телевизора) — тоже считается. [again] — не отвечает сам сайт: сеть никуда не пропадала
 * и вернуться не может, поэтому пробуем ещё через 30 с, минуту, две… до пяти. [onLook] — перед каждой
 * такой паузой в 30 с: можно заново посмотреть, есть ли интернет.
 */
@Composable
fun OnNetworkBack(again: Boolean = false, onLook: () -> Unit = {}, action: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(action)
    val look by rememberUpdatedState(onLook)
    LaunchedEffect(context, owner, again) {
        var returned = false
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (returned && isOnline(context)) latest()
            returned = true
            if (again) launch {
                var pause = 1
                while (true) {
                    repeat(pause) { delay(SITE_RETRY_MS); look() }
                    if (isOnline(context)) latest()
                    pause = (pause * 2).coerceAtMost(SITE_RETRY_MAX)
                }
            }
            networkBack(context).collect { latest() }
        }
    }
}

/**
 * Экран ошибки с причиной [details] открыт: вернулась сеть или ожил сайт — [onRetry]. true — интернет есть,
 * а молчат все зеркала: «Проверьте интернет» отправляло искать поломку не там.
 */
@Composable
fun retryAndTellSiteDown(details: String?, onRetry: () -> Unit): Boolean {
    val context = LocalContext.current
    val allSilent = details?.startsWith(AllMirrorsFailedException.MESSAGE) == true
    var internet by remember { mutableStateOf(hasInternet(context)) }
    OnNetworkBack(again = allSilent, onLook = { internet = hasInternet(context) }, action = onRetry)
    return allSilent && internet
}

private const val SITE_RETRY_MS = 30_000L

/** Самая длинная пауза между попытками — столько раз по [SITE_RETRY_MS]. */
private const val SITE_RETRY_MAX = 10

/** Экран ошибки (§4.15): иконка, заголовок, пояснение и «Повторить» с фокусом; вернулась сеть или ожил сайт — повторит сам. */
@Composable
fun ErrorState(title: String, text: String, onRetry: () -> Unit, details: String? = null, extra: (@Composable () -> Unit)? = null) {
    val siteDown = retryAndTellSiteDown(details, onRetry)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.padding(start = AppDimens.SafeH, top = AppDimens.SafeV + 48.dp).widthIn(max = 560.dp)) {
        Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.Brand, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, style = AppType.H2)
        Spacer(Modifier.height(8.dp))
        Text(if (siteDown) stringResource(R.string.site_down_text) else text, style = AppType.Body, color = AppColors.Muted)
        if (details != null) {
            Spacer(Modifier.height(6.dp))
            Text(details, style = AppType.Caption, color = AppColors.Faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(24.dp))
        // «Сообщить о проблеме» (§6.8) — если экран внутри приложения, где есть окно отчёта
        val report = com.anilibertytv.box.feature.report.LocalReportProblem.current
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
            AppButton(stringResource(R.string.action_retry), onClick = onRetry, icon = AppIcons.Refresh, primary = true, modifier = Modifier.focusRequester(focus))
            extra?.invoke()
            if (report != null) AppButton(stringResource(R.string.report_title), onClick = report, icon = AppIcons.Alert)
        }
    }
}

/**
 * «Нет соединения · сохранённая версия»: экран показан из кеша (§6.4). Плашка в правом верхнем
 * углу безопасной зоны ([edge]) или строкой в шапке, где угол занят; фокус не берёт. Сеть
 * вернулась — [onOnline]: данные обновляются сами, и плашка исчезает. Интернет есть, а сайт молчит —
 * плашка так и говорит, а данные пробуем обновить сами.
 */
@Composable
fun OfflineBadge(onOnline: () -> Unit, modifier: Modifier = Modifier, edge: Boolean = true) {
    val context = LocalContext.current
    var internet by remember { mutableStateOf(hasInternet(context)) }
    OnNetworkBack(again = true, onLook = { internet = hasInternet(context) }, action = onOnline)
    androidx.compose.foundation.layout.Row(
        modifier
            .then(if (edge) Modifier.padding(top = AppDimens.SafeV, end = AppDimens.SafeH) else Modifier)
            .clip(RoundedCornerShape(50))
            .background(AppColors.Surface.copy(alpha = 0.92f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Alert, contentDescription = null, tint = AppColors.Warning, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (internet) R.string.site_down_badge else R.string.offline_badge), style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Панель диалога по центру: растёт по содержимому, не шире 560 dp (§3.7 п.8). */
@Composable
fun DialogPanel(modifier: Modifier = Modifier, maxWidth: androidx.compose.ui.unit.Dp = 560.dp, content: @Composable () -> Unit) {
    Box(
        modifier
            .widthIn(max = maxWidth)
            .clip(RoundedCornerShape(AppDimens.RadiusPanel))
            .background(AppColors.Surface)
            .border(1.dp, AppColors.Border, RoundedCornerShape(AppDimens.RadiusPanel))
            .padding(28.dp),
    ) { content() }
}

/**
 * Диалог «Выйти?» и подобные: компактный, всё по центру — заголовок, необязательный текст и две
 * кнопки. Фокус на безопасной («Остаться»). Действие [confirm] красное, как главная кнопка
 * на сайте; в фокусе любая кнопка белая — так фокус виден одинаково во всём приложении.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConfirmDialog(
    title: String,
    confirm: String,
    dismiss: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
) {
    val focus = remember { FocusRequester() }
    AppDialog(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            DialogPanel {
                // минимальная ширина — у колонки, а не у панели: иначе узкое содержимое прижималось
                // к левому краю и справа оставалось больше места, чем слева
                Column(Modifier.widthIn(min = 324.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, style = AppType.H2, textAlign = TextAlign.Center)
                    if (text != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(text, style = AppType.Body, color = AppColors.Muted, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(24.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AppButton(dismiss, onClick = onDismiss, modifier = Modifier.focusRequester(focus))
                        AppButton(confirm, onClick = onConfirm, primary = true)
                    }
                }
            }
        }
    }
    // до первого кадра запрос фокуса молча не срабатывает — ставим после него
    LaunchedEffect(Unit) { focus.requestFocusAfterFrame() }
}

/**
 * Боковая панель справа поверх затемнённого экрана (фильтры каталога, карточка участника):
 * заголовок, прокручиваемое содержимое и [footer] внизу. Back закрывает. Фокус внутрь ставит
 * сам вызывающий — LaunchedEffect внутри [content], иначе запрос уйдёт до появления окна.
 */
@Composable
fun SideSheet(
    title: String?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = 520.dp,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    // под последней строкой бывает пояснение: с крупным текстом оно за краем, а встать на него нельзя
    val scroll = androidx.compose.foundation.rememberScrollState()
    AppDialog(onDismissRequest = onClose) {
        Box(Modifier.fillMaxSize().background(AppColors.Bg.copy(alpha = 0.6f)), contentAlignment = Alignment.CenterEnd) {
            Column(
                modifier
                    .fillMaxHeight()
                    // сначала доля экрана, потом предел: иначе 60% брались от предела, а не от экрана
                    .fillMaxWidth(0.6f)
                    .widthIn(max = width)
                    .background(AppColors.Surface)
                    .padding(start = 36.dp, end = AppDimens.SafeH, top = AppDimens.SafeV + 8.dp, bottom = AppDimens.SafeV),
            ) {
                if (title != null) {
                    Text(title, style = AppType.H2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(16.dp))
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .edgeKeys(scroll)
                        .verticalScroll(scroll)
                        .followFocus()
                        // запас для увеличения элемента в фокусе
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    content = content,
                )
                if (footer != null) {
                    Spacer(Modifier.height(16.dp))
                    footer()
                }
            }
        }
    }
}
