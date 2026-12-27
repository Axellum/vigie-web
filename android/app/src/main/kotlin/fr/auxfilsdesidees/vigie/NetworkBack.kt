package fr.auxfilsdesidees.vigie

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Each time the phone reaches the Internet again, as the system found it (a validated network): by another network, or by the same
 * once its line is back; the one it has when the flow starts included. A phone that does not say it (Android 7 may not, for a
 * network already validated) leaves the reads to their own pace.
 */
internal fun networkBack(context: Context): Flow<Unit> = callbackFlow {
  val connectivity = context.getSystemService(ConnectivityManager::class.java)
  val callback =
    object : ConnectivityManager.NetworkCallback() {
      private var told: Network? = null

      override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
        if (!networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
          // The Wi-Fi stays, its line is cut: the same network is told again once it reaches the Internet.
          if (network == told) told = null
        } else if (network != told) {
          told = network
          trySend(Unit)
        }
      }

      override fun onLost(network: Network) {
        if (network == told) told = null
      }
    }
  val asked = runCatching { connectivity?.registerDefaultNetworkCallback(callback) }.isSuccess
  awaitClose { if (asked) runCatching { connectivity?.unregisterNetworkCallback(callback) } }
}
