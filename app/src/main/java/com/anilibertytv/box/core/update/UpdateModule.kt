package com.anilibertytv.box.core.update

import com.anilibertytv.box.core.util.hasInternet
import com.anilibertytv.box.core.util.isOnline
import com.anilibertytv.box.core.util.networkBack
import android.content.Context
import android.provider.Settings
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.shared.update.UpdateChecker
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object UpdateModule {
    @Provides
    @Singleton
    fun updateManager(@ApplicationContext context: Context, http: HttpClient, ok: OkHttpClient, appLog: AppLog): UpdateManager =
        UpdateManager(
            checker = UpdateChecker(http),
            // APK большой: без кэша OkHttp, чтобы не дублировать файл на диске
            downloader = ApkDownloader(ok.newBuilder().cache(null).build(), File(context.cacheDir, "updates")),
            verifier = ApkVerifier(context),
            installer = ApkInstaller(context),
            prefs = UpdatePrefs(context),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            // на эмуляторах CI окно обновления перехватило бы пульт у остальных проверок
            checksOnStart = { !BuildConfig.EMULATOR || Settings.Global.getInt(context.contentResolver, "aniliberty_updates", 0) == 1 },
            online = { isOnline(context) },
            networkBack = { networkBack(context).first() },
            // загрузка сорвалась без интернета — не ошибка приложения: только в отчёт
            log = { error, msg -> if (error && hasInternet(context)) appLog.e("update", msg) else appLog.i("update", msg) },
        )
}
