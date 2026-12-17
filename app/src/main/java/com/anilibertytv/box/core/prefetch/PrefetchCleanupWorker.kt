package com.anilibertytv.box.core.prefetch

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Раз в сутки: серии аниме, которое не включали 3 дня, удаляются (§5.5 п.2). Сеть не нужна. */
class PrefetchCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        EntryPointAccessors.fromApplication(applicationContext, PrefetchEntryPoint::class.java).episodes().cleanup()
        return Result.success()
    }

    companion object {
        private const val NAME = "prefetch-cleanup"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<PrefetchCleanupWorker>(1, TimeUnit.DAYS).setInitialDelay(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface PrefetchEntryPoint {
    fun episodes(): EpisodeStore
}
