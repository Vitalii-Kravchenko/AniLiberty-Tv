package com.anilibertytv.box

import android.app.Application
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.tvhome.ChannelPublisher
import com.anilibertytv.box.core.tvhome.ContinueArt
import com.anilibertytv.box.core.tvhome.WatchNextPublisher
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Главный экран ТВ в памяти: каналы и карточки, как их хранит система. */
class FakeTvProvider : ContentProvider() {
    val rows = LinkedHashMap<Long, Pair<String, ContentValues>>()
    private var last = 0L

    private fun table(uri: Uri) = uri.pathSegments.first()
    @Synchronized fun of(table: String) = rows.filterValues { it.first == table }.mapValues { it.value.second }

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null

    @Synchronized override fun insert(uri: Uri, values: ContentValues?): Uri {
        val id = ++last
        rows[id] = table(uri) to ContentValues(values).apply { put("_id", id); if (!containsKey("browsable")) put("browsable", 1) }
        return ContentUris.withAppendedId(uri.buildUpon().clearQuery().build(), id)
    }

    @Synchronized override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor {
        val columns = projection ?: arrayOf("_id")
        val channel = uri.getQueryParameter("channel")
        val id = uri.lastPathSegment?.toLongOrNull()
        return MatrixCursor(columns).apply {
            of(table(uri)).filter { (k, v) -> (id == null || id == k) && (channel == null || v.getAsString("channel_id") == channel) }
                .values.forEach { v -> addRow(columns.map { v.get(it) }) }
        }
    }

    @Synchronized override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
        rows[ContentUris.parseId(uri)]?.second?.putAll(values) ?: return 0
        return 1
    }

    @Synchronized override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int =
        if (rows.remove(ContentUris.parseId(uri)) != null) 1 else 0

    /** Логотип канала. */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(File(context!!.cacheDir, "logo"), ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE)
}

/** Канал AniLiberty на главном экране ТВ: сколько бы обновлений ни шло сразу, канал один. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class TvChannelTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()
    private lateinit var tv: FakeTvProvider

    private val client = createHttpClient(
        MockEngine {
            delay(50) // пока сеть отвечает, второе обновление уже идёт
            respond("""[{"id":1,"alias":"one","name":{"main":"Первое"}},{"id":2,"alias":"two","name":{"main":"Второе"}}]""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        },
        "test",
    )

    private val channel by lazy {
        val mirrors = MirrorManager(listOf("https://aniliberty.top"))
        val store = AccountStore(context, PlainCipher)
        val tokens = TokenHolder(store)
        val account = AccountApi(client, mirrors, tokens)
        val session = SessionRepository(tokens, store, account)
        val progress = ProgressRepository(db.timecodes(), viewers = session.viewer)
        val prefs = UiPrefs(context)
        ChannelPublisher(
            context, AniLibertyApi(client, mirrors), session, LibraryRepository(account, session, DiskCache(context)), progress, prefs,
            ContinueArt(context), WatchNextPublisher(context, progress, prefs),
        )
    }

    @Before fun tvHome() {
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        tv = Robolectric.setupContentProvider(FakeTvProvider::class.java, "android.media.tv")
    }

    @After fun close() = db.close()

    @Test fun simultaneousUpdatesMakeOneChannel() = runBlocking {
        assertTrue(channel.supported)
        List(3) { async(Dispatchers.IO) { channel.sync() } }.awaitAll()
        assertEquals("каналов", 1, tv.of("channel").size)
        assertEquals("карточки", listOf("Первое", "Второе"), tv.of("preview_program").values.map { it.getAsString("title") })
    }

    /** Второй канал, оставшийся от прошлых версий, убирается. */
    @Test fun duplicateChannelIsRemoved() = runBlocking {
        channel.sync()
        val copy = ContentValues(tv.of("channel").values.single())
        tv.insert(Uri.parse("content://android.media.tv/channel"), copy)
        channel.sync()
        assertEquals(1, tv.of("channel").size)
    }
}
