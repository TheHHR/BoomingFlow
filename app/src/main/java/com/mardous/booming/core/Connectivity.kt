package com.mardous.booming.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.getSystemService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether there is a network, and when it comes back. Not whether the internet answers: the system asks
 * Google for that, which is not reached from everywhere.
 */
object Connectivity {

    private val _online = MutableStateFlow(true)
    val online = _online.asStateFlow()

    val isOnline: Boolean get() = _online.value

    fun start(context: Context) {
        val manager = context.getSystemService<ConnectivityManager>() ?: return
        _online.value = manager.getNetworkCapabilities(manager.activeNetwork).hasInternet
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                _online.value = networkCapabilities.hasInternet
            }

            override fun onLost(network: Network) {
                _online.value = false
            }
        })
    }

    private val NetworkCapabilities?.hasInternet: Boolean
        get() = this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
}
