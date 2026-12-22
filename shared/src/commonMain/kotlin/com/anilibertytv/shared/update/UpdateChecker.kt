package com.anilibertytv.shared.update

import com.anilibertytv.shared.api.ApiJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode

/**
 * Поиск новой версии в GitHub Releases (PLAN §6.9).
 * Стабильный канал — version.json последнего обычного релиза (без лимитов API),
 * тестовый — релиз с самым большим номером версии, включая pre-release.
 */
class UpdateChecker(
    private val client: HttpClient,
    private val repo: String = DEFAULT_REPO,
) {
    suspend fun check(
        channel: UpdateChannel,
        currentVersionCode: Int,
        sdkInt: Int,
        skippedVersionCode: Int = 0,
    ): CheckResult {
        val info = when (channel) {
            UpdateChannel.Stable -> latestStable()
            UpdateChannel.Beta -> newestIncludingBeta()
        } ?: return CheckResult.UpToDate
        return decide(info, currentVersionCode, sdkInt, skippedVersionCode)
    }

    private suspend fun latestStable(): VersionInfo? =
        fetchVersionJson("https://github.com/$repo/releases/latest/download/$ASSET")

    private suspend fun newestIncludingBeta(): VersionInfo? {
        val text = try {
            client.get("https://api.github.com/repos/$repo/releases?per_page=10") {
                header("Accept", "application/vnd.github+json")
            }.bodyAsText()
        } catch (e: ClientRequestException) {
            if (e.response.status == HttpStatusCode.NotFound) return null else throw e
        }
        val releases = ApiJson.decodeFromString<List<GhRelease>>(text)
        // самый большой номер версии, а не первый в списке: порядок у GitHub — по дате, и исправление
        // стабильной 1.0.1, вышедшее после 1.1.0-beta, закрыло бы от тестового канала бету. Черновики пропускаем
        val url = releases.asSequence().filterNot { it.draft }
            .mapNotNull { r -> r.assets.firstOrNull { it.name == ASSET }?.let { (VersionMath.codeOrNull(r.tag) ?: 0) to it.url } }
            .maxByOrNull { it.first }?.second ?: return null
        return fetchVersionJson(url)
    }

    private suspend fun fetchVersionJson(url: String): VersionInfo? = try {
        ApiJson.decodeFromString<VersionInfo>(client.get(url).bodyAsText())
    } catch (e: ClientRequestException) {
        // 404 — релизов ещё нет: это не ошибка
        if (e.response.status == HttpStatusCode.NotFound) null else throw e
    }

    companion object {
        const val DEFAULT_REPO = "Vitalii-Kravchenko/AniLiberty-Tv"
        const val ASSET = "version.json"

        /** Чистая логика выбора: новее ли версия, подходит ли устройству, не пропущена ли. */
        fun decide(info: VersionInfo, current: Int, sdkInt: Int, skipped: Int): CheckResult {
            val mandatory = info.minSupportedVersionCode > current
            return when {
                info.versionCode <= current -> CheckResult.UpToDate
                sdkInt < info.minSdk -> CheckResult.UpToDate
                info.versionCode == skipped && !mandatory -> CheckResult.UpToDate
                else -> CheckResult.Available(info, mandatory)
            }
        }
    }
}
