package com.anilibertytv.box

import android.app.Application
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.account.AccountStore
import com.anilibertytv.box.core.account.SessionRepository
import com.anilibertytv.box.core.account.SyncRepository
import com.anilibertytv.box.core.account.TokenHolder
import com.anilibertytv.box.core.database.ProgressDatabase
import com.anilibertytv.box.core.database.ProgressRepository
import com.anilibertytv.box.feature.account.AccountEdit
import com.anilibertytv.box.feature.account.AccountSettingsViewModel
import com.anilibertytv.shared.account.AccountApi
import com.anilibertytv.shared.api.AniLibertyApi
import com.anilibertytv.shared.api.createHttpClient
import com.anilibertytv.shared.mirror.MirrorManager
import io.ktor.client.engine.mock.MockEngine
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

/** Форму закрыли раньше, чем ответил сервер. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class AccountFormTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java).allowMainThreadQueries().build()
    private val answer = CompletableDeferred<Unit>()
    @Volatile private var asked = false
    @Volatile private var failed = false

    private val vm by lazy {
        val client = createHttpClient(MockEngine {
            // остальное (профиль) — просто без сети
            if (it.method == HttpMethod.Get) throw IOException("нет сети")
            asked = true; answer.await(); failed = true; throw IOException("нет сети")
        }, "test")
        val mirrors = MirrorManager(listOf("https://aniliberty.top"))
        val store = AccountStore(context, PlainCipher)
        runBlocking { store.setToken("t") }
        val tokens = TokenHolder(store)
        val account = AccountApi(client, mirrors, tokens)
        val session = SessionRepository(tokens, store, account)
        val api = AniLibertyApi(client, mirrors)
        AccountSettingsViewModel(session, account, SyncRepository(context, ProgressRepository(db.timecodes(), viewers = session.viewer), db.pending(), account, api, session))
    }

    @After fun close() = db.close()

    private fun until(what: String, block: () -> Boolean) {
        val end = System.nanoTime() + 8_000_000_000
        while (!block()) {
            if (System.nanoTime() > end) throw AssertionError("не дождались: $what")
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10)
        }
    }

    private fun sendNickname() {
        until("вход") { vm.state.value.isUser }
        vm.openForm(AccountEdit.Nickname)
        vm.setText("Animeshnik")
        vm.submit()
        until("запрос") { asked }
    }

    private fun answerWithError() {
        answer.complete(Unit)
        until("ошибка") { failed }
        repeat(30) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
    }

    @Test fun closedFormStaysClosed() {
        sendNickname()
        vm.closeForm()
        answerWithError()
        assertNull(vm.form.value)
    }

    @Test fun errorDoesNotGoToAnotherForm() {
        sendNickname()
        vm.closeForm()
        vm.openForm(AccountEdit.Password)
        answerWithError()
        assertEquals(AccountEdit.Password, vm.form.value?.kind)
        assertNull(vm.form.value?.error)
    }

    @Test fun openFormShowsError() {
        sendNickname()
        assertTrue(vm.form.value!!.busy)
        answerWithError()
        until("ошибка на форме") { vm.form.value?.error != null }
        assertEquals(false, vm.form.value?.busy)
    }
}
