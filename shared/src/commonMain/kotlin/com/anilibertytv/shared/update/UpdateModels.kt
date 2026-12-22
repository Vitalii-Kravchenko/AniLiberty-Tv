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
    @SerialName("tag_name") val tag: String = "",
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
    private const val STABLE = 99
    private val format = Regex("""v?(\d+)\.(\d{1,2})\.(\d{1,2})(?:-beta(\d{0,2}))?""")

    /**
     * «v0.8.15» → 81599: мажор·1 000 000 + минор·10 000 + патч·100 + этап. Этап: «-beta» — 1,
     * «-beta2» — 2 … 98, стабильная — 99: каждая следующая сборка одной версии новее предыдущей,
     * а стабильная новее всех своих тестовых. До 0.8.14 было мажор·10000 + минор·100 + патч (814).
     */
    fun codeOf(name: String): Int = codeOrNull(name)
        ?: throw IllegalArgumentException("Версия должна быть вида X.Y.Z, X.Y.Z-beta или X.Y.Z-betaN: $name")

    fun codeOrNull(name: String): Int? {
        val m = format.matchEntire(name.trim()) ?: return null
        val (a, b, c, n) = m.destructured
        val stage = when {
            m.groups[4] == null -> STABLE
            n.isEmpty() -> 1
            else -> n.toInt().takeIf { it in 1 until STABLE } ?: return null
        }
        return a.toInt() * 1_000_000 + b.toInt() * 10_000 + c.toInt() * 100 + stage
    }
}
