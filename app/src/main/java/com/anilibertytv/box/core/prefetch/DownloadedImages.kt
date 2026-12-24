package com.anilibertytv.box.core.prefetch

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Картинки аниме, у которого есть скачанные серии, — из его папки, а не из сети: общий кеш картинок
 * вытесняет старое, и страница без интернета открывалась бы без постера и кадров (§5.6).
 */
class DownloadedImages(private val store: () -> DownloadStore) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val url = chain.request.data as? String ?: return chain.proceed()
        val downloads = store()
        // список уже в памяти — без перехода на другой поток: картинка из памяти должна появиться в том же кадре
        val file = (if (downloads.imagesReady) downloads.image(url) else withContext(Dispatchers.IO) { downloads.image(url) }) ?: return chain.proceed()
        val local = chain.withRequest(chain.request.newBuilder().data(file).memoryCacheKey(url).build()).proceed()
        return if (local is ErrorResult) chain.proceed() else local
    }
}
