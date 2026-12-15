package com.anilibertytv.box.feature.update

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.anilibertytv.box.core.designsystem.AppButton
import com.anilibertytv.box.core.designsystem.AppColors
import com.anilibertytv.box.core.designsystem.AppDimens
import com.anilibertytv.box.core.designsystem.AppIcons
import com.anilibertytv.box.core.designsystem.AppLogoBadge
import com.anilibertytv.box.core.designsystem.AppType
import com.anilibertytv.box.core.update.UpdateState
import com.anilibertytv.box.core.util.Format
import com.anilibertytv.shared.update.UpdateChannel
import com.anilibertytv.shared.update.VersionInfo

private val Warn = Color(0xFFFFB74D)

/** Действия карточки обновления — их вызывает UpdateManager. */
class UpdateActions(
    val check: () -> Unit = {},
    val download: () -> Unit = {},
    val cancel: () -> Unit = {},
    val install: () -> Unit = {},
    val showNotes: () -> Unit = {},
    val skip: () -> Unit = {},
)

/**
 * Карточка обновления в «О приложении» (макеты 38 и 40): одно состояние — одна карточка.
 * [installable] = false в отладочной сборке: её нельзя обновить релизом.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateCard(state: UpdateState, channel: UpdateChannel, installable: Boolean, actions: UpdateActions, modifier: Modifier = Modifier) {
    val channelName = if (channel == UpdateChannel.Stable) "«Стабильные»" else "«Тестовые»"
    when (state) {
        UpdateState.Idle -> Card(modifier, null) {
            Title(AppIcons.Refresh, AppColors.Muted, "Обновления", "Ещё не проверяли · канал $channelName")
            Buttons { AppButton("Проверить сейчас", actions.check, icon = AppIcons.Refresh) }
        }
        UpdateState.Checking -> Card(modifier, null) {
            Title(AppIcons.Refresh, AppColors.Muted, "Проверяем обновления…", "Ищем новую версию в релизах GitHub")
            Spacer(Modifier.height(12.dp))
            Bar(null)
        }
        is UpdateState.UpToDate -> Card(modifier, null) {
            Title(AppIcons.Check, AppColors.Success, "Установлена последняя версия", "Проверено ${Format.ago(state.checkedAt)} · канал $channelName")
            Buttons { AppButton("Проверить сейчас", actions.check, icon = AppIcons.Refresh) }
        }
        is UpdateState.Available -> Card(modifier, AppColors.Brand) {
            Title(AppIcons.Download, AppColors.Brand, "Доступна версия ${state.info.versionName}", "${Format.megabytes(state.info.size)} · ещё не загружено")
            if (installable) Buttons {
                AppButton("Скачать и установить", actions.download, icon = AppIcons.Download)
                AppButton("Что нового", actions.showNotes)
                if (!state.mandatory) AppButton("Пропустить", actions.skip)
            } else DebugNote()
        }
        is UpdateState.Downloading -> Card(modifier, null) {
            Title(AppIcons.Download, AppColors.Muted, "Загружаем версию ${state.info.versionName}", "Можно продолжать смотреть — установка начнётся только после вашего подтверждения")
            Spacer(Modifier.height(12.dp))
            val p = if (state.total > 0) state.bytes.toFloat() / state.total else 0f
            Bar(p)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("${Format.megabytes(state.bytes).removeSuffix(" МБ")} из ${Format.megabytes(state.total)}", style = AppType.Caption, color = AppColors.Muted, modifier = Modifier.weight(1f))
                Text("${(p * 100).toInt()}%", style = AppType.Caption, color = AppColors.Muted)
            }
            Buttons { AppButton("Отменить", actions.cancel, icon = AppIcons.Close) }
        }
        is UpdateState.Ready -> Card(modifier, AppColors.Brand) {
            Title(AppIcons.Download, AppColors.Brand, "Доступна версия ${state.info.versionName}", "${Format.megabytes(state.info.size)} · загружено, готово к установке")
            Buttons {
                AppButton("Установить", actions.install, icon = AppIcons.Download)
                AppButton("Что нового", actions.showNotes)
                if (!state.mandatory) AppButton("Пропустить", actions.skip)
            }
        }
        is UpdateState.Installing -> Card(modifier, null) {
            Title(AppIcons.Download, AppColors.Muted, "Устанавливаем ${state.info.versionName}…", "Подтвердите установку в окне системы")
        }
        is UpdateState.Failed -> Card(modifier, Warn) {
            val (t, d, b) = when (state.reason) {
                UpdateState.Reason.Network -> Triple("Не удалось проверить обновления", "Нет связи с GitHub. Приложение работает как обычно, проверим ещё раз позже.", "Повторить")
                UpdateState.Reason.BadFile -> Triple("Файл обновления повреждён", "Контрольная сумма или подпись не совпали — файл удалён, ничего не установлено.", "Загрузить заново")
                UpdateState.Reason.NoSpace -> Triple("Мало места для обновления", "Освободите место: нужно примерно ${Format.megabytes((state.info?.size ?: 0) * 2)} сверх запаса системы.", "Повторить")
                UpdateState.Reason.InstallFailed -> Triple("Обновление не установлено", "Система отменила установку. Попробуйте ещё раз.", "Повторить")
            }
            Title(AppIcons.Alert, Warn, t, d)
            Buttons {
                AppButton(b, if (state.info != null && state.reason != UpdateState.Reason.Network) actions.download else actions.check, icon = AppIcons.Refresh)
            }
        }
    }
}

@Composable
private fun DebugNote() {
    Text(
        "Это отладочная сборка: её нельзя обновить релизом. Установите релизную версию со страницы GitHub.",
        style = AppType.Caption,
        color = AppColors.Muted,
        modifier = Modifier.padding(top = 10.dp),
    )
}

@Composable
private fun Card(modifier: Modifier, accent: Color?, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accent?.copy(alpha = 0.08f) ?: Color(0xFF161616))
            .border(1.dp, accent?.copy(alpha = 0.45f) ?: Color.White.copy(alpha = 0.06f), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) { content() }
}

@Composable
private fun Title(icon: ImageVector, tint: Color, title: String, subtitle: String) {
    Row {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = AppType.BodyStrong.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = AppType.Caption, color = AppColors.Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Buttons(content: @Composable () -> Unit) {
    // кнопки переносятся на вторую строку при крупном тексте, а не обрезаются
    FlowRow(
        Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

/** Полоса прогресса; null — неопределённая (проверка). */
@Composable
private fun Bar(progress: Float?) {
    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color(0xFF333333))) {
        if (progress != null) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(6.dp).background(AppColors.Brand))
        } else {
            Box(Modifier.fillMaxWidth(0.4f).height(6.dp).background(Color(0xFF666666)))
        }
    }
}

/**
 * Окно «Доступно обновление» поверх главной (макет 39). Фокус сразу на «Установить».
 * Назад = «Позже». Для обязательной версии — только «Установить» и «Выйти».
 */
@Composable
fun UpdateDialog(
    info: VersionInfo,
    currentVersion: String,
    mandatory: Boolean,
    onInstall: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onExit: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // окно не выходит за безопасную зону; при крупном тексте прокручивается только список изменений
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = AppDimens.SafeH, vertical = AppDimens.SafeV),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 540.dp)
                .clip(RoundedCornerShape(AppDimens.RadiusPanel))
                .background(AppColors.Surface)
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(AppDimens.RadiusPanel))
                .padding(horizontal = 26.dp, vertical = 22.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppLogoBadge(size = 42.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(if (mandatory) "Нужно обновление" else "Доступно обновление", style = AppType.H2, maxLines = 1)
                    Text("$currentVersion → ${info.versionName} · ${Format.megabytes(info.size)} · уже загружено", style = AppType.Caption, color = AppColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (mandatory) {
                Text("Эта версия больше не работает с сайтом. Установите новую, чтобы продолжить.", style = AppType.Body, modifier = Modifier.padding(top = 14.dp))
            }
            NotesList(info.notes, Modifier.padding(top = 14.dp).weight(1f, fill = false))
            Buttons {
                AppButton("Установить", onInstall, Modifier.focusRequester(focus), icon = AppIcons.Download)
                if (mandatory) {
                    AppButton("Выйти", onExit)
                } else {
                    AppButton("Позже", onLater)
                    AppButton("Пропустить версию", onSkip)
                }
            }
            Text("Просмотр и прогресс сохранятся.", style = AppType.Overline.copy(fontWeight = FontWeight.Normal, letterSpacing = AppType.Caption.letterSpacing), color = AppColors.Faint, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/** Список изменений («Что нового»), прокручивается, если длинный. */
@Composable
fun NotesList(notes: List<String>, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text("ЧТО НОВОГО", style = AppType.Overline, color = AppColors.Faint)
        Spacer(Modifier.height(6.dp))
        val scroll = rememberScrollState()
        Column(
            Modifier
                .weight(1f, fill = false)
                // если список не влез, низ плавно гаснет, а не обрывается на полстроки
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    if (scroll.canScrollForward) {
                        val h = 28.dp.toPx()
                        drawRect(
                            Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - h, endY = size.height),
                            topLeft = Offset(0f, size.height - h),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                }
                .verticalScroll(scroll),
        ) {
            (notes.ifEmpty { listOf("Исправления и улучшения") }).forEach {
                Row(Modifier.padding(vertical = 2.dp)) {
                    Text("•", style = AppType.Body, modifier = Modifier.width(16.dp))
                    Text(it, style = AppType.Body, color = Color(0xFFE0E0E0))
                }
            }
        }
    }
}

/** Экран «Разрешите установку обновлений» (макет 41). */
@Composable
fun UpdatePermissionScreen(versionName: String?, onOpenSettings: () -> Unit, onNotNow: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.Bg)
            .padding(start = AppDimens.SafeH, end = AppDimens.SafeH, top = 50.dp)
            .widthIn(max = 600.dp),
    ) {
        Icon(AppIcons.Key, contentDescription = null, tint = AppColors.Brand, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(12.dp))
        Text("Разрешите установку обновлений", style = AppType.H1)
        Spacer(Modifier.height(8.dp))
        Text(
            "Версия ${versionName ?: ""} уже загружена. Чтобы AniLiberty мог её установить, Android просит один раз разрешить ему установку приложений.",
            style = AppType.BodyL,
            color = AppColors.Muted,
            modifier = Modifier.widthIn(max = 560.dp),
        )
        Spacer(Modifier.height(16.dp))
        listOf("Нажмите «Открыть настройки»", "Включите переключатель у AniLiberty", "Нажмите «Назад» — установка продолжится сама")
            .forEachIndexed { i, t ->
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(26.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", style = AppType.Label)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(t, style = AppType.Body)
                }
            }
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Открыть настройки", onOpenSettings, Modifier.focusRequester(focus), icon = AppIcons.Settings)
            AppButton("Не сейчас", onNotNow)
        }
        Text(
            "Если кнопка не сработала: Настройки → Приложения → Специальный доступ → Установка неизвестных приложений → AniLiberty.",
            style = AppType.Caption,
            color = AppColors.Faint,
            modifier = Modifier.padding(top = 14.dp).widthIn(max = 560.dp),
        )
    }
}

/** Подсказка «Обновлено до X» внизу справа на 6 с, фокус не забирает (макет 40). */
@Composable
fun UpdatedToast(version: String?, onDone: () -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(version) {
        if (version != null) {
            kotlinx.coroutines.delay(6000)
            onDone()
        }
    }
    AnimatedVisibility(version != null, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Row(
            Modifier
                .padding(end = AppDimens.SafeH, bottom = AppDimens.SafeV)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1E1E1E))
                .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.Check, contentDescription = null, tint = AppColors.Success, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Обновлено до ${version ?: ""}", style = AppType.BodyStrong)
                Text("Что нового — в «Настройки → О приложении»", style = AppType.Caption, color = AppColors.Muted)
            }
        }
    }
}
