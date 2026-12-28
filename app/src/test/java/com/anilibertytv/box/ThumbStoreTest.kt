package com.anilibertytv.box

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.anilibertytv.box.core.prefetch.ThumbStore
import java.io.File
import java.io.RandomAccessFile

/** Миниатюры серий на диске: дописываются, переживают обрыв записи и уходят вместе с серией. */
class ThumbStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val early = mutableSetOf("a-1")
    private val saved = mutableSetOf<String>()
    private val dir get() = File(tmp.root, "thumbs")
    private val store by lazy { ThumbStore(dir).apply { owner { early }; owner { saved } } }
    private fun jpeg(n: Int) = ByteArray(1000 + n) { (it * n).toByte() }

    @Test fun `дописывает и не повторяет`() {
        store.add("a-1", mapOf(2_500L to jpeg(1), 12_500L to jpeg(2)), whole = false)
        store.add("a-1", mapOf(12_500L to jpeg(9), 22_500L to jpeg(3)), whole = false)
        assertFalse(store.load("a-1").whole)
        store.add("a-1", emptyMap(), whole = true); store.add("a-1", emptyMap(), whole = true)
        val s = store.load("a-1")
        assertEquals(listOf(2_500L, 12_500L, 22_500L), s.frames.keys.toList())
        assertArrayEquals(jpeg(2), s.frames[12_500L])
        assertTrue(s.whole)
        assertEquals(3 * 12 + 1001 + 1002 + 1003 + 12L, store.bytes(listOf("a-1", "нет")))
    }

    @Test fun `обрыв записи теряет только последний кадр`() {
        store.add("a-1", mapOf(1L to jpeg(1), 2L to jpeg(2)), whole = false)
        RandomAccessFile(File(dir, "a-1"), "rw").use { it.setLength(it.length() - 300) }
        assertEquals(setOf(1L), store.load("a-1").frames.keys)
        store.add("a-1", mapOf(3L to jpeg(3)), whole = true)
        assertEquals(setOf(1L, 3L), store.load("a-1").frames.keys)
        assertTrue(store.load("a-1").whole)
    }

    @Test fun `мусор вместо файла — кадров просто нет`() {
        dir.mkdirs(); File(dir, "a-1").writeBytes(ByteArray(5000) { -1 })
        assertTrue(store.load("a-1").frames.isEmpty())
    }

    @Test fun `серия перешла к скачанным — кадры остались, удалили — ушли`() {
        store.add("a-1", mapOf(1L to jpeg(1)), whole = true)
        saved += "a-1"; early.clear(); store.sweep()
        assertTrue(store.load("a-1").whole)
        saved.clear(); store.sweep()
        assertEquals(0, dir.listFiles()!!.size)
        store.add("a-1", mapOf(1L to jpeg(1)), whole = true)
        assertEquals("удалённой ничего не пишем", 0, dir.listFiles()!!.size)
    }
}
