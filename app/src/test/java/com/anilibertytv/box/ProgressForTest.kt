package com.anilibertytv.box

import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import java.util.WeakHashMap

private val opened = WeakHashMap<ProgressDatabase, MutableList<ProgressRepository>>()

/** Прогресс, который [finish] остановит до закрытия базы. */
fun progressOf(db: ProgressDatabase, viewers: Flow<Int?>): ProgressRepository =
    ProgressRepository(db.timecodes(), viewers = viewers).also { opened.getOrPut(db) { mutableListOf() } += it }

/**
 * Закрывает базу после теста. Прогресс узнаёт зрителя в фоне и пишет в базу; закрыть её посреди записи —
 * ошибка, которую корутины покажут в следующем, ни в чём не виноватом тесте.
 */
fun ProgressDatabase.finish() {
    runBlocking { opened.remove(this@finish).orEmpty().forEach { it.stop() } }
    close()
}
