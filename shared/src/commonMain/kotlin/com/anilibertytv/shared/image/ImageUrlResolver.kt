package com.anilibertytv.shared.image

import com.anilibertytv.shared.api.ApiConfig

/** Превращает пути картинок API (`/storage/...`) в полные адреса CDN. */
object ImageUrlResolver {
    fun resolve(path: String?, host: String = ApiConfig.CDN_HOST): String? {
        if (path.isNullOrBlank()) return null
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return host.trimEnd('/') + "/" + path.trimStart('/')
    }
}
