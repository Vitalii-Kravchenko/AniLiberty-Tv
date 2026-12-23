package com.anilibertytv.box

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.TokenCipher
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.ads.AdsRepository
import com.anilibertytv.box.core.data.DiskCache
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.core.diag.AppLog
import com.anilibertytv.box.feature.screensaver.ScreensaverRepository
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.account.ProfileDto
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import com.anilibertytv.shared.screensaver.SaverSource
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * Приложение было закрыто, и его подняли сразу делом: карточка серии на главном экране ТВ или
 * системная заставка. Токен ещё расшифровывается (на приставке — сотни миллисекунд), но вошедший
 * зритель уже не гость.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class ColdStartAccountTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()

    /** Keystore приставки отвечает не сразу. */
    private object SlowCipher : TokenCipher {
        override fun encrypt(plain: String) = plain
        override fun decrypt(stored: String) = stored.also { Thread.sleep(500) }
    }

    private fun page(id: Int) = """{"data":[{"id":$id,"alias":"a$id","name":{"main":"Аниме $id"},"poster":{"src":"/p$id.jpg"}}],"meta":{"pagination":{"total":1,"count":1,"per_page":12,"current_page":1,"total_pages":1}}}"""
    private val client = createHttpClient(
        MockEngine { req ->
            val path = req.url.encodedPath
            val body = when {
                "favorites/releases" in path -> page(1)
                "collections/releases" in path -> """{"data":[]}"""
                path.endsWith("/profile") -> return@MockEngine respondError(HttpStatusCode.ServiceUnavailable)
                "catalog" in path -> page(2)
                else -> "[]"
            }
            respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        },
        "test",
    )
    private val mirrors = MirrorManager(listOf("https://aniliberty.top"))
    private val api = AniLibertyApi(client, mirrors)
    private lateinit var account: AccountApi

    @Before fun signedInBefore() {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        runBlocking {
            DiskCache(context).clear()
            AccountStore(context, PlainCipher).apply {
                setToken("t")
                setProfile(ProfileDto(id = 1, nickname = "Animeshnik", isWithVideoAds = false, isWithVideoAdsAlways = false))
            }
        }
    }

    @After fun close() {
        db.close()
        // хранилище аккаунта общее для тестов одного процесса: следующему нужен гость
        runBlocking { AccountStore(context, PlainCipher).setToken(null) }
    }

    /** Новый процесс: сессия только начинает читаться с диска. */
    private fun session(): SessionRepository {
        val store = AccountStore(context, SlowCipher)
        val tokens = TokenHolder(store)
        account = AccountApi(client, mirrors, tokens)
        return SessionRepository(tokens, store, account)
    }

    /** Реклама в аккаунте выключена — серия с карточки главного экрана ТВ идёт без неё. */
    @Test fun adsOffInAccountStayOff() {
        val ads = AdsRepository(context, api, OkHttpClient(), session(), AppLog(context))
        assertEquals("реклама положена", false, runBlocking { ads.shouldWatch() })
    }

    /** Системная заставка показывает «Моё», а не список гостя. */
    @Test fun saverShowsMine() {
        val session = session()
        val saver = ScreensaverRepository(api, account, session, ProgressRepository(db.timecodes(), viewers = session.viewer), DiskCache(context), context)
        val items = runBlocking { saver.items(frames = false) }
        assertEquals(items.toString(), listOf(SaverSource.Favorite, SaverSource.Season), items.map { it.source })
    }
}
