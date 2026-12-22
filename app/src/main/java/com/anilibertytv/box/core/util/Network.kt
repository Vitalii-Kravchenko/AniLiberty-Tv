package com.anilibertytv.box.core.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce

/** Есть ли сейчас сеть с интернетом (Wi-Fi выключен — нет). Состояние неизвестно — считаем, что есть. */
fun isOnline(context: Context): Boolean {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

/**
 * Сеть вернулась: появилась новая (Wi-Fi включили) или за прежней снова есть интернет (роутер
 * ожил). Сеть, которая уже работает к началу подписки, не в счёт. Секунда — чтобы поднялся DNS.
 */
@OptIn(FlowPreview::class)
fun networkBack(context: Context): Flow<Unit> = callbackFlow {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        private var network: Network? = cm?.activeNetwork
        private var works = network?.let { checked(cm?.getNetworkCapabilities(it)) } ?: false

        override fun onAvailable(network: Network) {
            if (network != this.network) trySend(Unit)
            this.network = network
        }

        override fun onLost(network: Network) {
            if (network == this.network) this.network = null
            works = false
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val now = checked(capabilities)
            if (now && !works) trySend(Unit)
            works = now
        }

        private fun checked(c: NetworkCapabilities?) = c?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
    val registered = cm != null && runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess
    awaitClose { if (registered) runCatching { cm.unregisterNetworkCallback(callback) } }
}.debounce(NETWORK_SETTLE_MS)

private const val NETWORK_SETTLE_MS = 1_000L
