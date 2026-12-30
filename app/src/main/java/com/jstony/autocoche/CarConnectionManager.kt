package com.jstony.autocoche

import android.Manifest
import android.annotation.SuppressLint
import android.app.UiModeManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

class CarConnectionManager(private val context: Context) {

    companion object {
        private val UUID_HFP: UUID = UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb")
        private val UUID_A2DP_SINK: UUID = UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb")
    }

    @Volatile
    var currentCallbackWifiSsid: String? = null

    @Volatile
    var isWifiTransportConnected: Boolean = false

    fun getBluetoothAdapter(): BluetoothAdapter? {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return btManager?.adapter
    }

    fun getWifiManager(): WifiManager {
        return context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    }

    fun getConnectivityManager(): ConnectivityManager {
        return context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    fun isLocationEnabled(): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return try {
            LocationManagerCompat.isLocationEnabled(lm)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Consulta en vivo si el teléfono está conectado por cable USB o en modo Android Auto por cable,
     * combinando el sticky broadcast de batería, `USB_STATE` y `UiModeManager` (sin permisos extra).
     */
    fun getUsbConnectionState(): UsbConnectionState {
        val batteryIntent = try {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
            null
        }
        val batteryPlugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0

        val usbIntent = try {
            context.registerReceiver(null, IntentFilter(UsbCableDetector.ACTION_USB_STATE))
        } catch (_: Exception) {
            null
        }
        val usbConnected = usbIntent?.getBooleanExtra(UsbCableDetector.EXTRA_USB_CONNECTED, false) == true
        val usbConfigured = usbIntent?.getBooleanExtra(UsbCableDetector.EXTRA_USB_CONFIGURED, false) == true
        val usbAccessory = usbIntent?.getBooleanExtra(UsbCableDetector.EXTRA_USB_ACCESSORY, false) == true

        val uiModeType = try {
            val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            uiModeManager?.currentModeType ?: Configuration.UI_MODE_TYPE_NORMAL
        } catch (_: Exception) {
            Configuration.UI_MODE_TYPE_NORMAL
        }

        return UsbCableDetector.evaluate(
            batteryPlugged = batteryPlugged,
            usbStateConnected = usbConnected,
            usbStateConfigured = usbConfigured,
            usbStateAccessory = usbAccessory,
            uiModeType = uiModeType
        )
    }

    fun cleanSsid(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val unquoted = raw.trim().removePrefix("\"").removeSuffix("\"").trim()
        if (unquoted.isBlank() ||
            unquoted.equals("<unknown ssid>", ignoreCase = true) ||
            unquoted.equals("0x", ignoreCase = true)
        ) {
            return null
        }
        return unquoted
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun hasLiveWifiTransport(): Boolean {
        return try {
            val cm = getConnectivityManager()
            cm.allNetworks.any { network ->
                cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun isWifiTransportActive(wifiManager: WifiManager = getWifiManager()): Boolean {
        if (!wifiManager.isWifiEnabled) return false
        if (hasLiveWifiTransport()) return true
        return try {
            val info = wifiManager.connectionInfo
            info != null && info.networkId != -1
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Detecta si el teléfono está conectado a una red Wi-Fi local sin acceso a internet
     * (patrón característico de los adaptadores inalámbricos de Android Auto / CarPlay
     * como CAR-xxxx, donde Android mantiene los datos móviles 5G/4G para internet).
     * Funciona incluso con la Ubicación (GPS) apagada.
     */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun isConnectedToLocalCarLikeWifi(wifiManager: WifiManager = getWifiManager()): Boolean {
        if (!wifiManager.isWifiEnabled) return false
        return try {
            val cm = getConnectivityManager()
            val wifiNetworks = cm.allNetworks.mapNotNull { network ->
                val caps = cm.getNetworkCapabilities(network)
                if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) caps else null
            }
            if (wifiNetworks.isEmpty()) return false
            wifiNetworks.any { caps ->
                !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun getCurrentWifiSsid(wifiManager: WifiManager = getWifiManager()): String? {
        if (!wifiManager.isWifiEnabled || !hasLiveWifiTransport()) {
            isWifiTransportConnected = false
            currentCallbackWifiSsid = null
            if (!wifiManager.isWifiEnabled) return null
        }
        val fromCallback = if (isWifiTransportConnected) currentCallbackWifiSsid else null
        val fromManager = try {
            cleanSsid(wifiManager.connectionInfo?.ssid)
        } catch (_: Exception) {
            null
        }
        return fromCallback ?: fromManager
    }

    fun isConnectedToTargetWifi(wifiManager: WifiManager, targetSsid: String): Boolean {
        if (!wifiManager.isWifiEnabled || targetSsid.isBlank()) return false
        val current = getCurrentWifiSsid(wifiManager) ?: return false
        return current.equals(targetSsid.trim(), ignoreCase = true)
    }

    @SuppressLint("MissingPermission")
    fun areAudioBluetoothProfilesDisconnected(btAdapter: BluetoothAdapter): Boolean {
        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasBtPerm || !btAdapter.isEnabled) return true
        return try {
            val a2dpState = btAdapter.getProfileConnectionState(BluetoothProfile.A2DP)
            val headsetState = btAdapter.getProfileConnectionState(BluetoothProfile.HEADSET)
            a2dpState == BluetoothProfile.STATE_DISCONNECTED &&
                headsetState == BluetoothProfile.STATE_DISCONNECTED
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun findConnectedBluetoothVehicle(
        btAdapter: BluetoothAdapter,
        profileManager: VehicleProfileManager
    ): Pair<VehicleId, String>? {
        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasBtPerm || !btAdapter.isEnabled) return null
        if (areAudioBluetoothProfilesDisconnected(btAdapter)) return null

        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            val matched = findVehicleOnProfile(btAdapter, profile, profileManager)
            if (matched != null) return matched
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private suspend fun findVehicleOnProfile(
        btAdapter: BluetoothAdapter,
        profile: Int,
        profileManager: VehicleProfileManager
    ): Pair<VehicleId, String>? {
        val deferred = CompletableDeferred<Pair<VehicleId, String>?>()
        val registered = try {
            btAdapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(prof: Int, proxy: BluetoothProfile?) {
                    val found = try {
                        var result: Pair<VehicleId, String>? = null
                        val devices = proxy?.connectedDevices.orEmpty()
                        for (dev in devices) {
                            val matched = profileManager.matchByBluetooth(dev.address, dev.name)
                            if (matched != null) {
                                val label = dev.name?.takeIf { it.isNotBlank() } ?: dev.address
                                result = matched to label
                                break
                            }
                        }
                        result
                    } catch (_: Exception) {
                        null
                    } finally {
                        if (proxy != null) {
                            try {
                                btAdapter.closeProfileProxy(prof, proxy)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    if (!deferred.isCompleted) deferred.complete(found)
                }

                override fun onServiceDisconnected(prof: Int) {
                    if (!deferred.isCompleted) deferred.complete(null)
                }
            }, profile)
        } catch (_: Exception) {
            false
        }
        if (!registered) return null
        return withTimeoutOrNull(1500L) { deferred.await() }
    }

    @SuppressLint("MissingPermission")
    suspend fun isDeviceBluetoothConnected(btAdapter: BluetoothAdapter, targetMac: String): Boolean {
        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasBtPerm || !btAdapter.isEnabled || targetMac.isBlank()) return false

        for (profile in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            val connected = checkProfileConnected(btAdapter, profile, targetMac)
            if (connected) return true
        }
        return false
    }

    @SuppressLint("MissingPermission")
    private suspend fun checkProfileConnected(
        btAdapter: BluetoothAdapter,
        profile: Int,
        targetMac: String
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val registered = try {
            btAdapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(prof: Int, proxy: BluetoothProfile?) {
                    val found = try {
                        proxy?.connectedDevices?.any {
                            it.address.equals(targetMac, ignoreCase = true)
                        } == true
                    } catch (_: Exception) {
                        false
                    } finally {
                        if (proxy != null) {
                            try {
                                btAdapter.closeProfileProxy(prof, proxy)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    if (!deferred.isCompleted) deferred.complete(found)
                }

                override fun onServiceDisconnected(prof: Int) {
                    if (!deferred.isCompleted) deferred.complete(false)
                }
            }, profile)
        } catch (_: Exception) {
            false
        }
        if (!registered) return false
        return withTimeoutOrNull(1200L) { deferred.await() } == true
    }

    @SuppressLint("MissingPermission")
    suspend fun triggerCarBluetoothConnection(
        btAdapter: BluetoothAdapter,
        device: BluetoothDevice,
        scope: CoroutineScope
    ): Boolean {
        if (isDeviceBluetoothConnected(btAdapter, device.address)) {
            return true
        }

        connectProfile(btAdapter, BluetoothProfile.HEADSET, device, scope)
        connectProfile(btAdapter, BluetoothProfile.A2DP, device, scope)

        withTimeoutOrNull(3500L) {
            withContext(Dispatchers.IO) {
                for (uuid in listOf(UUID_HFP, UUID_A2DP_SINK)) {
                    var socket: BluetoothSocket? = null
                    try {
                        btAdapter.cancelDiscovery()
                        socket = device.createInsecureRfcommSocketToServiceRecord(uuid)
                        socket.connect()
                        delay(300)
                        break
                    } catch (_: Exception) {
                    } finally {
                        try {
                            socket?.close()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

        repeat(6) {
            if (isDeviceBluetoothConnected(btAdapter, device.address)) return true
            delay(400)
        }
        return false
    }

    private fun connectProfile(
        btAdapter: BluetoothAdapter,
        profile: Int,
        device: BluetoothDevice,
        scope: CoroutineScope
    ) {
        try {
            btAdapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(prof: Int, proxy: BluetoothProfile?) {
                    if (proxy != null) {
                        try {
                            val connectMethod = proxy.javaClass.getMethod(
                                "connect",
                                BluetoothDevice::class.java
                            )
                            connectMethod.isAccessible = true
                            connectMethod.invoke(proxy, device)
                        } catch (_: Exception) {
                        } finally {
                            scope.launch {
                                delay(2500)
                                try {
                                    btAdapter.closeProfileProxy(prof, proxy)
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }

                override fun onServiceDisconnected(prof: Int) {}
            }, profile)
        } catch (_: Exception) {
        }
    }

    fun registerWifiSuggestion(wifiManager: WifiManager, ssid: String, password: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val builder = WifiNetworkSuggestion.Builder()
                .setSsid(ssid)
                .setPriority(100)
                .setIsAppInteractionRequired(false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setIsInitialAutojoinEnabled(true)
            }
            if (password.isNotBlank()) {
                builder.setWpa2Passphrase(password)
            }
            val suggestion = builder.build()
            wifiManager.removeNetworkSuggestions(listOf(suggestion))
            wifiManager.addNetworkSuggestions(listOf(suggestion))
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun tryLegacyWifiConnect(wifiManager: WifiManager, ssid: String, password: String) {
        val quotedSsid = "\"$ssid\""
        try {
            val existing = wifiManager.configuredNetworks?.firstOrNull {
                it.SSID == quotedSsid || it.SSID == ssid
            }
            val netId = if (existing != null) {
                existing.networkId
            } else {
                val conf = WifiConfiguration().apply {
                    SSID = quotedSsid
                    if (password.isNotBlank()) {
                        preSharedKey = "\"$password\""
                    } else {
                        allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                    }
                }
                wifiManager.addNetwork(conf)
            }
            if (netId != -1) {
                wifiManager.disconnect()
                wifiManager.enableNetwork(netId, true)
                wifiManager.reconnect()
            }
        } catch (_: Exception) {
        }
    }
}
