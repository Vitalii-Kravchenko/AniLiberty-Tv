package com.anilibertytv.box.core.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.anilibertytv.shared.model.EpisodeDto
import com.anilibertytv.shared.player.Quality

/** Какое качество включит плеер — одно правило для плеера и быстрого старта (§5.2, §14 п.2). */
object PlaybackQuality {
    /** «Авто» (§5.2): 1080p на безлимитном Wi-Fi или кабеле, иначе 720p. */
    fun auto(context: Context): Quality {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val fast = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        return if (fast) Quality.P1080 else Quality.P720
    }

    fun pick(context: Context, ep: EpisodeDto, chosen: Quality?): Quality? = Quality.pick(ep, chosen ?: auto(context))
}
