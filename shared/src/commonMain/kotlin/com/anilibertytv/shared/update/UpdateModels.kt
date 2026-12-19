package com.anilibertytv.shared.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Описание версии из version.json, который CI кладёт в каждый релиз (PLAN §6.9). */
@Serializable
data class VersionInfo(
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int = 26,
    val apkUrl: String,
    val size: Long,
    val sha256: String,
    val publishedAt: String? = null,
    val notes: List<String> = emptyList(),
    /** Версии ниже этой уже не работают с API: обновление обязательно. */
    val minSupportedVersionCode: Int = 0,
    /** Профиль для установки (.dm, Android 12+): система компилирует приложение сразу при установке. */
    val dmUrl: String? = null,
    val dmSize: Long = 0,
    val dmSha256: String? = null,
)

/** Канал обновлений. */
enum class UpdateChannel { Stable, Beta }

/** Результат проверки. */
sealed interface CheckResult {
    /** Новее нет (или релизов ещё не было). */
    data object UpToDate : CheckResult

    /** Есть новая версия, подходящая этому устройству. */
    data class Available(val info: VersionInfo, val mandatory: Boolean) : CheckResult
}

/** Релиз из GitHub API (только нужные поля). */
@Serializable
internal data class GhRelease(
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GhAsset> = emptyList(),
)

@Serializable
internal data class GhAsset(
    val name: String,
    @SerialName("browser_download_url") val url: String,
)

object VersionMath {
    /** «v0.4.0» / «0.4.0» → 400: мажор·10000 + минор·100 + патч. */
    fun codeOf(name: String): Int {
        val parts = name.trim().removePrefix("v").substringBefore('-').split('.')
        require(parts.size == 3) { "Версия должна быть вида X.Y.Z: $name" }
        val (a, b, c) = parts.map { it.toInt() }
        require(b in 0..99 && c in 0..99) { "Минор и патч — до 99: $name" }
        return a * 10000 + b * 100 + c
    }
}
