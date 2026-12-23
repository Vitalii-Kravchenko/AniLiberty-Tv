package com.anilibertytv.box.core.diag

import android.content.Context
import androidx.annotation.VisibleForTesting
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.datastore.appPrefs
import com.anilibertytv.box.core.datastore.save
import com.anilibertytv.shared.diag.DescribeResult
import com.anilibertytv.shared.diag.DeviceInfo
import com.anilibertytv.shared.diag.ReportApi
import com.anilibertytv.shared.diag.ReportPayload
import com.anilibertytv.shared.diag.Reports
import com.anilibertytv.shared.mirror.MirrorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Что увидит пользователь перед отправкой («Что входит в отчёт», §6.8). */
data class ReportDraft(val id: String, val device: DeviceInfo, val log: List<String>, val crash: String?) {
    val kind get() = if (crash != null) Reports.KIND_CRASH else Reports.KIND_MANUAL
}

sealed interface ReportResult {
    /** Ушёл на сервер; [url] — страница «Опишите, что случилось» для телефона. */
    data class Sent(val id: String, val url: String?) : ReportResult
    /** Сервера отчётов нет или он недоступен: QR на готовую задачу GitHub. */
    data class Fallback(val id: String, val url: String) : ReportResult
    /** Уже 5 отчётов за сутки. */
    data object Limit : ReportResult
}

@Singleton
class ReportRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val log: AppLog,
    private val mirrors: MirrorManager,
    private val client: HttpClient,
) {
    /** Адрес сервера отчётов из сборки; тест на живом сервере подставляет свой. */
    @VisibleForTesting
    internal var serverUrl: String = BuildConfig.REPORTS_URL
        set(value) {
            field = value
            api = value.trimEnd('/').takeIf { it.isNotBlank() }?.let { ReportApi(client, it) }
        }

    private var api: ReportApi? = serverUrl.takeIf { it.isNotBlank() }?.let { ReportApi(client, it) }
    private val deviceKey = stringPreferencesKey("diag_device_id")
    private val sentKey = stringPreferencesKey("diag_sent")
    private val autoKey = booleanPreferencesKey("diag_auto_crash")

    /** Сервер отчётов настроен в этой сборке. */
    val hasServer: Boolean get() = api != null

    /** «Отправлять отчёты о сбоях автоматически» — по умолчанию выключено. */
    val autoCrash: Flow<Boolean> = context.appPrefs.data.map { it[autoKey] == true }

    suspend fun setAutoCrash(on: Boolean) {
        context.appPrefs.save { it[autoKey] = on }
    }

    suspend fun draft(crash: String? = null): ReportDraft = ReportDraft(Reports.newId(), device(), log.lines(), crash)

    suspend fun send(d: ReportDraft): ReportResult {
        val now = System.currentTimeMillis()
        val sent = context.appPrefs.data.first()[sentKey].orEmpty().split(',').mapNotNull { it.toLongOrNull() }
        val fallback = ReportResult.Fallback(d.id, Reports.githubIssueUrl(BuildConfig.REPORTS_REPO, d.id, d.device, d.log, d.crash, maxUrl = 1_200))
        val server = api ?: return fallback
        if (!Reports.allowed(sent, now)) return ReportResult.Limit
        return try {
            val payload = ReportPayload(
                id = d.id, kind = d.kind, deviceId = d.device.deviceId,
                title = "[${d.id}] " + (d.crash?.lineSequence()?.drop(1)?.firstOrNull()?.take(80) ?: "Проблема · ${d.device.device}"),
                body = Reports.body(d.id, d.device, d.log, d.crash),
                signature = d.crash?.let { Reports.signature(it.substringAfter('\n')) },
            )
            val answer = server.send(payload)
            context.appPrefs.save { it[sentKey] = (Reports.recent(sent, now) + now).joinToString(",") }
            ReportResult.Sent(answer.id, answer.url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.e("report", "сервер отчётов не ответил: ${e.javaClass.simpleName}")
            fallback
        }
    }

    /** Описание с клавиатуры телевизора к уже отправленному отчёту (кнопка «Написать здесь»). */
    suspend fun describe(id: String, text: String): DescribeResult {
        val server = api ?: return DescribeResult.Failed
        return try {
            server.describe(id, text.trim())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            log.e("report", "описание к $id не ушло: ${e.javaClass.simpleName}")
            DescribeResult.Failed
        }
    }

    private suspend fun device(): DeviceInfo {
        val res = context.resources
        val m = res.displayMetrics
        val dp = { px: Int -> (px / m.density).toInt() }
        return DeviceInfo(
            app = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            screen = "${m.widthPixels}×${m.heightPixels} (${dp(m.widthPixels)}×${dp(m.heightPixels)} dp)",
            fontScale = res.configuration.fontScale,
            network = network(),
            mirror = mirrors.current.value.removePrefix("https://"),
            deviceId = deviceId(),
        )
    }

    private fun network(): String = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "нет сети"
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "мобильная"
            else -> "другая"
        }
    }.getOrDefault("?")

    /** Случайный id установки: создаётся один раз, с аккаунтом не связан. */
    private suspend fun deviceId(): String {
        context.appPrefs.data.first()[deviceKey]?.let { return it }
        val id = UUID.randomUUID().toString().take(8)
        context.appPrefs.save { it[deviceKey] = id }
        return id
    }
}
