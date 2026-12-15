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
