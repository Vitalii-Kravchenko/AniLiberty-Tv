package com.anilibertytv.box.core.prefetch

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * Источник, который выбирает, откуда читать, при каждом открытии, а не когда его создали.
 *
 * Сам источник каждой фабрики — один на всё время: кеш Media3 после ошибки диска (места нет совсем) идёт в
 * сеть только со второй попытки и помнит об этом сам. С новым источником на каждое открытие видео не играло.
 */
@OptIn(UnstableApi::class)
class LateDataSource(private val pick: () -> DataSource.Factory) : DataSource {
    private val listeners = ArrayList<TransferListener>()
    private val sources = HashMap<DataSource.Factory, DataSource>()
    private var current: DataSource? = null

    override fun open(dataSpec: DataSpec): Long {
        val source = pick().let { f -> sources.getOrPut(f) { f.createDataSource().also { listeners.forEach(it::addTransferListener) } } }
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(current).read(buffer, offset, length)
    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders.orEmpty()

    override fun addTransferListener(transferListener: TransferListener) {
        listeners += transferListener
        sources.values.forEach { it.addTransferListener(transferListener) }
    }

    override fun close() {
        // uri после закрытия не нужен, а открыть заново могут уже другой источник
        try { current?.close() } finally { current = null }
    }
}
