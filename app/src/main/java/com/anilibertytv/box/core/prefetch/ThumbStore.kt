package com.anilibertytv.box.core.prefetch

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * Миниатюры перемотки для серий на диске (§14.1 п.8): второй раз кадры не достаём. На серию один файл —
 * записи «место, мс · длина · JPEG» подряд, новые дописываются в конец. Место, а не номер куска: у другого
 * качества той же серии куски свои, а сцены те же.
 *
 * Хозяева серий — «Серии заранее» и скачанное вручную: нет серии ни у кого из них — не нужны и её кадры.
 */
class ThumbStore(private val dir: File) {
    /** Кадры серии: место → JPEG; [whole] — готовы все, доставать больше нечего. */
    class Saved(val frames: Map<Long, ByteArray>, val whole: Boolean)

    private val lock = Any()
    private val owners = ArrayList<() -> Collection<String>>()

    /** Ещё один хозяин: отвечает, какие серии у него на диске. */
    fun owner(ids: () -> Collection<String>) = synchronized(lock) { owners += ids; Unit }

    /** Лежит ли серия на диске, хотя бы частью: кадры остальных не храним. */
    fun wanted(episodeId: String): Boolean = synchronized(lock) { owners.toList() }.any { episodeId in it() }

    fun load(episodeId: String): Saved = synchronized(lock) { read(file(episodeId)).first }

    /** Дописать кадры. Серию успели удалить — не пишем: файл остался бы ничьим. */
    fun add(episodeId: String, frames: Map<Long, ByteArray>, whole: Boolean) = synchronized(lock) {
        if (!wanted(episodeId)) return@synchronized
        val file = file(episodeId)
        val (old, end) = read(file)
        val fresh = frames.filterKeys { it !in old.frames }
        if (fresh.isEmpty() && (!whole || old.whole)) return@synchronized
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { d ->
            fresh.forEach { (ms, jpeg) -> d.writeLong(ms); d.writeInt(jpeg.size); d.write(jpeg) }
            if (whole && !old.whole) { d.writeLong(WHOLE); d.writeInt(0) }
        }
        runCatching {
            dir.mkdirs()
            RandomAccessFile(file, "rw").use {
                // хвост, оборванный пропажей питания, — долой
                it.setLength(end)
                it.seek(end)
                it.write(out.toByteArray())
            }
        }
        Unit
    }

    /** Убрать кадры серий, которых на диске больше нет. */
    fun sweep() = synchronized(lock) {
        val files = dir.listFiles().orEmpty()
        if (files.isEmpty()) return@synchronized
        val keep = owners.flatMap { it() }.map(::name).toSet()
        files.filter { it.name !in keep }.forEach { it.delete() }
    }

    fun bytes(episodeIds: Collection<String>): Long = episodeIds.sumOf { file(it).length() }

    private fun name(id: String) = id.filter { it.isLetterOrDigit() || it == '-' }
    private fun file(id: String) = File(dir, name(id))

    /** Целые записи и место, где они кончаются. */
    private fun read(file: File): Pair<Saved, Long> {
        val bytes = runCatching { file.readBytes() }.getOrDefault(ByteArray(0))
        val b = ByteBuffer.wrap(bytes)
        val frames = LinkedHashMap<Long, ByteArray>()
        var whole = false
        var end = 0
        while (b.remaining() >= HEAD) {
            val ms = b.getLong()
            val size = b.getInt()
            if (size < 0 || size > b.remaining() || (size == 0) != (ms == WHOLE) || ms < WHOLE) break
            if (ms == WHOLE) whole = true else frames[ms] = ByteArray(size).also { b.get(it) }
            end = b.position()
        }
        return Saved(frames, whole) to end.toLong()
    }

    private companion object {
        const val HEAD = 12
        const val WHOLE = -1L
    }
}
