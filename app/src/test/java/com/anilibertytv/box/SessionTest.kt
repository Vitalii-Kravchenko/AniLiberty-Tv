package com.anilibertytv.box

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.Session
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class SessionTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val client = createHttpClient(
        MockEngine { respond("{}", headers = headersOf(HttpHeaders.ContentType, "application/json")) }, "test",
    )

    /**
     * «Вошли» приходит, когда сессия уже это показывает. Иначе избранное и синхронизация смотрели на
     * сессию, видели там «ещё не знаем» и молча не загружались — до перезапуска.
     */
    @Test fun signedInComesAfterSessionIsKnown() = runBlocking(Dispatchers.Default) {
        val store = AccountStore(context, PlainCipher)
        store.setToken("t")
        val early = (1..300).map {
            async {
                val tokens = TokenHolder(store)
                val repo = SessionRepository(tokens, store, AccountApi(client, MirrorManager(listOf("https://aniliberty.top")), tokens))
                withTimeout(20_000) { repo.onSignedIn.map { repo.session.value.isUser }.first() }
            }
        }.count { !it.await() }
        assertEquals("сколько раз из 300 «вошли» пришло раньше сессии", 0, early)
    }

    /**
     * Вошедший зритель ни на миг не «гость»: по этому признаку стираются очередь неотправленного
     * прогресса и сохранённые страницы «Моё».
     */
    @Test fun signedInUserIsNeverGuest() = runBlocking(Dispatchers.Default) {
        val store = AccountStore(context, PlainCipher)
        store.setToken("t")
        val guests = (1..2_000).map {
            async {
                val tokens = TokenHolder(store)
                val repo = SessionRepository(tokens, store, AccountApi(client, MirrorManager(listOf("https://aniliberty.top")), tokens))
                withTimeout(40_000) { repo.session.first { it !is Session.Unknown } is Session.Guest }
            }
        }.count { it.await() }
        assertEquals("сколько раз из 2000 показали «гость»", 0, guests)
    }

    /**
     * Сессию закрыли на сайте, пока телевизор был выключен: выясняется это сразу при запуске, экрана ещё
     * нет. «Сессия закончилась» его дожидается, и второй раз не показывается.
     */
    @Test fun closedSessionIsToldToTheLateScreen() = runBlocking(Dispatchers.Default) {
        val closed = createHttpClient(
            MockEngine { respond("""{"message":"This action is unauthorized."}""", HttpStatusCode.Forbidden, headersOf(HttpHeaders.ContentType, "application/json")) }, "test",
        )
        val store = AccountStore(context, PlainCipher)
        store.setToken("t")
        try {
            val tokens = TokenHolder(store)
            val repo = SessionRepository(tokens, store, AccountApi(closed, MirrorManager(listOf("https://aniliberty.top")), tokens))
            withTimeout(20_000) { repo.session.first { it is Session.Guest } }
            withTimeout(5_000) { repo.expired.first() }
            assertNull(withTimeoutOrNull(300) { repo.expired.first() })
        } finally {
            store.setToken(null)
        }
    }
}
