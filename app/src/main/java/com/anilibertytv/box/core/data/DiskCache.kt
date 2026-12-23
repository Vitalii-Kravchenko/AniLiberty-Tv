package com.anilibertytv.box.core.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.anilibertytv.shared.api.ApiJson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Ответ сервера на диске: JSON и время сохранения. */
@Entity(tableName = "responses")
data class CachedResponse(
    @PrimaryKey val key: String,
    val json: String,
    val savedAt: Long,
)

@Dao
interface CacheDao {
    @Query("SELECT * FROM responses WHERE `key` = :key")
    suspend fun get(key: String): CachedResponse?

    @Upsert
    suspend fun put(r: CachedResponse)

    @Query("DELETE FROM responses WHERE savedAt < :before")
    suspend fun deleteOlder(before: Long)

    /** Оставляет [keep] самых свежих записей с префиксом (релизы копятся по мере просмотра). */
    @Query(
        "DELETE FROM responses WHERE `key` LIKE :prefix || '%' AND `key` NOT IN " +
            "(SELECT `key` FROM responses WHERE `key` LIKE :prefix || '%' ORDER BY savedAt DESC LIMIT :keep)",
    )
    suspend fun trim(prefix: String, keep: Int)

    @Query("DELETE FROM responses WHERE `key` LIKE :prefix || '%'")
    suspend fun removePrefix(prefix: String)

    @Query("DELETE FROM responses WHERE `key` NOT IN (:keep)")
    suspend fun clearExcept(keep: List<String>)
}

@Database(entities = [CachedResponse::class], version = 1, exportSchema = false)
abstract class CacheDatabase : RoomDatabase() {
    abstract fun cache(): CacheDao
}

/** Значение из кеша и когда оно сохранено. */
data class Cached<T>(val value: T, val savedAt: Long) {
    fun fresh(ttlMs: Long, now: Long = System.currentTimeMillis()): Boolean = now - savedAt in 0 until ttlMs
}

/**
 * Кеш ответов сервера на диске (§6.4): экран открывается из него сразу, свежие данные из сети
 * подменяют его тихо, а без сети остаётся сохранённое. Лежит в папке кеша приложения: система
 * может его очистить, а «Память и кэш → Картинки и данные» показывает и чистит его вместе
 * с картинками. Ошибка кеша никогда не ломает экран — тогда работаем как без него.
 */
@Singleton
class DiskCache @Inject constructor(@ApplicationContext private val context: Context) {
    private val dir = File(context.cacheDir, "api")

    private val db: CacheDatabase by lazy {
        dir.mkdirs()
        Room.databaseBuilder(context, CacheDatabase::class.java, File(dir, "cache.db").path)
            .fallbackToDestructiveMigration(true)
            .build()
    }

    suspend fun <T> read(key: String, serializer: KSerializer<T>): Cached<T>? = io {
        db.cache().get(key)?.let { Cached(ApiJson.decodeFromString(serializer, it.json), it.savedAt) }
    }

    suspend fun <T> write(key: String, serializer: KSerializer<T>, value: T, now: Long = System.currentTimeMillis()) {
        io { db.cache().put(CachedResponse(key, ApiJson.encodeToString(serializer, value), now)) }
    }

    /** Старше [maxAgeMs] — удалить; релизов оставить не больше [KEEP_RELEASES]. */
    suspend fun cleanup(maxAgeMs: Long = MAX_AGE_MS, now: Long = System.currentTimeMillis()) {
        io {
            db.cache().deleteOlder(now - maxAgeMs)
            db.cache().trim(RELEASE_PREFIX, KEEP_RELEASES)
            db.cache().trim(PLAYER_PREFIX, KEEP_RELEASES)
        }
    }

    /** Убрать все записи с префиксом (например, «Моё» после выхода из аккаунта). */
    suspend fun remove(prefix: String) {
        io { db.cache().removePrefix(prefix) }
    }

    /**
     * Очистить всё, кроме страниц аниме [keep] (id и адреса): у них есть скачанные серии, а без страницы
     * серию с диска без интернета не открыть.
     */
    suspend fun clear(keep: List<String> = emptyList()) {
        io { db.cache().clearExcept(keep.flatMap { listOf(RELEASE_PREFIX + it, PLAYER_PREFIX + it) }) }
    }

    /** Размер на диске (для «Памяти и кэша»). */
    fun bytes(): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private suspend fun <R> io(block: suspend () -> R): R? = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val RELEASE_PREFIX = "release:"
        /** Аниме, каким его в последний раз открыл плеер: серия с диска запускается без сети (§5.5). */
        const val PLAYER_PREFIX = "player:"
        /** Первые страницы вкладок «Моё»: личные, стираются при выходе из аккаунта. */
        const val MY_PREFIX = "my:"
        const val KEEP_RELEASES = 60
        const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000

        /** Сроки свежести из §6.4. */
        const val HOME_TTL_MS = 10L * 60 * 1000
        const val RELEASE_TTL_MS = 30L * 60 * 1000
        const val SCHEDULE_TTL_MS = 60L * 60 * 1000
        const val REFS_TTL_MS = 7L * 24 * 60 * 60 * 1000
    }
}
