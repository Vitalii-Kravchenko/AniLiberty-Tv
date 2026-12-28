package com.anilibertytv.box.feature.seasonal

import android.content.Context
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.datastore.SeasonChoice
import com.anilibertytv.box.core.datastore.UiPrefs
import com.anilibertytv.box.core.datastore.appPrefs
import com.anilibertytv.box.core.datastore.save
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** «Сезонное оформление» и «Время года» хранятся и читаются; незнакомое значение не роняет настройки. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SeasonPrefsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Хранилище одно на процесс: следующий тест начинает с чистого. */
    @After fun clean() = runBlocking { context.appPrefs.save { it.clear() } }

    /** Обновились с 0.9.x: настройки есть, а про оформление ещё не рассказывали. Ответ — раз и навсегда. */
    @Test fun askedOnce() = runBlocking {
        val prefs = UiPrefs(context)
        assertFalse("первый запуск", prefs.seasonAsked())
        prefs.setOverscanAsked(); prefs.countLaunch(); prefs.setAutoNext(false)
        assertFalse("обновление с 0.9.x", prefs.seasonAsked())
        prefs.answerSeason(keep = false)
        assertTrue(prefs.seasonAsked()); assertFalse("«Выключить»", prefs.ui.first().seasonal)
        prefs.answerSeason(keep = true)
        assertTrue(prefs.seasonAsked()); assertTrue("«Оставить»", prefs.ui.first().seasonal)
    }

    @Test fun savedAndRead() = runBlocking {
        val prefs = UiPrefs(context)
        prefs.ui.first().let { assertTrue(it.seasonal); assertEquals(SeasonChoice.Calendar, it.season) }
        for (c in SeasonChoice.entries) { prefs.setSeason(c); assertEquals(c, prefs.ui.first().season) }
        prefs.setSeasonal(false)
        prefs.ui.first().let { assertFalse(it.seasonal); assertEquals("выбор не забыт", SeasonChoice.Autumn, it.season) }
        prefs.setSeasonal(true)
        // из будущей версии приложения
        context.appPrefs.save { it[stringPreferencesKey("ui_season")] = "Halloween" }
        prefs.ui.first().let { assertTrue(it.seasonal); assertEquals(SeasonChoice.Calendar, it.season) }
    }
}
