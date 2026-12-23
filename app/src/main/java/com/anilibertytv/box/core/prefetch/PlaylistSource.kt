package com.anilibertytv.box.core.prefetch

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * Плейлист серии: сначала из сети, а не открылся — из [saved] (§5.5). Сначала сеть, потому что
 * список на сервере могли обновить, а скачана бывает не вся серия.
 */
@OptIn(UnstableApi::class)
class PlaylistSource(private val net: DataSource, private val saved: (String) -> String?) : DataSource {
    private var current: DataSource = net

    override fun open(dataSpec: DataSpec): Long {
        current = net
        return try {
            net.open(dataSpec)
        } catch (e: IOException) {
            runCatching { net.close() }
            val text = saved(dataSpec.uri.toString()) ?: throw e
            current = ByteArrayDataSource(text.encodeToByteArray())
            current.open(dataSpec)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current.read(buffer, offset, length)
    override fun getUri(): Uri? = current.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current.responseHeaders
    override fun addTransferListener(transferListener: TransferListener) = net.addTransferListener(transferListener)
    override fun close() = current.close()
}
