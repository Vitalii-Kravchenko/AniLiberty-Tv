package com.anilibertytv.box.core.network

import java.net.SocketTimeoutException
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import okhttp3.Call
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.Response
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Мёртвые соединения. Интернет пропал и вернулся — открытое раньше соединение с сервером может остаться
 * «живым» только на вид: ответа по нему не будет. OkHttp замечает это лишь по таймауту (20 с), а если
 * человек ушёл из плеера раньше, не замечает вовсе — следующая серия снова ждёт ответа по нему же, и
 * видео не грузилось до полной остановки приложения.
 *
 * Поэтому соединения закрываем сами: когда сеть пропала или вернулась и когда запрос молчал
 * [SILENT_MS] и так и не удался. Закрываются только свободные; новое откроется за доли секунды.
 */
class DeadConnections(
    val pool: ConnectionPool,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val worker: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "dead-connections").apply { isDaemon = true } },
) : EventListener.Factory {

    /** Запрос, который ещё занимает соединение, освободит его через миг после сбоя. */
    fun drop() {
        worker.schedule({ pool.evictAll() }, SETTLE_MS, TimeUnit.MILLISECONDS)
    }

    override fun create(call: Call): EventListener = object : EventListener() {
        @Volatile private var heard = now()
        /** Запрос ушёл по соединению, которое уже открылось: молчит именно оно. */
        @Volatile private var connected = false
        /** Ответ пошёл: оборвали его — обычная перемотка или уход из плеера, соединение живое. */
        @Volatile private var answered = false

        override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) { heard = now() }
        override fun connectionAcquired(call: Call, connection: Connection) { connected = true; answered = false; heard = now() }
        override fun responseHeadersEnd(call: Call, response: Response) { answered = true }
        override fun canceled(call: Call) = look(timeout = false)
        override fun callFailed(call: Call, ioe: IOException) = look(timeout = ioe is SocketTimeoutException)

        private fun look(timeout: Boolean) {
            if (connected && (timeout || !answered && now() - heard >= SILENT_MS)) drop()
        }
    }

    /** Сеть пропала, сменилась или снова даёт интернет. */
    fun watch(context: Context) {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var last: Network? = null
                private var works = false
                override fun onAvailable(network: Network) { if (network != last) drop(); last = network }
                override fun onLost(network: Network) { works = false; drop() }
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val ok = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    if (ok != works) drop()
                    works = ok
                }
            })
        }
    }

    companion object {
        const val SILENT_MS = 3_000L
        private const val SETTLE_MS = 200L
    }
}
