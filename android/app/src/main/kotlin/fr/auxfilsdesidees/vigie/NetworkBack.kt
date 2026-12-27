package fr.auxfilsdesidees.vigie

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Each time the phone gets a network that reaches the Internet, as the system found it (validated): once for a network, the one it
 * has when the flow starts included. A phone that refuses to say leaves the reads to their own pace.
 */
internal fun networkBack(context: Context): Flow<Unit> = callbackFlow {
  val connectivity = context.getSystemService(ConnectivityManager::class.java)
  val callback =
    object : ConnectivityManager.NetworkCallback() {
      private var told: Network? = null

      override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        if (network == told || !networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return
        told = network
        trySend(Unit)
      }

      override fun onLost(network: Network) {
        if (network == told) told = null
      }
    }
  val asked = runCatching { connectivity?.registerDefaultNetworkCallback(callback) }.isSuccess
  awaitClose { if (asked) runCatching { connectivity?.unregisterNetworkCallback(callback) } }
}
