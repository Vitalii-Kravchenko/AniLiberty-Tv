package com.anilibertytv.box

import com.anilibertytv.box.core.diag.FrameCounter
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
import com.anilibertytv.box.core.util.StartupGate
import android.os.Handler
import android.os.Looper
import com.anilibertytv.box.core.update.UpdateManager
import com.anilibertytv.box.core.update.UpdateWorker
import com.anilibertytv.box.core.util.AppLocale
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import androidx.profileinstaller.ProfileVerifier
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
    // канал «AniLiberty: новые серии» там же (§6.6); создаётся только при отложенном запуске
    @Inject lateinit var channel: dagger.Lazy<com.anilibertytv.box.core.tvhome.ChannelPublisher>
    @Inject lateinit var log: AppLog
    @Inject lateinit var frames: FrameCounter
    @Inject lateinit var ads: dagger.Lazy<com.anilibertytv.box.core.ads.AdsRepository>
    @Inject lateinit var prefetcher: dagger.Lazy<com.anilibertytv.box.core.prefetch.EpisodePrefetcher>
    @Inject lateinit var downloader: dagger.Lazy<com.anilibertytv.box.core.prefetch.EpisodeDownloader>
    @Inject lateinit var downloads: dagger.Lazy<com.anilibertytv.box.core.prefetch.DownloadStore>
    @Inject lateinit var content: ContentRepository

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate() {
        super.onCreate()
        // падения — в файл, при следующем запуске спросим про отчёт (§6.8)
        CrashCatcher.install(this, log)
        // подсказка «Обновлено до …» (§6.9) — сразу, это одно чтение настроек
        updates.onAppStart()
        // остальное первому экрану не нужно — после первого кадра (§14.1 п.7)
        startup.onProcessStart()
    }

    /** Отложенная работа при запуске; MainActivity сообщает о первом кадре. */
    val startup = StartupGate({ ms, block -> Handler(Looper.getMainLooper()).postDelayed(block, ms) }) {
        // обновления (§6.9): фоном раз в 12 ч; проверка при запуске — у каждого окна (MainActivity)
        UpdateWorker.schedule(this)
        // «Серии заранее» (§5.5): давно не смотренное и обрывки — при запуске и раз в сутки
        prefetcher.get().cleanupSoon()
        com.anilibertytv.box.core.prefetch.PrefetchCleanupWorker.schedule(this)
        // скачанное вручную (§5.6): проверить и докачать то, что не успело
        downloader.get().resumeSoon()
        channel.get().start()
        logCompilation()
        // реклама (§7.6): есть ли она сейчас — к первой серии ответ уже готов
        ads.get().probeSoon()
    }

    /**
     * В журнал (§6.8): скомпилирован ли код по профилю запуска. Сразу после обновления код
     * исполняется без заранее скомпилированного профиля, пока система не скомпилирует его в простое, —
     * в эти запуски заставка и переходы могут подёргиваться. Запись позволяет сверить рывки с этим.
     */
    private fun logCompilation() = Thread {
        runCatching { ProfileVerifier.getCompilationStatusAsync().get() }.onSuccess { st ->
            val text = when {
                st.isCompiledWithProfile -> "код скомпилирован по профилю запуска"
                st.hasProfileEnqueuedForCompilation() -> "профиль запуска ждёт компиляции системой: до неё возможны подёргивания"
                else -> "профиль запуска не установлен (код ${st.profileInstallResultCode})"
            }
            log.i("startup", text)
            frames.onCompiled(st.isCompiledWithProfile)
        }
    }.start()

    /** Система просит память (§14 п.3): отдаём свои кеши; картинки Coil чистит сам. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val action = MemoryTrim.action(level)
        if (action == TrimAction.None) return
        content.trimMemory()
        // до отложенного запуска «Серии заранее» могли и не создаваться — тогда и чистить нечего
        if (startup.started) prefetcher.get().trimMemory()
        // закрытие TLS-соединения пишет в сеть: на главном потоке Android роняет приложение
        // (NetworkOnMainThreadException, отчёт R-R3YH) — закрываем в фоне
        if (action == TrimAction.All) okHttp.dispatcher.executorService.execute { runCatching { okHttp.connectionPool.evictAll() } }
    }

    /**
     * Картинки (PLAN §6.4): память ~15% heap, диск 250 МБ, тот же OkHttp, что и у API.
     * На слабой приставке (§1.6 п.5): картинки без прозрачности — в RGB_565 (вдвое меньше памяти),
     * и не больше двух декодеров одновременно, чтобы декодирование не отнимало ядра у интерфейса.
     * crossfade по умолчанию включён, но экраны выключают его в «Упрощённых» анимациях (rememberImageRequest).
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            // картинки скачанных аниме — из их папки (§5.6), раньше сети и общего кеша
            add(com.anilibertytv.box.core.prefetch.DownloadedImages { downloads.get() })
            add(OkHttpNetworkFetcherFactory(callFactory = { okHttp }))
        }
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
