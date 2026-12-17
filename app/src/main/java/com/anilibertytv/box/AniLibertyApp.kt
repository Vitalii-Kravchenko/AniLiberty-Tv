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
import coil3.request.allowRgb565
import coil3.bitmapFactoryMaxParallelism
import coil3.memoryCacheMaxSizePercentWhileInBackground
import com.anilibertytv.box.core.data.ContentRepository
import com.anilibertytv.box.core.util.MemoryTrim
import com.anilibertytv.box.core.util.TrimAction
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.diag.CrashCatcher
import com.anilibertytv.box.core.tvhome.WatchNextPublisher
import com.anilibertytv.box.core.util.DeviceProfile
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
    // создаются при запуске: слушают вход и изменения прогресса (PLAN §5.3, §7.3)
    @Inject lateinit var sync: SyncRepository
    @Inject lateinit var library: LibraryRepository
    // «Продолжить просмотр» на главном экране Google TV (§6.6): слушает прогресс
    @Inject lateinit var watchNext: WatchNextPublisher
    // канал «AniLiberty: новые серии» там же (§6.6)
    @Inject lateinit var channel: com.anilibertytv.box.core.tvhome.ChannelPublisher
    @Inject lateinit var log: AppLog
    @Inject lateinit var prefetcher: com.anilibertytv.box.core.prefetch.EpisodePrefetcher
    @Inject lateinit var content: ContentRepository

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate() {
        super.onCreate()
        // падения — в файл, при следующем запуске спросим про отчёт (§6.8)
        CrashCatcher.install(this, log)
        // обновления (§6.9): подсказка после обновления, проверка при запуске и фоном раз в 12 ч
        updates.onAppStart()
        UpdateWorker.schedule(this)
        // «Серии заранее» (§5.5): давно не смотренное и обрывки — при запуске и раз в сутки
        prefetcher.cleanupSoon()
        com.anilibertytv.box.core.prefetch.PrefetchCleanupWorker.schedule(this)
        channel.start()
    }

    /** Система просит память (§14 п.3): отдаём свои кеши; картинки Coil чистит сам. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val action = MemoryTrim.action(level)
        if (action == TrimAction.None) return
        content.trimMemory()
        prefetcher.trimMemory()
        if (action == TrimAction.All) okHttp.connectionPool.evictAll()
    }

    /**
     * Картинки (PLAN §6.4): память ~15% heap, диск 250 МБ, тот же OkHttp, что и у API.
     * На слабой приставке (§1.6 п.5): картинки без прозрачности — в RGB_565 (вдвое меньше памяти),
     * и не больше двух декодеров одновременно, чтобы декодирование не отнимало ядра у интерфейса.
     * crossfade по умолчанию включён, но экраны выключают его в «Упрощённых» анимациях (rememberImageRequest).
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttp })) }
        .apply {
            if (DeviceProfile.of(context).weak) {
                allowRgb565(true)
                bitmapFactoryMaxParallelism(2)
            }
        }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.15).build() }
        // свёрнуто приложение — кеш картинок в памяти вдвое меньше (§14 п.3): память нужна другим
        .memoryCacheMaxSizePercentWhileInBackground(0.5)
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("images").toOkioPath())
                .maxSizeBytes(250L * 1024 * 1024)
                .build()
        }
        .crossfade(true)
        .build()
}
