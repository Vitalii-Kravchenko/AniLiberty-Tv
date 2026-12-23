package com.anilibertytv.box

import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.datastore.core.CorruptionException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.database.TimecodeDao
import com.anilibertytv.box.core.database.TimecodeEntity
import com.anilibertytv.box.core.datastore.ResetBroken
import com.anilibertytv.box.core.datastore.save
import com.anilibertytv.shared.progress.LocalTimecode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** На приставке кончилось место или испортился файл настроек: приложение должно открываться. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class FullDiskTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val key = intPreferencesKey("n")
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()

    @After fun close() = db.close()

    @Test fun settingThatCannotBeWrittenIsSkipped() {
        // папки для файла не создать: на её месте уже лежит файл — та же ошибка записи, что и на полном диске
        val place = File(context.filesDir, "busy").apply { writeText("x") }
        val prefs = PreferenceDataStoreFactory.create(ResetBroken) { File(place, "a.preferences_pb") }
        assertThrows(IOException::class.java) { runBlocking { prefs.edit { it[key] = 1 } } }
        runBlocking { prefs.save { it[key] = 1 } }
    }

    @Test fun brokenSettingsStartFromDefaults() {
        fun broken(name: String) = File(context.filesDir, name).apply { writeBytes(ByteArray(64) { 0x7F }) }
        assertThrows(CorruptionException::class.java) {
            runBlocking { PreferenceDataStoreFactory.create { broken("old.preferences_pb") }.data.first() }
        }
        val file = broken("new.preferences_pb")
        val prefs = PreferenceDataStoreFactory.create(ResetBroken) { file }
        runBlocking {
            assertEquals(null, prefs.data.first()[key])
            prefs.save { it[key] = 7 }
            assertEquals(7, prefs.data.first()[key])
        }
    }

    @Test fun progressSurvivesFullDisk() {
        var full = true
        val real = db.timecodes()
        val dao = object : TimecodeDao by real {
            override suspend fun upsert(t: TimecodeEntity) = if (full) throw SQLiteFullException("database or disk is full") else real.upsert(t)
            override suspend fun delete(owner: Int, episodeId: String) = if (full) throw SQLiteFullException("database or disk is full") else real.delete(owner, episodeId)
            override suspend fun get(owner: Int, episodeId: String) = if (full) throw SQLiteFullException("unable to open database file") else real.get(owner, episodeId)
            override fun observeLatest(owner: Int): Flow<List<TimecodeEntity>> = if (full) flow { throw SQLiteFullException("unable to open database file") } else real.observeLatest(owner)
        }
        val progress = ProgressRepository(dao)
        val t = LocalTimecode("e1", 1, "a", "Аниме", null, "1", null, null, 600, 1400, false, 1, null, null)
        runBlocking {
            progress.save(t)
            progress.delete("e1")
            assertEquals("не сохранилось", null, progress.get("e1"))
            assertEquals("экран — без прогресса", emptyList<Any>(), progress.continueWatching.first())
            full = false
            progress.save(t)
            assertEquals(600, progress.get("e1")?.positionSec)
        }
    }
}
