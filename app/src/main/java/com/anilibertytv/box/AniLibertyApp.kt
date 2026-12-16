package com.anilibertytv.box

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.anilibertytv.box.core.update.UpdateManager
import com.anilibertytv.box.core.update.UpdateWorker
import com.anilibertytv.box.core.util.AppLocale
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import javax.inject.Inject

@HiltAndroidApp
class AniLibertyApp : Application(), SingletonImageLoader.Factory {

    @Inject lateinit var okHttp: OkHttpClient
    @Inject lateinit var updates: UpdateManager

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate() {
        super.onCreate()
        // обновления (§6.9): подсказка после обновления, проверка при запуске и фоном раз в 12 ч
        updates.onAppStart()
        UpdateWorker.schedule(this)
    }

    /** Картинки (PLAN §6.4): память ~15% heap, диск 250 МБ, тот же OkHttp, что и у API. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttp })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("images").toOkioPath())
                .maxSizeBytes(250L * 1024 * 1024)
                .build()
        }
        .crossfade(true)
        .build()
}
