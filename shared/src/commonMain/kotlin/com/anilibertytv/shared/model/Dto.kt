package com.anilibertytv.shared.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Ответ `GET /app/status`. */
@Serializable
data class AppStatusDto(
    @SerialName("is_alive") val isAlive: Boolean = false,
    @SerialName("available_api_endpoints") val endpoints: List<String> = emptyList(),
    val request: RequestInfoDto? = null,
)

@Serializable
data class RequestInfoDto(
    val country: String? = null,
    @SerialName("iso_code") val isoCode: String? = null,
)

/** Значение-справочник API: `{ value, description }`. */
@Serializable
data class ValueDto(val value: String? = null, val description: String? = null)

@Serializable
data class NameDto(val main: String = "", val english: String? = null, val alternative: String? = null)

@Serializable
data class ImageSetDto(
    val src: String? = null,
    val preview: String? = null,
    val thumbnail: String? = null,
    val optimized: OptimizedImageDto? = null,
) {
    /** Лучший путь для постера: оптимизированный webp, если есть. */
    fun best(): String? = optimized?.src ?: optimized?.preview ?: src ?: preview
}

@Serializable
data class OptimizedImageDto(val src: String? = null, val preview: String? = null, val thumbnail: String? = null)

/** Краткий релиз (элемент списков: последние, каталог, поиск). */
@Serializable
data class ReleaseShortDto(
    val id: Int,
    val alias: String = "",
    val name: NameDto = NameDto(),
    val year: Int? = null,
    val type: ValueDto? = null,
    val poster: ImageSetDto? = null,
    @SerialName("episodes_total") val episodesTotal: Int? = null,
    @SerialName("is_ongoing") val isOngoing: Boolean = false,
)
