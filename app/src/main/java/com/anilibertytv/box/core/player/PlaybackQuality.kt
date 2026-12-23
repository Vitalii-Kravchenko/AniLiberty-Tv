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

    /**
     * [chosen] — выбор человека, null — «Авто». [onDisk] — высота качества, в котором серия уже целиком
     * скачана (§5.5): в «Авто» играет она. Раньше без сети «Авто» брало 720p, хотя на диске лежала
     * серия в 1080p, а после снижения качества скачанная в 720p качалась заново. [offline] — сети нет:
     * играет то, что на диске, даже если выбрано другое качество — иначе не играет ничего.
     */
    fun pick(ep: EpisodeDto, chosen: Quality?, onDisk: Int?, offline: Boolean = false, auto: () -> Quality): Quality? =
        Quality.available(ep).firstOrNull { (chosen == null || offline) && it.height == onDisk } ?: Quality.pick(ep, chosen ?: auto())
}
