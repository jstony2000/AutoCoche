package com.jstony.autocoche

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "autocoche_prefs"
        private const val KEY_DEVICE_MAC = "device_mac"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_WIFI_SSID = "wifi_ssid"
        private const val KEY_WIFI_PASS = "wifi_pass"
        private const val KEY_DELAY_SECONDS = "delay_seconds"
        private const val KEY_AUTO_PLAY = "auto_play"
        private const val KEY_PLAYLIST_URL = "playlist_url"

        private const val AMAZON_MUSIC_PKG = "com.amazon.mp3"
        private const val REQ_PERMISSIONS = 1001
        private val DELAY_OPTIONS = intArrayOf(4, 6, 8, 12, 15)
        private val UUID_HFP: UUID = UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb")
        private val UUID_A2DP_SINK: UUID = UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb")
    }

    private lateinit var pillBluetooth: TextView
    private lateinit var pillWifi: TextView
    private lateinit var btnBigConnect: LinearLayout
    private lateinit var tvBigIcon: TextView
    private lateinit var tvBigLabel: TextView
    private lateinit var tvBigSub: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnCancel: Button
    private lateinit var tvSelectedDevice: TextView
    private lateinit var btnPickDevice: Button
    private lateinit var btnPickWifi: Button
    private lateinit var etWifiSsid: EditText
    private lateinit var etWifiPass: EditText
    private lateinit var btnDelayCycle: Button
    private lateinit var switchAutoPlay: SwitchCompat
    private lateinit var etPlaylistUrl: EditText

    private var flowJob: Job? = null
    private var pendingActionAfterPerms: (() -> Unit)? = null

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshHardwarePills()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        pillBluetooth = findViewById(R.id.pillBluetooth)
        pillWifi = findViewById(R.id.pillWifi)
        btnBigConnect = findViewById(R.id.btnBigConnect)
        tvBigIcon = findViewById(R.id.tvBigIcon)
        tvBigLabel = findViewById(R.id.tvBigLabel)
        tvBigSub = findViewById(R.id.tvBigSub)
        tvStatus = findViewById(R.id.tvStatus)
        btnCancel = findViewById(R.id.btnCancel)
        tvSelectedDevice = findViewById(R.id.tvSelectedDevice)
        btnPickDevice = findViewById(R.id.btnPickDevice)
        btnPickWifi = findViewById(R.id.btnPickWifi)
        etWifiSsid = findViewById(R.id.etWifiSsid)
        etWifiPass = findViewById(R.id.etWifiPass)
        btnDelayCycle = findViewById(R.id.btnDelayCycle)
        switchAutoPlay = findViewById(R.id.switchAutoPlay)
        etPlaylistUrl = findViewById(R.id.etPlaylistUrl)

        loadSavedSettings()
        setupListeners()
        refreshHardwarePills()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(this, stateReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        refreshHardwarePills()
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
        }
    }

    private fun loadSavedSettings() {
        val savedName = prefs.getString(KEY_DEVICE_NAME, null)
        val savedMac = prefs.getString(KEY_DEVICE_MAC, null)
        tvSelectedDevice.text = if (!savedName.isNullOrBlank() && !savedMac.isNullOrBlank()) {
            "$savedName"
        } else {
            "Sin elegir (pulsa Elegir)"
        }

        val delaySec = prefs.getInt(KEY_DELAY_SECONDS, 8)
        btnDelayCycle.text = "$delaySec seg"
        switchAutoPlay.isChecked = prefs.getBoolean(KEY_AUTO_PLAY, true)
        etWifiSsid.setText(prefs.getString(KEY_WIFI_SSID, "") ?: "")
        etWifiPass.setText(prefs.getString(KEY_WIFI_PASS, "66668888") ?: "66668888")
        etPlaylistUrl.setText(prefs.getString(KEY_PLAYLIST_URL, "") ?: "")
    }

    private fun setupListeners() {
        btnBigConnect.setOnClickListener {
            if (flowJob?.isActive == true) return@setOnClickListener
            ensurePermissionsAndRun {
                val mac = prefs.getString(KEY_DEVICE_MAC, null)
                if (mac.isNullOrBlank()) {
                    tvStatus.text = "Primero elige el dispositivo Bluetooth de tu coche."
                    showPairedDevicesPicker(startAfterPick = true)
                } else {
                    startFullCarSequence()
                }
            }
        }

        btnCancel.setOnClickListener {
            flowJob?.cancel()
            resetBigButton("Secuencia cancelada.")
        }

        btnPickDevice.setOnClickListener {
            ensurePermissionsAndRun {
                showPairedDevicesPicker(startAfterPick = false)
            }
        }

        btnPickWifi.setOnClickListener {
            ensurePermissionsAndRun {
                showWifiNetworksPicker()
            }
        }

        etWifiSsid.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                prefs.edit().putString(KEY_WIFI_SSID, s?.toString()?.trim() ?: "").apply()
            }
        })

        etWifiPass.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                prefs.edit().putString(KEY_WIFI_PASS, s?.toString() ?: "").apply()
            }
        })

        btnDelayCycle.setOnClickListener {
            val current = prefs.getInt(KEY_DELAY_SECONDS, 8)
            val idx = DELAY_OPTIONS.indexOf(current)
            val next = DELAY_OPTIONS[(idx + 1) % DELAY_OPTIONS.size]
            prefs.edit().putInt(KEY_DELAY_SECONDS, next).apply()
            btnDelayCycle.text = "$next seg"
        }

        switchAutoPlay.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_AUTO_PLAY, isChecked).apply()
        }

        etPlaylistUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                prefs.edit().putString(KEY_PLAYLIST_URL, s?.toString()?.trim() ?: "").apply()
            }
        })
    }

    private fun getBluetoothAdapter(): BluetoothAdapter? {
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return btManager?.adapter
    }

    private fun getWifiManager(): WifiManager {
        return applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    }

    private fun refreshHardwarePills() {
        val btOn = try {
            getBluetoothAdapter()?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }
        val wifiOn = try {
            getWifiManager().isWifiEnabled
        } catch (_: Exception) {
            false
        }

        pillBluetooth.text = if (btOn) "BT: ON" else "BT: OFF"
        pillBluetooth.setTextColor(
            ContextCompat.getColor(this, if (btOn) R.color.accent_green else R.color.text_muted)
        )

        pillWifi.text = if (wifiOn) "Wi-Fi: ON" else "Wi-Fi: OFF"
        pillWifi.setTextColor(
            ContextCompat.getColor(this, if (wifiOn) R.color.accent_green else R.color.text_muted)
        )
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
            list.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        list.add(Manifest.permission.ACCESS_FINE_LOCATION)
        return list.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }.toTypedArray()
    }

    private fun ensurePermissionsAndRun(action: () -> Unit) {
        val missing = requiredPermissions()
        if (missing.isEmpty()) {
            action()
        } else {
            pendingActionAfterPerms = action
            ActivityCompat.requestPermissions(this, missing, REQ_PERMISSIONS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS) {
            val action = pendingActionAfterPerms
            pendingActionAfterPerms = null
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                action?.invoke()
            } else {
                Toast.makeText(
                    this,
                    "Necesito permisos de Bluetooth y Dispositivos cercanos para conectar el coche.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun showPairedDevicesPicker(startAfterPick: Boolean) {
        val btAdapter = getBluetoothAdapter()
        if (btAdapter == null) {
            Toast.makeText(this, "Este teléfono no soporta Bluetooth", Toast.LENGTH_SHORT).show()
            return
        }

        if (!btAdapter.isEnabled) {
            val enabledDirectly = try {
                btAdapter.enable()
            } catch (_: Exception) {
                false
            }
            if (!enabledDirectly) {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                Toast.makeText(this, "Activa Bluetooth y vuelve a pulsar Elegir", Toast.LENGTH_SHORT).show()
                return
            }
            lifecycleScope.launch {
                repeat(16) {
                    if (btAdapter.isEnabled) return@repeat
                    delay(250)
                }
                refreshHardwarePills()
                openBondedDevicesDialog(btAdapter, startAfterPick)
            }
            return
        }

        openBondedDevicesDialog(btAdapter, startAfterPick)
    }

    @SuppressLint("MissingPermission")
    private fun openBondedDevicesDialog(btAdapter: BluetoothAdapter, startAfterPick: Boolean) {
        val devices = try {
            btAdapter.bondedDevices?.sortedBy { (it.name ?: it.address).lowercase() } ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }

        if (devices.isEmpty()) {
            Toast.makeText(
                this,
                "No hay dispositivos Bluetooth emparejados. Empareja primero el aparato del coche en Ajustes.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val labels = devices.map { d ->
            val name = d.name ?: "Sin nombre"
            "$name\n${d.address}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Elige el aparato de tu coche")
            .setItems(labels) { _, which ->
                val chosen = devices[which]
                val name = chosen.name ?: chosen.address
                prefs.edit()
                    .putString(KEY_DEVICE_MAC, chosen.address)
                    .putString(KEY_DEVICE_NAME, name)
                    .apply()
                tvSelectedDevice.text = name
                tvStatus.text = "Guardado: $name"
                if (startAfterPick) {
                    startFullCarSequence()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun startFullCarSequence() {
        val targetMac = prefs.getString(KEY_DEVICE_MAC, null) ?: return
        val targetName = prefs.getString(KEY_DEVICE_NAME, targetMac) ?: targetMac
        val wifiSsid = prefs.getString(KEY_WIFI_SSID, "")?.trim() ?: ""
        val wifiPass = prefs.getString(KEY_WIFI_PASS, "66668888") ?: "66668888"
        val delaySec = prefs.getInt(KEY_DELAY_SECONDS, 8)
        val autoPlay = prefs.getBoolean(KEY_AUTO_PLAY, true)
        val playlistUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim() ?: ""

        flowJob?.cancel()
        flowJob = lifecycleScope.launch {
            try {
                setRunningUi("1/4", "Activando\nBT + Wi-Fi", "Encendiendo Bluetooth y Wi-Fi...")

                // 1. Encender Wi-Fi
                val wifiManager = getWifiManager()
                if (!wifiManager.isWifiEnabled) {
                    val wifiOk = try {
                        wifiManager.setWifiEnabled(true)
                    } catch (_: Exception) {
                        false
                    }
                    if (!wifiOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        tvStatus.text = "Android pidió confirmación para Wi-Fi. Actívalo en el panel."
                        startActivity(Intent(Settings.Panel.ACTION_WIFI))
                    } else {
                        repeat(14) {
                            if (wifiManager.isWifiEnabled) return@repeat
                            delay(250)
                        }
                    }
                }

                // 2. Encender Bluetooth
                val btAdapter = getBluetoothAdapter()
                if (btAdapter == null) {
                    resetBigButton("No se encontró adaptador Bluetooth.")
                    return@launch
                }
                if (!btAdapter.isEnabled) {
                    val btOk = try {
                        btAdapter.enable()
                    } catch (_: Exception) {
                        false
                    }
                    if (!btOk) {
                        startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    }
                    // Esperar hasta 5 segundos a que Bluetooth encienda
                    repeat(20) {
                        if (btAdapter.isEnabled) return@repeat
                        delay(250)
                    }
                }
                refreshHardwarePills()

                if (!btAdapter.isEnabled) {
                    resetBigButton("Bluetooth sigue apagado. Actívalo y vuelve a pulsar.")
                    return@launch
                }

                // 3. Conectar al aparato Bluetooth concreto del coche y (si se configuró) a su red Wi-Fi
                val connectDesc = if (wifiSsid.isNotBlank()) {
                    "Conectando BT ($targetName) y Wi-Fi ($wifiSsid)..."
                } else {
                    "Conectando con $targetName..."
                }
                setRunningUi("2/4", "Conectando\ncoche...", connectDesc)

                if (wifiSsid.isNotBlank() && wifiManager.isWifiEnabled) {
                    connectToCarWifi(wifiManager, wifiSsid, wifiPass)
                }

                val device = btAdapter.bondedDevices?.firstOrNull {
                    it.address.equals(targetMac, ignoreCase = true)
                }

                if (device == null) {
                    resetBigButton("No encuentro '$targetName' en tus dispositivos emparejados.")
                    return@launch
                }

                triggerCarBluetoothConnection(btAdapter, device)

                // 4. Esperar a que el adaptador levante Android Auto (Wi-Fi Direct)
                for (sec in delaySec downTo 1) {
                    tvBigIcon.text = "⏳"
                    tvBigLabel.text = "${sec}s"
                    tvBigSub.text = "Esperando Android Auto..."
                    tvStatus.text = "3/4 Conectado a $targetName · Abriendo Amazon Music en ${sec}s..."
                    delay(1000)
                }

                // 5. Abrir Amazon Music y pulsar Play
                setRunningUi("🎵", "Abriendo\nAmazon Music", "4/4 Iniciando Amazon Music...")
                val launched = launchAmazonMusic(playlistUrl)
                if (!launched) {
                    resetBigButton("No se encontró Amazon Music instalada en el móvil.")
                    return@launch
                }

                if (autoPlay) {
                    delay(2500)
                    sendMediaPlay()
                    delay(1400)
                    val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    if (!audioManager.isMusicActive) {
                        sendMediaPlay()
                    }
                }

                resetBigButton("✅ ¡Listo! Conectado a $targetName y Amazon Music en marcha.")
            } catch (_: CancellationException) {
                resetBigButton("Secuencia cancelada.")
            } catch (e: Exception) {
                resetBigButton("Error: ${e.localizedMessage ?: "desconocido"}")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun triggerCarBluetoothConnection(
        btAdapter: BluetoothAdapter,
        device: BluetoothDevice
    ) {
        // Solicitar conexión en perfiles HFP (Manos libres) y A2DP (Audio),
        // que son los que despiertan a los adaptadores inalámbricos de Android Auto.
        connectProfile(btAdapter, BluetoothProfile.HEADSET, device)
        connectProfile(btAdapter, BluetoothProfile.A2DP, device)

        // Pequeño intento RFCOMM en hilo IO con límite de tiempo para no bloquear si el perfil ya conectó
        withTimeoutOrNull(3500L) {
            withContext(Dispatchers.IO) {
                for (uuid in listOf(UUID_HFP, UUID_A2DP_SINK)) {
                    var socket: android.bluetooth.BluetoothSocket? = null
                    try {
                        btAdapter.cancelDiscovery()
                        socket = device.createInsecureRfcommSocketToServiceRecord(uuid)
                        socket.connect()
                        delay(300)
                        break
                    } catch (_: Exception) {
                        // Normal si el perfil HFP/A2DP ya tomó la conexión automáticamente
                    } finally {
                        try {
                            socket?.close()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }

    private fun connectProfile(
        btAdapter: BluetoothAdapter,
        profile: Int,
        device: BluetoothDevice
    ) {
        try {
            btAdapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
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
                            // Algunas ROM bloquean el método interno; el fallback RFCOMM cubre ese caso
                        } finally {
                            lifecycleScope.launch {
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

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun showWifiNetworksPicker() {
        val wifiManager = getWifiManager()
        if (!wifiManager.isWifiEnabled) {
            try {
                wifiManager.setWifiEnabled(true)
            } catch (_: Exception) {
            }
            Toast.makeText(this, "Activando Wi-Fi... pulsa Buscar Wi-Fi de nuevo en 2s", Toast.LENGTH_SHORT).show()
            refreshHardwarePills()
            return
        }

        try {
            wifiManager.startScan()
        } catch (_: Exception) {
        }

        val ssids = try {
            wifiManager.scanResults
                .mapNotNull { it.SSID?.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .sortedWith(
                    compareByDescending<String> {
                        val lower = it.lowercase()
                        lower.contains("car") || lower.contains("auto") || lower.contains("smeg")
                    }.thenBy { it.lowercase() }
                )
        } catch (_: SecurityException) {
            emptyList()
        }

        if (ssids.isEmpty()) {
            Toast.makeText(
                this,
                "No se detectaron redes Wi-Fi cercanas. Puedes escribir 'car-WiFi-...' a mano en la casilla.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Elige la red Wi-Fi del aparato")
            .setItems(ssids.toTypedArray()) { _, which ->
                val chosen = ssids[which]
                etWifiSsid.setText(chosen)
                prefs.edit().putString(KEY_WIFI_SSID, chosen).apply()
                tvStatus.text = "Red Wi-Fi guardada: $chosen"
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun connectToCarWifi(wifiManager: WifiManager, ssid: String, password: String) {
        val quotedSsid = "\"$ssid\""
        try {
            val currentSsid = wifiManager.connectionInfo?.ssid
            if (currentSsid == quotedSsid || currentSsid == ssid) return
        } catch (_: Exception) {
        }

        // 1. Conexión directa a nivel sistema (compatible con targetSdk 28)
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

        // 2. Sugerencia de red para Android 10+ (refuerzo para reconexión automática del sistema)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val builder = WifiNetworkSuggestion.Builder().setSsid(ssid)
                if (password.isNotBlank()) {
                    builder.setWpa2Passphrase(password)
                }
                val suggestion = builder.build()
                wifiManager.removeNetworkSuggestions(listOf(suggestion))
                wifiManager.addNetworkSuggestions(listOf(suggestion))
            } catch (_: Exception) {
            }
        }
    }

    private fun launchAmazonMusic(playlistUrl: String): Boolean {
        if (playlistUrl.isNotBlank()) {
            try {
                val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse(playlistUrl)).apply {
                    setPackage(AMAZON_MUSIC_PKG)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(uriIntent)
                return true
            } catch (_: Exception) {
                try {
                    val genericIntent = Intent(Intent.ACTION_VIEW, Uri.parse(playlistUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(genericIntent)
                    return true
                } catch (_: Exception) {
                }
            }
        }

        val launchIntent = packageManager.getLaunchIntentForPackage(AMAZON_MUSIC_PKG)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
            return true
        }
        return false
    }

    private fun sendMediaPlay() {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0)
            audioManager.dispatchMediaKeyEvent(down)
            audioManager.dispatchMediaKeyEvent(up)
        } catch (_: Exception) {
        }
    }

    private fun setRunningUi(icon: String, label: String, status: String) {
        btnBigConnect.setBackgroundResource(R.drawable.bg_big_button_running)
        tvBigIcon.text = icon
        tvBigLabel.text = label
        tvBigSub.text = "En curso..."
        tvStatus.text = status
        btnCancel.visibility = View.VISIBLE
    }

    private fun resetBigButton(finalStatus: String) {
        btnBigConnect.setBackgroundResource(R.drawable.bg_big_button)
        tvBigIcon.text = "🚗"
        tvBigLabel.text = "CONECTAR\nCOCHE"
        tvBigSub.text = "Toca para arrancar todo"
        tvStatus.text = finalStatus
        btnCancel.visibility = View.GONE
        refreshHardwarePills()
    }
}
