package com.muthukumar.augur.core.context

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.os.BatteryManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

internal fun Context.granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

/**
 * The connected Wi-Fi BSSID, from a `ConnectivityManager` callback with
 * `FLAG_INCLUDE_LOCATION_INFO` (`WifiManager.getConnectionInfo()` is deprecated since API 31).
 * Location is read only while home is visible (spec, onboarding step 3), so the callback is
 * registered only then ([HomeVisibility]): a callback left registered in the background makes the
 * system check Augur's location access on every Wi-Fi change, which the battery check counts as a
 * location request. Stopping forgets the BSSID, so a background sample never uses a stale one.
 */
@Singleton
class WifiTracker @Inject constructor(@ApplicationContext private val context: Context) {
    @Volatile var bssid: String? = null
        private set
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized fun start() {
        if (callback != null) return
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val cb = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                bssid = (caps.transportInfo as? WifiInfo)?.bssid?.takeUnless { it == REDACTED }?.lowercase()
            }
            override fun onLost(network: Network) { bssid = null }
        }
        cm.registerNetworkCallback(request, cb)
        callback = cb
    }

    @Synchronized fun stop() {
        val cb = callback ?: return
        runCatching { context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb) }
        callback = null
        bssid = null
    }

    private companion object { const val REDACTED = "02:00:00:00:00:00" }
}

/** Whether home is on screen (`HomeActivity` started). Location and Wi-Fi are read only then. */
@Singleton
class HomeVisibility @Inject constructor(private val wifi: WifiTracker) {
    @Volatile var visible: Boolean = false
        private set

    fun onStart() { visible = true; wifi.start() }
    fun onStop() { visible = false; wifi.stop() }
}

/** One-shot fused location; only called while home is visible (no background location). */
@Singleton
class LocationReader @Inject constructor(@ApplicationContext private val context: Context) {
    @SuppressLint("MissingPermission")
    suspend fun current(timeoutMs: Long = 3_000): Location? {
        if (!context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) return null
        val client = LocationServices.getFusedLocationProviderClient(context)
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val cts = CancellationTokenSource()
                client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
                    .addOnCompleteListener { task -> if (cont.isActive) cont.resume(if (task.isSuccessful) task.result else null) }
                cont.invokeOnCancellation { cts.cancel() }
            }
        }
    }
}

/** Headphones, charging and ringer: cheap synchronous reads. */
@Singleton
class DeviceSignals @Inject constructor(@ApplicationContext private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val battery = context.getSystemService(BatteryManager::class.java)

    fun headphones(): Boolean = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONE_TYPES }
    fun charging(): Boolean = battery.isCharging
    fun ringer(): Int = audio.ringerMode

    private companion object {
        // Wired, Bluetooth A2DP or BLE audio.
        val HEADPHONE_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST,
        )
    }
}
