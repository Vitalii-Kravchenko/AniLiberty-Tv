package com.anilibertytv.box

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.database.PendingTimecodeEntity
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.database.Viewer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Обновление с самых первых версий (0.1–0.3): прогресс на месте, приложение открывается. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ProgressMigrationTest {
    @Test fun progressSurvivesUpdateFromFirstVersion() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.openOrCreateDatabase("progress.db", Context.MODE_PRIVATE, null).use { db ->
            db.execSQL(
                "CREATE TABLE `timecodes` (`episodeId` TEXT NOT NULL, `releaseId` INTEGER NOT NULL, `releaseAlias` TEXT NOT NULL, " +
                    "`releaseName` TEXT NOT NULL, `poster` TEXT, `episodeNumber` TEXT NOT NULL, `episodeName` TEXT, `preview` TEXT, " +
                    "`positionSec` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `watched` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                    "`nextEpisodeId` TEXT, `nextEpisodeNumber` TEXT, PRIMARY KEY(`episodeId`))",
            )
            db.execSQL("CREATE INDEX `index_timecodes_releaseId` ON `timecodes` (`releaseId`)")
            db.execSQL("CREATE INDEX `index_timecodes_updatedAt` ON `timecodes` (`updatedAt`)")
            db.execSQL("INSERT INTO timecodes VALUES ('e1', 9, 'a', 'Аниме', NULL, '3', NULL, NULL, 600, 1400, 0, 1000, 'e2', '4')")
            db.version = 1
        }
        val db = ProgressDatabase.create(context)
        assertEquals(listOf("e1" to 600), db.timecodes().all(Viewer.BEFORE).map { it.episodeId to it.positionSec })
        db.pending().upsert(listOf(PendingTimecodeEntity(7, "e1", 600, false, 1000)))
        assertEquals(listOf("e1"), db.pending().ids(7))
        db.close()
    }

    /** 0.8.29 → 0.8.30: общая история вместе с неотправленным достаётся тому, кто вошёл, а не всем подряд. */
    @Test fun sharedHistoryGoesToWhoIsSignedIn() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        context.openOrCreateDatabase("progress.db", Context.MODE_PRIVATE, null).use { db ->
            db.execSQL(
                "CREATE TABLE `timecodes` (`episodeId` TEXT NOT NULL, `releaseId` INTEGER NOT NULL, `releaseAlias` TEXT NOT NULL, " +
                    "`releaseName` TEXT NOT NULL, `poster` TEXT, `episodeNumber` TEXT NOT NULL, `episodeName` TEXT, `preview` TEXT, " +
                    "`positionSec` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `watched` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                    "`nextEpisodeId` TEXT, `nextEpisodeNumber` TEXT, PRIMARY KEY(`episodeId`))",
            )
            db.execSQL("CREATE INDEX `index_timecodes_releaseId` ON `timecodes` (`releaseId`)")
            db.execSQL("CREATE INDEX `index_timecodes_updatedAt` ON `timecodes` (`updatedAt`)")
            db.execSQL(
                "CREATE TABLE `pending_timecodes` (`episodeId` TEXT NOT NULL, `time` INTEGER NOT NULL, `watched` INTEGER NOT NULL, " +
                    "`queuedAt` INTEGER NOT NULL, PRIMARY KEY(`episodeId`))",
            )
            db.execSQL("INSERT INTO timecodes VALUES ('e1', 9, 'a', 'Аниме', NULL, '3', NULL, NULL, 600, 1400, 0, 1000, 'e2', '4')")
            db.execSQL("INSERT INTO pending_timecodes VALUES ('e1', 600, 0, 1000)")
            db.version = 2
        }
        val db = ProgressDatabase.create(context)
        val who = MutableStateFlow<Int?>(null)
        val progress = ProgressRepository(db.timecodes(), viewers = who)
        who.value = 7
        assertEquals(listOf("e1"), progress.all().map { it.episodeId })
        assertEquals("e2", progress.get("e1")?.nextEpisodeId)
        assertEquals(listOf("e1"), db.pending().ids(7))
        who.value = Viewer.GUEST
        progress.current.first { it == Viewer.GUEST }
        assertEquals(emptyList<String>(), progress.all().map { it.episodeId })
        db.close()
    }
}
