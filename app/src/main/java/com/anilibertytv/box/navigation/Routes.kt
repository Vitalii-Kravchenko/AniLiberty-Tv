package com.anilibertytv.box.navigation

import kotlinx.serialization.Serializable

/** Типизированные маршруты (PLAN §6.5). Остальные появятся на своих этапах. */
@Serializable data object HomeRoute
@Serializable data object SearchRoute
@Serializable data object CatalogRoute
@Serializable data object ScheduleRoute
@Serializable data object MyRoute
@Serializable data object GenresRoute
@Serializable data object SettingsRoute
@Serializable data object LoginRoute
@Serializable data object ProfileRoute

/** Страница релиза: id или alias из ссылки сайта. */
@Serializable data class ReleaseRoute(val idOrAlias: String)

/** Все эпизоды релиза (§4.5). */
@Serializable data class EpisodesRoute(val idOrAlias: String)

/** Команда AniLiberty (§4.14). */
@Serializable data object TeamRoute

/** Релизы жанра. */
@Serializable data class GenreRoute(val id: Int, val name: String)

/** Скачанные серии (§5.6) — отдельным экраном: из окон о месте, «Памяти и кэша» и с главной без интернета. */
@Serializable data object DownloadsRoute

/** Настройки, открытые сразу на «Памяти и кэше». */
@Serializable data object StorageSettingsRoute

/** Франшиза: все части по порядку. */
@Serializable data class FranchiseRoute(val id: String)

/**
 * Плеер. Без [episodeId] — «Смотреть»: продолжить с места на устройстве или с первого эпизода.
 * [startSec] ≥ 0 — начать с этой секунды без вопроса (Watch Next, «Продолжить» на релизе);
 * [fromBeginning] — «Смотреть с начала».
 */
@Serializable
data class PlayerRoute(
    val release: String,
    val episodeId: String? = null,
    val startSec: Int = -1,
    val fromBeginning: Boolean = false,
    /** Открыт с карточки Google TV: место на ней могло устареть, а под плеером — страница этого аниме. */
    val fromTvHome: Boolean = false,
)
