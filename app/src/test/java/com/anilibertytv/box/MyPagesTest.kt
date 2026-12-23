package com.anilibertytv.box

import android.app.Application
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.LibraryRepository
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.feature.my.MyViewModel
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Страницы «Моё»: подгружаются после входа отсюда же и не пропадают с экрана, когда список перечитывают. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class MyPagesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = AccountStore(context, PlainCipher)
    private val disk = DiskCache(context)
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()

    @Volatile private var ids = (1..90).toList()

    private val client = createHttpClient(
        MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/favorites/ids") -> respond(ids.toString(), HttpStatusCode.OK, json)
                path.endsWith("/favorites/releases") -> {
                    val page = req.url.parameters["page"]!!.toInt()
                    val data = ids.drop((page - 1) * 30).take(30).joinToString(",") { """{"id":$it,"alias":"a$it"}""" }
                    respond("""{"data":[$data],"meta":{"pagination":{"total":${ids.size},"current_page":$page,"total_pages":${(ids.size + 29) / 30}}}}""", HttpStatusCode.OK, json)
                }
                path.endsWith("/me/favorites") -> { ids = listOf(1000) + ids; respond("{}", HttpStatusCode.OK, json) }
                else -> respond("[]", HttpStatusCode.OK, json)
            }
        },
        "test",
    )
    private val mirrors = MirrorManager(listOf("https://aniliberty.top"))
    private lateinit var session: SessionRepository
    private lateinit var library: LibraryRepository
    private val vm by lazy {
        val tokens = TokenHolder(store)
        val account = AccountApi(client, mirrors, tokens)
        session = SessionRepository(tokens, store, account)
        library = LibraryRepository(account, session, disk)
        val progress = ProgressRepository(db.timecodes())
        MyViewModel(
            SavedStateHandle(), account, library,
            SyncRepository(context, progress, db.pending(), account, AniLibertyApi(client, mirrors), session), progress, session, disk,
        )
    }
    private val shown get() = vm.page.value.releases.items.map { it.release.id }

    @Before fun guest() = runBlocking { disk.clear(); store.setToken(null); Unit }
    @After fun close() = db.close()

    private fun until(what: String, block: () -> Boolean) {
        val end = System.currentTimeMillis() + 8_000
        while (!block()) {
            if (System.currentTimeMillis() > end) throw AssertionError("не дождались: $what; на экране ${shown.size}, ${vm.signedIn.value}")
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10)
        }
    }

    private fun signIn() {
        until("гость") { vm.signedIn.value == false }
        vm.viewModelScope.launch { session.signIn("t") }
        until("первая страница") { shown.size == 30 && !vm.page.value.releases.loading }
        // избранное загрузилось после входа — список тихо перечитан
        until("покой") { library.version.value > 0 && !vm.page.value.releases.loading }
    }

    /** Гость открыл «Моё», вошёл оттуда и вернулся: экран тот же, список листается до конца. */
    @Test fun nextPagesLoadAfterLogin() {
        signIn()
        vm.loadMore()
        until("вторая страница") { shown.size == 60 }
    }

    /** ♥ поставили на другом экране: новое появляется, а список не пустеет и не обрывается. */
    @Test fun listStaysWhileItIsReread() {
        signIn()
        vm.loadMore()
        until("вторая страница") { shown.size == 60 && !vm.page.value.releases.loading }
        val sizes = mutableListOf<Int>()
        vm.viewModelScope.launch(Dispatchers.Main.immediate) { vm.page.collect { sizes += it.releases.items.size } }
        library.launch { toggleFavorite(1000) }
        until("новое в списке") { shown.firstOrNull() == 1000 }
        assertTrue("список пропадал или обрывался: $sizes", sizes.min() >= 60)
    }
}
