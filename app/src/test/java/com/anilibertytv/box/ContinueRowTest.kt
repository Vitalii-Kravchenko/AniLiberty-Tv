package com.anilibertytv.box

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.util.BoxClock
import com.anilibertytv.shared.progress.LocalTimecode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** «Продолжить просмотр» и «Эпизод 4 из 12» после отметок в меню эпизода и «Отметить все». */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class ContinueRowTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ProgressDatabase::class.java).allowMainThreadQueries().build()
    private val progress = ProgressRepository(db.timecodes())

    @After fun close() = db.close()

    private fun tc(release: Int, n: Int, sec: Int, at: Long, watched: Boolean = false, last: Boolean = false) = LocalTimecode(
        "r$release-$n", release, "a$release", "Аниме $release", null, "$n", null, null, sec, 1400, watched, at,
        if (last) null else "r$release-${n + 1}", if (last) null else "${n + 1}",
    )

    private suspend fun row() = progress.continueWatching.first().map { "${it.episodeId}:${it.positionSec}" }

    /** Отметили просмотренным аниме на 700 серий: другое, недосмотренное, остаётся в ряду. */
    @Test fun markedLongAnimeDoesNotPushOthersOut() = runBlocking {
        progress.save(tc(1, 5, 700, at = 10))
        progress.saveAll((1..700).map { tc(2, it, 1400, at = 1_000L + it, watched = true, last = it == 700) })
        assertEquals(listOf("r1-5:700"), row())
        assertEquals(setOf(1, 2), progress.latest.first().keys)
    }

    /**
     * Приставку обесточили, интернета нет: часы показывают прошлый год. 6-ю серию досмотрели до 5:00 —
     * в ряду она, а не 5-я, и аниме первое; «Отметить все» сохраняет порядок серий.
     */
    @Test fun watchedWhileClockIsBehind() = runBlocking {
        val clock = ProgressRepository(db.timecodes(), BoxClock { 1_000L })
        clock.save(tc(1, 5, 700, at = 2_000))
        clock.save(tc(2, 1, 700, at = 3_000))
        assertEquals(listOf("r2-1:700", "r1-5:700"), row())
        clock.save(tc(1, 6, 300, at = 50))
        assertEquals(listOf("r1-6:300", "r2-1:700"), row())
        clock.save(tc(1, 6, 305, at = 55))
        assertEquals(listOf("r1-6:305", "r2-1:700"), row())
        clock.saveAll((1..3).map { tc(2, it, 1400, at = 60L + it, watched = true) })
        assertEquals("2-4", progress.latest.first().getValue(2).nextEpisodeId?.removePrefix("r"))
        // время снова верное
        clock.save(tc(1, 6, 400, at = 9_000))
        assertEquals(9_000L, progress.latest.first().getValue(1).updatedAtMs)
    }

    /** Смотрят 5-ю, со 2-й сняли отметку: ряд и «Эпизод 5» прежние. Сняли с единственной — аниме в ряду нет. */
    @Test fun unwatchedMarkDoesNotMoveContinue() = runBlocking {
        progress.save(tc(1, 5, 700, at = 10))
        progress.save(tc(1, 7, 0, at = 20))
        assertEquals(listOf("r1-5:700"), row())
        assertEquals(5.0, progress.seen.first().getValue(1).lastNumber)
        progress.save(tc(1, 5, 0, at = 30))
        assertEquals(emptyList<String>(), row())
        assertEquals(null, progress.seen.first()[1])
    }
}
