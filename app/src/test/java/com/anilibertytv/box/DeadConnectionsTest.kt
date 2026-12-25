package com.anilibertytv.box

import com.anilibertytv.box.core.network.DeadConnections
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Интернет пропал и вернулся (жалоба с приставки): старое соединение молчит, но не закрыто. Серия грузилась
 * бесконечно, пока приложение не остановили совсем.
 */
class DeadConnectionsTest {
    private val web = MockWebServer().apply {
        protocols = listOf(Protocol.H2_PRIOR_KNOWLEDGE)
        dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse(body = "ok") }
        start()
    }

    /** Между клиентом и сервером: [lose] — байты прежних соединений пропадают, сокеты открыты. */
    private inner class Wire {
        val server = ServerSocket(0)
        val accepted = AtomicInteger()
        private val live = ConcurrentHashMap.newKeySet<Socket>()
        private val dead = ConcurrentHashMap.newKeySet<Socket>()

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val c = runCatching { server.accept() }.getOrNull() ?: break
                    accepted.incrementAndGet(); live += c
                    val s = Socket("127.0.0.1", web.port)
                    pipe(c, s, c); pipe(s, c, c)
                }
            }
        }

        private fun pipe(from: Socket, to: Socket, client: Socket) = thread(isDaemon = true) {
            val buf = ByteArray(65_536)
            runCatching {
                while (true) {
                    val n = from.getInputStream().read(buf)
                    if (n < 0) break
                    if (client !in dead) { to.getOutputStream().write(buf, 0, n); to.getOutputStream().flush() }
                }
            }
            if (client !in dead) { runCatching { from.close() }; runCatching { to.close() } }
        }

        fun lose() { dead += live }
    }

    private val wire = Wire()
    private val timer = Executors.newSingleThreadScheduledExecutor()
    private var time = 0L

    private fun client(dead: DeadConnections?) = OkHttpClient.Builder().protocols(listOf(Protocol.H2_PRIOR_KNOWLEDGE))
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS)
        .apply { if (dead != null) { connectionPool(dead.pool); eventListenerFactory(dead) } }.build()

    /** [leaveMs] — человек ушёл из плеера, не дождавшись; часы приложения за это время ушли на 5 с. */
    private fun get(c: OkHttpClient, leaveMs: Long? = null): String {
        val call = c.newCall(Request.Builder().url("http://127.0.0.1:${wire.server.localPort}/v").build())
        if (leaveMs != null) timer.schedule({ time += 5_000; call.cancel() }, leaveMs, TimeUnit.MILLISECONDS)
        return try { call.execute().use { it.body.string() } } catch (e: IOException) { "сбой" }.also { Thread.sleep(400) }
    }

    @After fun close() { timer.shutdownNow(); wire.server.close(); web.close() }

    @Test fun leavingBeforeTimeoutDropsSilentConnection() {
        val c = client(DeadConnections(ConnectionPool(), now = { time }))
        assertEquals("ok", get(c))
        wire.lose()
        assertEquals("сбой", get(c, leaveMs = 300))
        assertEquals("ok", get(c, leaveMs = 1_500))
        assertEquals(2, wire.accepted.get())
    }

    /** Без этого соединение не менялось, сколько ни пробуй: так и было на приставке. */
    @Test fun okHttpAloneKeepsIt() {
        val c = client(null)
        assertEquals("ok", get(c))
        wire.lose()
        repeat(4) { assertEquals("сбой", get(c, leaveMs = 300)) }
        assertEquals(1, wire.accepted.get())
    }

    @Test fun timeoutDropsIt() {
        val c = client(DeadConnections(ConnectionPool(), now = { time }))
        assertEquals("ok", get(c))
        wire.lose()
        assertEquals("сбой", get(c))
        assertEquals("ok", get(c))
    }

    /** Сеть вернулась: первая же попытка — по новому соединению. */
    @Test fun networkChangeDropsIdle() {
        val dead = DeadConnections(ConnectionPool(), now = { time })
        val c = client(dead)
        assertEquals("ok", get(c))
        wire.lose(); dead.drop(); Thread.sleep(500)
        assertEquals("ok", get(c))
    }

    /** Обычные запросы соединение не меняют. */
    @Test fun healthyConnectionIsKept() {
        val c = client(DeadConnections(ConnectionPool(), now = { time }))
        repeat(5) { assertEquals("ok", get(c)) }
        assertEquals(1, wire.accepted.get())
        assertTrue(c.connectionPool.connectionCount() == 1)
    }
}
