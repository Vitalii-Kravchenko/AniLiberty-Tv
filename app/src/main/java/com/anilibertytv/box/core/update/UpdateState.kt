package com.anilibertytv.box.core.update

import com.anilibertytv.shared.update.VersionInfo
import java.io.File

/** Состояние обновления для экранов (PLAN §6.9, макеты 38–41). */
sealed interface UpdateState {
    /** Ещё не проверяли в этом запуске. */
    data object Idle : UpdateState

    data object Checking : UpdateState

    /** Новее нет. [checkedAt] — время последней удачной проверки (мс). */
    data class UpToDate(val checkedAt: Long) : UpdateState

    /** Есть новая версия, файл ещё не загружен. */
    data class Available(val info: VersionInfo, val mandatory: Boolean) : UpdateState

    data class Downloading(val info: VersionInfo, val mandatory: Boolean, val bytes: Long, val total: Long) : UpdateState

    /** Файл загружен и проверен: можно ставить. */
    data class Ready(val info: VersionInfo, val mandatory: Boolean, val apk: File) : UpdateState

    /** Система ставит обновление. */
    data class Installing(val info: VersionInfo) : UpdateState

    data class Failed(val reason: Reason, val info: VersionInfo? = null) : UpdateState

    enum class Reason {
        /** Нет связи с GitHub или сервер ответил ошибкой. */
        Network,

        /** Не совпали размер, SHA-256 или подпись — файл удалён. */
        BadFile,

        /** Мало места для загрузки. */
        NoSpace,

        /** Система отказалась ставить (или пользователь отменил). */
        InstallFailed,
    }
}

/** Есть что предложить пользователю — для красной точки в меню. */
val UpdateState.hasNewVersion: Boolean
    get() = this is UpdateState.Available || this is UpdateState.Downloading || this is UpdateState.Ready

/** Новая версия для окна «Доступно обновление». */
data class UpdateOffer(val info: VersionInfo, val mandatory: Boolean)

/**
 * Что предложить в окне — новую версию, как только она найдена: файл готов, ещё загружается в
 * фоне, загрузка не удалась или выключена. Решает зритель: «Установить» докачает файл (если нужно)
 * и поставит, «Позже» — спросим завтра. Раньше окно ждало, пока файл загрузится и пройдёт проверку,
 * и если загрузка не успевала или срывалась — окна не было вовсе.
 */
val UpdateState.offer: UpdateOffer?
    get() = when (this) {
        is UpdateState.Ready -> UpdateOffer(info, mandatory)
        is UpdateState.Available -> UpdateOffer(info, mandatory)
        is UpdateState.Downloading -> UpdateOffer(info, mandatory)
        is UpdateState.Failed -> info?.takeIf { reason != UpdateState.Reason.InstallFailed }?.let { UpdateOffer(it, false) }
        else -> null
    }
