package com.anilibertytv.box.core.prefetch

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/** Источник, который выбирает, откуда читать, при каждом открытии, а не когда его создали. */
@OptIn(UnstableApi::class)
class LateDataSource(private val pick: () -> DataSource) : DataSource {
    private val listeners = ArrayList<TransferListener>()
    private var current: DataSource? = null

    override fun open(dataSpec: DataSpec): Long {
        val source = pick()
        listeners.forEach(source::addTransferListener)
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(current).read(buffer, offset, length)
    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders.orEmpty()
    override fun addTransferListener(transferListener: TransferListener) { listeners += transferListener }

    override fun close() {
        // uri после закрытия не нужен, а открытый заново источник будет уже другим
        try { current?.close() } finally { current = null }
    }
}
