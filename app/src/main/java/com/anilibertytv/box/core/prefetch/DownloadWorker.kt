package com.anilibertytv.box.core.prefetch

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Пока приложение закрыто, а очередь не пуста (§5.6): держит его живым, чтобы загрузка шла дальше. Сам
 * ничего не качает — этим занят [EpisodeDownloader]. Android даёт такой задаче 10 минут за раз, потом
 * останавливает и запускает снова; оборвавшийся кусок продолжится с того же места.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val downloader = EntryPointAccessors.fromApplication(applicationContext, DownloadEntryPoint::class.java).downloader()
        if (!downloader.waiting()) return Result.success()
        downloader.start()
        downloader.idle.first { it }
        // встали из-за места или лимитной сети: проверим позже
        return if (downloader.waiting()) Result.retry() else Result.success()
    }

    companion object {
        private const val NAME = "episode-download"

        fun schedule(context: Context) {
            val req = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            // в проверках WorkManager не запущен
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, req) }
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface DownloadEntryPoint {
    fun downloader(): EpisodeDownloader
}
