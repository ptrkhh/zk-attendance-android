package io.github.ptrkhh.zkattendance.net

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import java.net.Inet4Address

/** Android 17 asks for this permission at run time before an app reaches a device on the local network. */
const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

/** True below Android 17, where there is nothing to ask. */
fun localNetworkGranted(context: Context): Boolean =
    Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED

/**
 * (address, prefix length) of the phone on its active Wi-Fi or Ethernet network, else null. Only the active network is
 * looked at, because the scan's sockets leave on the default network.
 */
fun currentIpv4(context: Context): Pair<String, Int>? {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val network = cm.activeNetwork ?: return null
    val caps = cm.getNetworkCapabilities(network) ?: return null
    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
    val link = cm.getLinkProperties(network)?.linkAddresses?.firstOrNull { it.address is Inet4Address } ?: return null
    return link.address.hostAddress?.let { it to link.prefixLength }
}
