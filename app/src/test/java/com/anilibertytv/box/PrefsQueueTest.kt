package com.anilibertytv.box

import android.content.Context
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.anilibertytv.box.core.datastore.appPrefs
import com.anilibertytv.box.core.datastore.save
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

/**
 * DataStore пишет по одному и считает новое значение в потоке того, кто просил. Если этот поток
 * больше ничего не выполняет, за ним вставали все следующие записи: так сборка дважды висела, когда
 * прошлый тест попросил запись из главного потока и закончился.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PrefsQueueTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val key = intPreferencesKey("test_queue")

    /** Выполнил первое задание и замолчал. */
    private class Silent : CoroutineDispatcher() {
        private val seen = AtomicInteger(0)
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (seen.getAndIncrement() == 0) Dispatchers.Default.dispatch(context, block)
        }
    }

    @Test fun stuckCallerDoesNotBlockOthers() {
        val stuck = CoroutineScope(Silent())
        try {
            stuck.launch { context.appPrefs.save { it[key] = 1 } }
            Thread.sleep(500)
            runBlocking {
                withTimeout(10_000) {
                    context.appPrefs.save { it[key] = 2 }
                    assertEquals(2, context.appPrefs.data.first()[key])
                }
            }
        } finally {
            stuck.cancel()
        }
    }
}
