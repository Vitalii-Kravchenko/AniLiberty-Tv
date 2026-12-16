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

@Dao
interface TimecodeDao {
    @Upsert
    suspend fun upsert(t: TimecodeEntity)

    @Query("SELECT * FROM timecodes ORDER BY updatedAt DESC LIMIT 500")
    fun observeAll(): Flow<List<TimecodeEntity>>

    @Query("SELECT * FROM timecodes WHERE releaseId = :releaseId")
    fun observeRelease(releaseId: Int): Flow<List<TimecodeEntity>>

    @Query("SELECT * FROM timecodes WHERE episodeId = :episodeId")
    suspend fun get(episodeId: String): TimecodeEntity?

    @Query("DELETE FROM timecodes WHERE episodeId = :episodeId")
    suspend fun delete(episodeId: String)

    @Query("DELETE FROM timecodes WHERE releaseId = :releaseId")
    suspend fun deleteRelease(releaseId: Int)
}

@Database(entities = [TimecodeEntity::class], version = 1, exportSchema = false)
abstract class ProgressDatabase : RoomDatabase() {
    abstract fun timecodes(): TimecodeDao

    companion object {
        fun create(context: Context): ProgressDatabase =
            Room.databaseBuilder(context, ProgressDatabase::class.java, "progress.db").build()
    }
}
