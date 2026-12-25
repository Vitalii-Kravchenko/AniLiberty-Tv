package com.anilibertytv.box.core.network

import okhttp3.ConnectionPool
import com.anilibertytv.box.core.util.hasInternet
import com.anilibertytv.box.core.diag.LoadFailure
import android.content.Context
import android.provider.Settings
import com.anilibertytv.box.BuildConfig
import com.anilibertytv.box.core.datastore.DataStoreMirrorStore
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.diag.DiagInterceptor
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.ApiConfig
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.mirror.MirrorStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/** Сеть (PLAN §6.3): один OkHttpClient на всё приложение — API, картинки, позже видео. */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun deadConnections(@ApplicationContext context: Context): DeadConnections = DeadConnections(ConnectionPool()).also { it.watch(context) }

    @Provides
    @Singleton
    fun okHttp(@ApplicationContext context: Context, log: AppLog, dead: DeadConnections): OkHttpClient = OkHttpClient.Builder()
        .connectionPool(dead.pool)
        .eventListenerFactory(dead)
        .connectTimeout(ApiConfig.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(ApiConfig.REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .cache(Cache(File(context.cacheDir, "http"), 50L * 1024 * 1024))
        .followRedirects(true)
        .addInterceptor(DiagInterceptor(log))
        .build()

    @Provides
    @Singleton
    fun httpClient(okHttp: OkHttpClient): HttpClient =
        createHttpClient(OkHttp.create { preconfigured = okHttp }, ApiConfig.userAgent(BuildConfig.VERSION_NAME))

    @Provides
    @Singleton
    fun mirrorStore(@ApplicationContext context: Context): MirrorStore = DataStoreMirrorStore(context)

    @Provides
    @Singleton
    fun mirrors(@ApplicationContext context: Context, store: MirrorStore, log: AppLog): MirrorManager =
        MirrorManager(
            testServer(context)?.let(::listOf) ?: ApiConfig.defaultMirrors, store,
            onSwitch = { from, to -> log.w("mirror", "$from не отвечает, теперь $to") },
            onFailed = { e -> LoadFailure.write(log, e, online = hasInternet(context)) },
        )

    /**
     * Проверка аккаунта на эмуляторе (`.github/scripts/fake_account.py`): вместо сайта — сервер на машине
     * с эмулятором. Только в сборке для эмуляторов: в релизе адрес подменить нельзя.
     */
    private fun testServer(context: Context): String? =
        if (BuildConfig.EMULATOR) Settings.Global.getString(context.contentResolver, "aniliberty_api")?.ifBlank { null } else null

    @Provides
    @Singleton
    fun api(client: HttpClient, mirrors: MirrorManager): AniLibertyApi = AniLibertyApi(client, mirrors)
}
