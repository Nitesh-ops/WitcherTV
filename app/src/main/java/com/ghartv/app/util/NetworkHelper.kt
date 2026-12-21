package com.ghartv.app.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Reliable internet connectivity checker & monitor for Android TV and phones (API 21–34).
 * Handles both complete disconnects (no Wi-Fi/data) and "connected without internet" states.
 */
object NetworkHelper {

    fun isOnline(context: Context): Boolean {
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        return isNetworkOnline(cm)
    }

    @Suppress("DEPRECATION")
    private fun isNetworkOnline(cm: ConnectivityManager): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val active = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(active) ?: return false
                val hasTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                if (!hasTransport || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    return false
                }
                // On modern Android, NET_CAPABILITY_VALIDATED detects "Wi-Fi connected with no internet".
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            } else {
                val info = cm.activeNetworkInfo
                info != null && info.isConnected
            }
        } catch (_: Throwable) {
            false
        }
    }

    @Suppress("DEPRECATION")
    fun hasAnyTransport(context: Context): Boolean {
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val active = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(active) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                val info = cm.activeNetworkInfo
                info != null && info.isConnected
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Checks actual reachability so devices behind captive-check blocks aren't falsely flagged
     * offline, while Wi-Fi routers with no internet ARE detected accurately.
     */
    suspend fun checkInternetReachable(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!hasAnyTransport(context)) return@withContext false
        if (isOnline(context)) return@withContext true

        // Fallback quick TCP probe for TVs/ROMs where NET_CAPABILITY_VALIDATED lags or is blocked
        val probes = listOf(
            "1.1.1.1" to 443,
            "8.8.8.8" to 53
        )
        for ((host, port) in probes) {
            if (canConnect(host, port, 1800)) return@withContext true
        }
        false
    }

    private fun canConnect(host: String, port: Int, timeoutMs: Int): Boolean {
        var socket: Socket? = null
        return try {
            socket = Socket()
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        } catch (_: Throwable) {
            false
        } finally {
            try {
                socket?.close()
            } catch (_: Throwable) {
            }
        }
    }

    class Monitor(
        context: Context,
        private val onStateChanged: (isConnected: Boolean) -> Unit
    ) {
        private val appContext = context.applicationContext
        private val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        private val mainHandler = Handler(Looper.getMainLooper())
        private var callback: ConnectivityManager.NetworkCallback? = null
        private var lastReported: Boolean? = null

        private val checkRunnable = Runnable {
            dispatch(isOnline(appContext))
        }

        fun start() {
            val manager = cm ?: return
            if (callback != null) return

            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scheduleCheck(300L)
                }

                override fun onLost(network: Network) {
                    // Brief delay so Wi-Fi/cellular handoffs don't flicker the offline screen
                    scheduleCheck(700L)
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val ready = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        (Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                    if (ready) {
                        scheduleCheck(150L)
                    } else {
                        scheduleCheck(800L)
                    }
                }
            }
            callback = cb
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    manager.registerDefaultNetworkCallback(cb)
                } else {
                    val req = NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build()
                    manager.registerNetworkCallback(req, cb)
                }
            } catch (_: Throwable) {
                callback = null
            }
        }

        fun stop() {
            mainHandler.removeCallbacks(checkRunnable)
            val manager = cm ?: return
            val cb = callback ?: return
            try {
                manager.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {
            }
            callback = null
            lastReported = null
        }

        private fun scheduleCheck(delayMs: Long) {
            mainHandler.removeCallbacks(checkRunnable)
            mainHandler.postDelayed(checkRunnable, delayMs)
        }

        private fun dispatch(online: Boolean) {
            if (lastReported == online) return
            lastReported = online
            onStateChanged(online)
        }
    }
}
