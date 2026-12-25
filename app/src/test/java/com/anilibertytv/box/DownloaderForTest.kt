package com.anilibertytv.box

import android.app.Application
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.core.prefetch.EpisodeDownloader
import com.anilibertytv.box.core.prefetch.EpisodePrefetcher
import com.anilibertytv.box.core.prefetch.EpisodeStore
import com.anilibertytv.shared.api.AniLibertyApi
import okhttp3.OkHttpClient

/** Загрузчик серий (§5.6), как его собирает приложение. */
fun downloaderOf(
    context: Application, store: EpisodeStore, api: AniLibertyApi, disk: DiskCache, http: OkHttpClient, log: AppLog,
    prefetcher: EpisodePrefetcher = EpisodePrefetcher(context, store, http, log),
): EpisodeDownloader =
    EpisodeDownloader(context, store, prefetcher, UiPrefs(context), api, disk, http, log)
