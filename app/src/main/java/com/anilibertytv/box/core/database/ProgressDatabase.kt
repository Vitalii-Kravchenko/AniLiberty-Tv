package com.anilibertytv.box.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.anilibertytv.shared.progress.LocalTimecode
import kotlinx.coroutines.flow.Flow

/**
 * Таймкод эпизода на этом устройстве (PLAN §5.3, §3.8). Для гостя это единственный прогресс,
 * после входа (этап 3) он отправляется в аккаунт. Снимок названия и картинок — чтобы ряд
 * «Продолжить просмотр» рисовался без сети.
 */
@Entity(tableName = "timecodes", indices = [Index("releaseId"), Index("updatedAt")])
data class TimecodeEntity(
    @PrimaryKey val episodeId: String,
    val releaseId: Int,
    val releaseAlias: String,
    val releaseName: String,
    val poster: String?,
    val episodeNumber: String,
    val episodeName: String?,
    val preview: String?,
    val positionSec: Int,
    val durationSec: Int,
    val watched: Boolean,
    val updatedAt: Long,
    val nextEpisodeId: String?,
    val nextEpisodeNumber: String?,
) {
    fun toModel() = LocalTimecode(
        episodeId, releaseId, releaseAlias, releaseName, poster, episodeNumber, episodeName, preview,
        positionSec, durationSec, watched, updatedAt, nextEpisodeId, nextEpisodeNumber,
    )

    companion object {
        fun from(t: LocalTimecode) = TimecodeEntity(
            t.episodeId, t.releaseId, t.releaseAlias, t.releaseName, t.poster, t.episodeNumber, t.episodeName,
            t.preview, t.positionSec, t.durationSec, t.watched, t.updatedAtMs, t.nextEpisodeId, t.nextEpisodeNumber,
        )
    }
}

/** Что зритель видел в релизе (для «Эпизод 4 из 12», полосы прогресса и «НОВАЯ СЕРИЯ»). */
data class ReleaseSeen(
    val releaseId: Int,
    val lastNumber: Double?,
    val watchedCount: Int,
    val lastAt: Long,
)

@Dao
interface TimecodeDao {
    @Upsert
    suspend fun upsert(t: TimecodeEntity)

    /**
     * Последняя серия каждого аниме, свежие — первыми. Раньше брались 500 последних серий вообще: отметили
     * просмотренными несколько длинных аниме — и остальные недосмотренные пропадали из «Продолжить просмотр».
     * Серия с отметкой «Не просмотрено» (место 0) — не просмотр, её не считаем.
     */
    @Query(
        "SELECT t.* FROM timecodes t JOIN (SELECT releaseId, MAX(updatedAt) AS at FROM timecodes " +
            "WHERE watched = 1 OR positionSec > 0 GROUP BY releaseId) m ON t.releaseId = m.releaseId AND t.updatedAt = m.at " +
            "WHERE t.watched = 1 OR t.positionSec > 0 ORDER BY t.updatedAt DESC LIMIT 500",
    )
    fun observeLatest(): Flow<List<TimecodeEntity>>

    @Query("SELECT * FROM timecodes WHERE releaseId = :releaseId")
    fun observeRelease(releaseId: Int): Flow<List<TimecodeEntity>>

    @Query("SELECT * FROM timecodes WHERE episodeId = :episodeId")
    suspend fun get(episodeId: String): TimecodeEntity?

    /** Только следующая серия: место, которое в это время пишет плеер, не трогаем. */
    @Query("UPDATE timecodes SET nextEpisodeId = :nextId, nextEpisodeNumber = :nextNumber WHERE episodeId = :episodeId")
    suspend fun setNext(episodeId: String, nextId: String, nextNumber: String)

    @Query("DELETE FROM timecodes WHERE episodeId = :episodeId")
    suspend fun delete(episodeId: String)

    @Query("DELETE FROM timecodes WHERE releaseId = :releaseId")
    suspend fun deleteRelease(releaseId: Int)

    @Query("SELECT episodeId FROM timecodes WHERE releaseId = :releaseId")
    suspend fun episodeIds(releaseId: Int): List<String>

    @Query("SELECT * FROM timecodes")
    suspend fun all(): List<TimecodeEntity>

    @Query("SELECT MAX(updatedAt) FROM timecodes")
    suspend fun lastAt(): Long?

    /** Сводка по релизам: последний начатый эпизод, сколько досмотрено, когда смотрели. */
    @Query(
        "SELECT releaseId, MAX(CAST(episodeNumber AS REAL)) AS lastNumber, SUM(watched) AS watchedCount, " +
            "MAX(updatedAt) AS lastAt FROM timecodes WHERE watched = 1 OR positionSec > 0 GROUP BY releaseId",
    )
    fun observeSeen(): Flow<List<ReleaseSeen>>

    @Query("SELECT * FROM timecodes WHERE episodeId IN (:ids)")
    suspend fun getAll(ids: List<String>): List<TimecodeEntity>
}

/**
 * Таймкод, который ждёт отправки в аккаунт (§5.3): переживает перезапуск и отсутствие сети.
 * Один эпизод — одна строка: новая запись заменяет старую.
 */
@Entity(tableName = "pending_timecodes")
data class PendingTimecodeEntity(
    @PrimaryKey val episodeId: String,
    val time: Int,
    val watched: Boolean,
    val queuedAt: Long,
) {
    val deleted: Boolean get() = time == DELETED

    companion object {
        private const val DELETED = -1

        /** Прогресс эпизода сбросили: в аккаунте его надо удалить. */
        fun deleted(episodeId: String, at: Long) = PendingTimecodeEntity(episodeId, DELETED, false, at)
    }
}

@Dao
interface PendingDao {
    @Upsert
    suspend fun upsert(items: List<PendingTimecodeEntity>)

    @Query("SELECT * FROM pending_timecodes ORDER BY queuedAt")
    suspend fun all(): List<PendingTimecodeEntity>

    @Query("SELECT COUNT(*) FROM pending_timecodes")
    suspend fun count(): Int

    @Query("SELECT episodeId FROM pending_timecodes")
    suspend fun ids(): List<String>

    /** Удаляет отправленное, но не то, что плеер успел записать заново во время отправки. */
    @Query("DELETE FROM pending_timecodes WHERE episodeId IN (:ids) AND queuedAt <= :sentAt")
    suspend fun deleteSent(ids: List<String>, sentAt: Long)

    @Query("DELETE FROM pending_timecodes")
    suspend fun clear()
}

@Database(entities = [TimecodeEntity::class, PendingTimecodeEntity::class], version = 2, exportSchema = false)
abstract class ProgressDatabase : RoomDatabase() {
    abstract fun timecodes(): TimecodeDao
    abstract fun pending(): PendingDao

    companion object {
        /** Этап 3: очередь отправки таймкодов. Прогресс гостя сохраняется. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_timecodes` (`episodeId` TEXT NOT NULL, `time` INTEGER NOT NULL, " +
                        "`watched` INTEGER NOT NULL, `queuedAt` INTEGER NOT NULL, PRIMARY KEY(`episodeId`))",
                )
            }
        }

        fun create(context: Context): ProgressDatabase =
            Room.databaseBuilder(context, ProgressDatabase::class.java, "progress.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
