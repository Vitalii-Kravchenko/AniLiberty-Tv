package com.anilibertytv.box.core.database

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.anilibertytv.shared.progress.LocalTimecode
import kotlinx.coroutines.flow.Flow

/**
 * Чья история просмотра: у гостя и у каждого аккаунта она своя (§3.8). Раньше была одна на приставку:
 * просмотр гостя после входа уходил в аккаунт, а из него — в следующий.
 */
object Viewer {
    const val GUEST = 0

    /** Вошли, но номер аккаунта ещё не пришёл (нет сети сразу после входа): придёт — записи станут его. */
    const val UNNAMED = -1

    /** Записано до 0.8.30, когда история была общей: достаётся тому, кто вошёл в момент обновления. */
    const val BEFORE = -2

    // остальные — id аккаунта на сайте
}

/**
 * Таймкод эпизода на этом устройстве (PLAN §5.3, §3.8) — у каждого зрителя свой ([Viewer]). Снимок
 * названия и картинок — чтобы ряд «Продолжить просмотр» рисовался без сети.
 */
@Entity(tableName = "timecodes", primaryKeys = ["owner", "episodeId"], indices = [Index("owner", "releaseId"), Index("updatedAt")])
data class TimecodeEntity(
    val owner: Int,
    val episodeId: String,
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
    @ColumnInfo(defaultValue = "0") val again: Boolean = false,
) {
    fun toModel() = LocalTimecode(
        episodeId, releaseId, releaseAlias, releaseName, poster, episodeNumber, episodeName, preview,
        positionSec, durationSec, watched, updatedAt, nextEpisodeId, nextEpisodeNumber, again,
    )

    companion object {
        fun from(t: LocalTimecode, owner: Int) = TimecodeEntity(
            owner, t.episodeId, t.releaseId, t.releaseAlias, t.releaseName, t.poster, t.episodeNumber, t.episodeName,
            t.preview, t.positionSec, t.durationSec, t.watched, t.updatedAtMs, t.nextEpisodeId, t.nextEpisodeNumber, t.again,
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
            "WHERE owner = :owner AND (watched = 1 OR positionSec > 0) GROUP BY releaseId) m ON t.releaseId = m.releaseId AND t.updatedAt = m.at " +
            "WHERE t.owner = :owner AND (t.watched = 1 OR t.positionSec > 0) ORDER BY t.updatedAt DESC LIMIT 500",
    )
    fun observeLatest(owner: Int): Flow<List<TimecodeEntity>>

    @Query("SELECT * FROM timecodes WHERE owner = :owner AND releaseId = :releaseId")
    fun observeRelease(owner: Int, releaseId: Int): Flow<List<TimecodeEntity>>

    @Query("SELECT * FROM timecodes WHERE owner = :owner AND episodeId = :episodeId")
    suspend fun get(owner: Int, episodeId: String): TimecodeEntity?

    /** Только следующая серия (пересмотр прежней — снова «досмотрена»): место, которое в это время пишет плеер, не трогаем. */
    @Query("UPDATE timecodes SET nextEpisodeId = :nextId, nextEpisodeNumber = :nextNumber, watched = (watched OR again), again = 0 WHERE owner = :owner AND episodeId = :episodeId")
    suspend fun setNext(owner: Int, episodeId: String, nextId: String, nextNumber: String)

    @Query("DELETE FROM timecodes WHERE owner = :owner AND episodeId = :episodeId")
    suspend fun delete(owner: Int, episodeId: String)

    @Query("DELETE FROM timecodes WHERE owner = :owner AND releaseId = :releaseId")
    suspend fun deleteRelease(owner: Int, releaseId: Int)

    @Query("SELECT episodeId FROM timecodes WHERE owner = :owner AND releaseId = :releaseId")
    suspend fun episodeIds(owner: Int, releaseId: Int): List<String>

    @Query("SELECT * FROM timecodes WHERE owner = :owner")
    suspend fun all(owner: Int): List<TimecodeEntity>

    @Query("SELECT MAX(updatedAt) FROM timecodes")
    suspend fun lastAt(): Long?

    /** Сводка по релизам: последний начатый эпизод, сколько досмотрено, когда смотрели. */
    @Query(
        "SELECT releaseId, MAX(CAST(episodeNumber AS REAL)) AS lastNumber, SUM(watched) AS watchedCount, " +
            "MAX(updatedAt) AS lastAt FROM timecodes WHERE owner = :owner AND (watched = 1 OR positionSec > 0) GROUP BY releaseId",
    )
    fun observeSeen(owner: Int): Flow<List<ReleaseSeen>>

    @Query("SELECT * FROM timecodes WHERE owner = :owner AND episodeId IN (:ids)")
    suspend fun getAll(owner: Int, ids: List<String>): List<TimecodeEntity>

    /** Записи [from] становятся записями [to] вместе с неотправленным; одна и та же серия — остаётся новее. */
    @Transaction
    suspend fun move(from: Int, to: Int) {
        dropOlder(from, to)
        moveRest(from, to)
        dropOlderPending(from, to)
        movePending(from, to)
    }

    @Transaction
    suspend fun forget(owner: Int) {
        forgetTimecodes(owner)
        forgetPending(owner)
    }

    @Query(
        "DELETE FROM timecodes WHERE owner = :from AND EXISTS (SELECT 1 FROM timecodes n WHERE n.owner = :to " +
            "AND n.episodeId = timecodes.episodeId AND n.updatedAt >= timecodes.updatedAt)",
    )
    suspend fun dropOlder(from: Int, to: Int)

    @Query("UPDATE OR REPLACE timecodes SET owner = :to WHERE owner = :from")
    suspend fun moveRest(from: Int, to: Int)

    @Query(
        "DELETE FROM pending_timecodes WHERE owner = :from AND EXISTS (SELECT 1 FROM pending_timecodes n WHERE n.owner = :to " +
            "AND n.episodeId = pending_timecodes.episodeId AND n.queuedAt >= pending_timecodes.queuedAt)",
    )
    suspend fun dropOlderPending(from: Int, to: Int)

    @Query("UPDATE OR REPLACE pending_timecodes SET owner = :to WHERE owner = :from")
    suspend fun movePending(from: Int, to: Int)

    @Query("DELETE FROM timecodes WHERE owner = :owner")
    suspend fun forgetTimecodes(owner: Int)

    @Query("DELETE FROM pending_timecodes WHERE owner = :owner")
    suspend fun forgetPending(owner: Int)
}

/**
 * Таймкод, который ждёт отправки в аккаунт (§5.3): переживает перезапуск и отсутствие сети.
 * Один эпизод — одна строка: новая запись заменяет старую. Уходит только в тот аккаунт, в котором
 * смотрели ([owner]): вышли, не дождавшись сети, — отправится, когда войдут в него снова.
 */
@Entity(tableName = "pending_timecodes", primaryKeys = ["owner", "episodeId"])
data class PendingTimecodeEntity(
    val owner: Int,
    val episodeId: String,
    val time: Int,
    val watched: Boolean,
    val queuedAt: Long,
) {
    val deleted: Boolean get() = time == DELETED

    companion object {
        private const val DELETED = -1

        /** Прогресс эпизода сбросили: в аккаунте его надо удалить. */
        fun deleted(owner: Int, episodeId: String, at: Long) = PendingTimecodeEntity(owner, episodeId, DELETED, false, at)
    }
}

@Dao
interface PendingDao {
    @Upsert
    suspend fun upsert(items: List<PendingTimecodeEntity>)

    @Query("SELECT * FROM pending_timecodes WHERE owner = :owner ORDER BY queuedAt")
    suspend fun all(owner: Int): List<PendingTimecodeEntity>

    @Query("SELECT episodeId FROM pending_timecodes WHERE owner = :owner")
    suspend fun ids(owner: Int): List<String>

    /** Удаляет отправленное, но не то, что плеер успел записать заново во время отправки. */
    @Query("DELETE FROM pending_timecodes WHERE owner = :owner AND episodeId IN (:ids) AND queuedAt <= :sentAt")
    suspend fun deleteSent(owner: Int, ids: List<String>, sentAt: Long)
}

@Database(entities = [TimecodeEntity::class, PendingTimecodeEntity::class], version = 4, exportSchema = false)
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

        /** 0.8.30: у каждого зрителя своя история. Прежняя, общая, — [Viewer.BEFORE]. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val rest = "`releaseId`, `releaseAlias`, `releaseName`, `poster`, `episodeNumber`, `episodeName`, `preview`, `positionSec`, " +
                    "`durationSec`, `watched`, `updatedAt`, `nextEpisodeId`, `nextEpisodeNumber`"
                db.execSQL("DROP INDEX IF EXISTS `index_timecodes_releaseId`")
                db.execSQL("DROP INDEX IF EXISTS `index_timecodes_updatedAt`")
                db.execSQL("ALTER TABLE `timecodes` RENAME TO `timecodes_old`")
                db.execSQL(
                    "CREATE TABLE `timecodes` (`owner` INTEGER NOT NULL, `episodeId` TEXT NOT NULL, `releaseId` INTEGER NOT NULL, `releaseAlias` TEXT NOT NULL, " +
                        "`releaseName` TEXT NOT NULL, `poster` TEXT, `episodeNumber` TEXT NOT NULL, `episodeName` TEXT, `preview` TEXT, " +
                        "`positionSec` INTEGER NOT NULL, `durationSec` INTEGER NOT NULL, `watched` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`nextEpisodeId` TEXT, `nextEpisodeNumber` TEXT, PRIMARY KEY(`owner`, `episodeId`))",
                )
                db.execSQL("INSERT INTO `timecodes` (`owner`, `episodeId`, $rest) SELECT ${Viewer.BEFORE}, `episodeId`, $rest FROM `timecodes_old`")
                db.execSQL("DROP TABLE `timecodes_old`")
                db.execSQL("CREATE INDEX `index_timecodes_owner_releaseId` ON `timecodes` (`owner`, `releaseId`)")
                db.execSQL("CREATE INDEX `index_timecodes_updatedAt` ON `timecodes` (`updatedAt`)")
                db.execSQL("ALTER TABLE `pending_timecodes` RENAME TO `pending_old`")
                db.execSQL(
                    "CREATE TABLE `pending_timecodes` (`owner` INTEGER NOT NULL, `episodeId` TEXT NOT NULL, `time` INTEGER NOT NULL, " +
                        "`watched` INTEGER NOT NULL, `queuedAt` INTEGER NOT NULL, PRIMARY KEY(`owner`, `episodeId`))",
                )
                db.execSQL(
                    "INSERT INTO `pending_timecodes` (`owner`, `episodeId`, `time`, `watched`, `queuedAt`) " +
                        "SELECT ${Viewer.BEFORE}, `episodeId`, `time`, `watched`, `queuedAt` FROM `pending_old`",
                )
                db.execSQL("DROP TABLE `pending_old`")
            }
        }

        /** 0.9.8: серию смотрят заново ([LocalTimecode.again]). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `timecodes` ADD COLUMN `again` INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun create(context: Context): ProgressDatabase =
            Room.databaseBuilder(context, ProgressDatabase::class.java, "progress.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
    }
}
