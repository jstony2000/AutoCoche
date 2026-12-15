package com.jstony.autocoche

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "autocoche_prefs"
        private const val KEY_DEVICE_MAC = "device_mac"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_WIFI_SSID = "wifi_ssid"
        private const val KEY_WIFI_PASS = "wifi_pass"
        private const val KEY_WIFI_SAVED_SSID = "wifi_saved_ssid"
        private const val KEY_WIFI_SAVED_PASS = "wifi_saved_pass"
        private const val KEY_DELAY_SECONDS = "delay_seconds"
        private const val KEY_AUTO_PLAY = "auto_play"
        private const val KEY_PLAYLIST_URL = "playlist_url"

        private const val KEY_MUSIC_MODE = "music_mode" // "app" | "folder"
        private const val KEY_MUSIC_APP_PKG = "music_app_pkg"
        private const val KEY_MUSIC_APP_NAME = "music_app_name"
        private const val KEY_SAVED_APPS_JSON = "saved_music_apps_json"

        private const val KEY_FOLDER_URI = "folder_uri"
        private const val KEY_FOLDER_NAME = "folder_name"
        private const val KEY_SAVED_FOLDERS_JSON = "saved_folders_json"
        private const val KEY_SHUFFLE = "folder_shuffle"

        private const val MODE_APP = "app"
        private const val MODE_FOLDER = "folder"

        private const val DEFAULT_MUSIC_PKG = "com.amazon.mp3"
        private const val DEFAULT_MUSIC_NAME = "Amazon Music"
        private const val REQ_PERMISSIONS = 1001
        private val DELAY_OPTIONS = intArrayOf(4, 6, 8, 12, 15)
        private val UUID_HFP: UUID = UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb")
        private val UUID_A2DP_SINK: UUID = UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb")

        private val KNOWN_MUSIC_KEYWORDS = listOf(
            "music", "spotify", "amazon.mp3", "deezer", "tidal", "soundcloud",
            "vlc", "poweramp", "musicolet", "pulsar", "aimp", "audible",
            "ivoox", "podcast", "radio", "tunein", "pandora", "napster",
            "shazam", "apple.android.music", "youtube.music", "audiobook", "player"
        )
    }

    private data class SavedApp(val pkg: String, val name: String)
    private data class SavedFolder(val uri: String, val name: String)

    private lateinit var pillBluetooth: TextView
    private lateinit var pillWifi: TextView
    private lateinit var btnBigConnect: LinearLayout
    private lateinit var tvBigIcon: TextView
    private lateinit var tvBigLabel: TextView
    private lateinit var tvBigSub: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnCancel: Button

    // Mini reproductor local
    private lateinit var cardLocalPlayer: LinearLayout
    private lateinit var tvPlayerFolder: TextView
    private lateinit var tvPlayerTrack: TextView
    private lateinit var btnPlayerPrev: Button
    private lateinit var btnPlayerToggle: Button
    private lateinit var btnPlayerNext: Button
    private lateinit var btnPlayerShuffle: Button
    private lateinit var btnPlayerStop: Button

    // Fuente de música
    private lateinit var containerQuickMusicSources: LinearLayout
    private lateinit var panelMusicApp: LinearLayout
    private lateinit var panelMusicFolder: LinearLayout
    private lateinit var btnPickMusicApp: Button
    private lateinit var switchAutoPlay: SwitchCompat
    private lateinit var etPlaylistUrl: EditText
    private lateinit var btnPickFolder: Button
    private lateinit var switchShuffle: SwitchCompat
    private lateinit var btnPlayFolderNow: Button

    // Conexión coche
    private lateinit var tvSelectedDevice: TextView
    private lateinit var btnPickDevice: Button
    private lateinit var btnPickWifi: Button
    private lateinit var btnSaveWifiSystem: Button
    private lateinit var tvWifiSavedStatus: TextView
    private lateinit var etWifiSsid: EditText
    private lateinit var etWifiPass: EditText
    private lateinit var btnDelayCycle: Button

    // Actualizaciones, copia de seguridad y versión
    private lateinit var tvUpdateStatus: TextView
    private lateinit var btnCheckUpdate: Button
    private lateinit var btnExportConfig: Button
    private lateinit var btnImportConfig: Button
    private lateinit var tvAppVersion: TextView

    private var availableUpdate: UpdateInfo? = null
    private var pendingUpdateApkFile: File? = null
    private var updateJob: Job? = null

    private var flowJob: Job? = null
    private var pendingActionAfterPerms: (() -> Unit)? = null

    @Volatile
    private var currentCallbackWifiSsid: String? = null

    @Volatile
    private var isWifiTransportConnected: Boolean = false

    private var wifiNetworkCallback: ConnectivityManager.NetworkCallback? = null

    private var pendingSaveWifiDeferred: CompletableDeferred<Boolean>? = null
    private var pendingSaveSsid: String = ""
    private var pendingSavePass: String = ""

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            val doc = DocumentFile.fromTreeUri(this, treeUri)
            val folderName = doc?.name?.takeIf { it.isNotBlank() }
                ?: treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
                ?: "Música descargada"
            selectAndSaveFolder(treeUri.toString(), folderName)
            setMusicMode(MODE_FOLDER)
            tvStatus.text = "Carpeta guardada: $folderName"
        }
    }

    private val exportConfigLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            exportSettingsToUri(uri)
        }
    }

    private val importConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importSettingsFromUri(uri)
        }
    }

    private val unknownSourcesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val apkFile = pendingUpdateApkFile
        if (apkFile != null && apkFile.exists() && canInstallUnknownApps()) {
            pendingUpdateApkFile = null
            launchApkInstaller(apkFile)
        } else if (apkFile != null) {
            tvUpdateStatus.text = "Activa 'Permitir desde esta fuente' para instalar la actualización."
            tvUpdateStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
        }
    }

    private val addWifiNetworkLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val saved = if (result.resultCode == Activity.RESULT_OK) {
            val codes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                result.data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)
            } else {
                null
            }
            if (codes.isNullOrEmpty()) {
                true
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                codes.any {
                    it == Settings.ADD_WIFI_RESULT_SUCCESS ||
                        it == Settings.ADD_WIFI_RESULT_ALREADY_EXISTS
                }
            } else {
                true
            }
        } else {
            false
        }

        if (saved && pendingSaveSsid.isNotBlank()) {
            markWifiSavedInSystem(pendingSaveSsid, pendingSavePass)
            tvStatus.text = "Red Wi-Fi '$pendingSaveSsid' guardada en Android ✓"
        }
        updateWifiSavedStatusUi()
        pendingSaveWifiDeferred?.complete(saved)
        pendingSaveWifiDeferred = null
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshHardwarePills()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        loadSavedSettings()
        setupListeners()
        observeLocalPlayer()
        registerWifiNetworkObserver()
        refreshHardwarePills()
        checkForAppUpdate(silent = true)
    }

    private fun bindViews() {
        pillBluetooth = findViewById(R.id.pillBluetooth)
        pillWifi = findViewById(R.id.pillWifi)
        btnBigConnect = findViewById(R.id.btnBigConnect)
        tvBigIcon = findViewById(R.id.tvBigIcon)
        tvBigLabel = findViewById(R.id.tvBigLabel)
        tvBigSub = findViewById(R.id.tvBigSub)
        tvStatus = findViewById(R.id.tvStatus)
        btnCancel = findViewById(R.id.btnCancel)

        cardLocalPlayer = findViewById(R.id.cardLocalPlayer)
        tvPlayerFolder = findViewById(R.id.tvPlayerFolder)
        tvPlayerTrack = findViewById(R.id.tvPlayerTrack)
        btnPlayerPrev = findViewById(R.id.btnPlayerPrev)
        btnPlayerToggle = findViewById(R.id.btnPlayerToggle)
        btnPlayerNext = findViewById(R.id.btnPlayerNext)
        btnPlayerShuffle = findViewById(R.id.btnPlayerShuffle)
        btnPlayerStop = findViewById(R.id.btnPlayerStop)

        containerQuickMusicSources = findViewById(R.id.containerQuickMusicSources)
        panelMusicApp = findViewById(R.id.panelMusicApp)
        panelMusicFolder = findViewById(R.id.panelMusicFolder)
        btnPickMusicApp = findViewById(R.id.btnPickMusicApp)
        switchAutoPlay = findViewById(R.id.switchAutoPlay)
        etPlaylistUrl = findViewById(R.id.etPlaylistUrl)
        btnPickFolder = findViewById(R.id.btnPickFolder)
        switchShuffle = findViewById(R.id.switchShuffle)
        btnPlayFolderNow = findViewById(R.id.btnPlayFolderNow)

        tvSelectedDevice = findViewById(R.id.tvSelectedDevice)
        btnPickDevice = findViewById(R.id.btnPickDevice)
        btnPickWifi = findViewById(R.id.btnPickWifi)
        btnSaveWifiSystem = findViewById(R.id.btnSaveWifiSystem)
        tvWifiSavedStatus = findViewById(R.id.tvWifiSavedStatus)
        etWifiSsid = findViewById(R.id.etWifiSsid)
        etWifiPass = findViewById(R.id.etWifiPass)
        btnDelayCycle = findViewById(R.id.btnDelayCycle)

        tvUpdateStatus = findViewById(R.id.tvUpdateStatus)
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate)
        btnExportConfig = findViewById(R.id.btnExportConfig)
        btnImportConfig = findViewById(R.id.btnImportConfig)
        tvAppVersion = findViewById(R.id.tvAppVersion)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            @Suppress("DEPRECATION")
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(this, stateReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        maybeAutoDetectCarWifi()
        refreshHardwarePills()
    }

    override fun onPause() {
        super.onPause()
        flushEditableFieldsSync()
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        unregisterWifiNetworkObserver()
        super.onDestroy()
    }

    private fun registerWifiNetworkObserver() {
        try {
            val cm = getConnectivityManager()
            val callback = createWifiNetworkCallback()
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            cm.registerNetworkCallback(request, callback)
            wifiNetworkCallback = callback
        } catch (_: Exception) {
        }
    }

    private fun unregisterWifiNetworkObserver() {
        val callback = wifiNetworkCallback ?: return
        wifiNetworkCallback = null
        try {
            getConnectivityManager().unregisterNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }

    private fun createWifiNetworkCallback(): ConnectivityManager.NetworkCallback {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onAvailable(network: Network) {
                    isWifiTransportConnected = true
                    runOnUiThread { refreshHardwarePills() }
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    isWifiTransportConnected =
                        networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    val wifiInfo = networkCapabilities.transportInfo as? WifiInfo
                    currentCallbackWifiSsid = cleanSsid(wifiInfo?.ssid)
                    runOnUiThread { refreshHardwarePills() }
                }

                override fun onLost(network: Network) {
                    isWifiTransportConnected = false
                    currentCallbackWifiSsid = null
                    runOnUiThread { refreshHardwarePills() }
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    isWifiTransportConnected = true
                    runOnUiThread { refreshHardwarePills() }
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    isWifiTransportConnected =
                        networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val wifiInfo = networkCapabilities.transportInfo as? WifiInfo
                        currentCallbackWifiSsid = cleanSsid(wifiInfo?.ssid)
                    }
                    runOnUiThread { refreshHardwarePills() }
                }

                override fun onLost(network: Network) {
                    isWifiTransportConnected = false
                    currentCallbackWifiSsid = null
                    runOnUiThread { refreshHardwarePills() }
                }
            }
        }
    }

    private fun observeLocalPlayer() {
        lifecycleScope.launch {
            MusicPlayerService.uiState.collect { st ->
                if (!st.errorMessage.isNullOrBlank()) {
                    tvStatus.text = st.errorMessage
                }
                if (st.isActive) {
                    cardLocalPlayer.visibility = View.VISIBLE
                    tvPlayerFolder.text = if (st.totalTracks > 0) {
                        "${st.folderName} · ${st.currentIndex + 1} / ${st.totalTracks}"
                    } else {
                        st.folderName
                    }
                    tvPlayerTrack.text = st.trackTitle
                    btnPlayerToggle.text = if (st.isPlaying) "⏸" else "▶"
                    btnPlayerShuffle.setTextColor(
                        ContextCompat.getColor(
                            this@MainActivity,
                            if (st.shuffle) R.color.accent_cyan else R.color.text_muted
                        )
                    )
                } else {
                    cardLocalPlayer.visibility = View.GONE
                }
            }
        }
    }

    private fun loadSavedSettings() {
        val savedName = prefs.getString(KEY_DEVICE_NAME, null)
        val savedMac = prefs.getString(KEY_DEVICE_MAC, null)
        tvSelectedDevice.text = if (!savedName.isNullOrBlank() && !savedMac.isNullOrBlank()) {
            savedName
        } else {
            "Sin elegir (pulsa Elegir)"
        }

        val delaySec = prefs.getInt(KEY_DELAY_SECONDS, 8)
        btnDelayCycle.text = "$delaySec seg"
        switchAutoPlay.isChecked = prefs.getBoolean(KEY_AUTO_PLAY, true)
        switchShuffle.isChecked = prefs.getBoolean(KEY_SHUFFLE, false)
        etWifiSsid.setText(prefs.getString(KEY_WIFI_SSID, "") ?: "")
        etWifiPass.setText(prefs.getString(KEY_WIFI_PASS, "66668888") ?: "66668888")
        etPlaylistUrl.setText(prefs.getString(KEY_PLAYLIST_URL, "") ?: "")
        updateWifiSavedStatusUi()

        val versionName = AppUpdater.getInstalledVersionName(this)
        val versionCode = AppUpdater.getInstalledVersionCode(this)
        tvAppVersion.text = "AutoCoche v$versionName (build $versionCode)"

        val mode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        applyMusicModeUi(mode)
    }

    private fun setMusicMode(mode: String) {
        prefs.edit().putString(KEY_MUSIC_MODE, mode).apply()
        applyMusicModeUi(mode)
    }

    private fun applyMusicModeUi(mode: String) {
        val isFolder = mode == MODE_FOLDER
        panelMusicApp.visibility = if (isFolder) View.GONE else View.VISIBLE
        panelMusicFolder.visibility = if (isFolder) View.VISIBLE else View.GONE

        renderQuickMusicButtons()
        updateBigButtonSubtitle()
    }

    private fun updateBigButtonSubtitle() {
        if (flowJob?.isActive == true) return
        val mode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        tvBigSub.text = if (mode == MODE_FOLDER) {
            val fName = prefs.getString(KEY_FOLDER_NAME, null)
            if (!fName.isNullOrBlank()) "📁 $fName" else "📁 Elige carpeta"
        } else {
            val aName = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
            "🎵 $aName"
        }
    }

    private fun setupListeners() {
        btnBigConnect.setOnClickListener {
            if (flowJob?.isActive == true) return@setOnClickListener
            ensurePermissionsAndRun {
                val mac = prefs.getString(KEY_DEVICE_MAC, null)
                val wifiSsid = getConfiguredWifiSsid()
                when {
                    mac.isNullOrBlank() -> {
                        tvStatus.text = "Primero elige el dispositivo Bluetooth de tu coche."
                        showPairedDevicesPicker(startAfterPick = true)
                    }
                    wifiSsid.isBlank() -> {
                        tvStatus.text = "Primero elige o escribe la red Wi-Fi concreta de tu coche."
                        showWifiNetworksPicker(startAfterPick = true)
                    }
                    else -> {
                        startFullCarSequence()
                    }
                }
            }
        }

        btnCancel.setOnClickListener {
            flowJob?.cancel()
            resetBigButton("Secuencia cancelada.")
        }

        // Añadir nueva app o nueva carpeta a los botones rápidos
        btnPickMusicApp.setOnClickListener { showInstalledAppsPicker() }
        btnPickFolder.setOnClickListener { folderPickerLauncher.launch(null) }

        btnPlayFolderNow.setOnClickListener {
            val uri = prefs.getString(KEY_FOLDER_URI, null)
            val name = prefs.getString(KEY_FOLDER_NAME, "Música local") ?: "Música local"
            if (uri.isNullOrBlank()) {
                Toast.makeText(this, "Elige primero una carpeta con música", Toast.LENGTH_SHORT).show()
                folderPickerLauncher.launch(null)
            } else {
                startLocalFolderPlayback(uri, name)
            }
        }

        // Controles del mini reproductor
        btnPlayerPrev.setOnClickListener { sendPlayerAction(MusicPlayerService.ACTION_PREV) }
        btnPlayerToggle.setOnClickListener { sendPlayerAction(MusicPlayerService.ACTION_TOGGLE) }
        btnPlayerNext.setOnClickListener { sendPlayerAction(MusicPlayerService.ACTION_NEXT) }
        btnPlayerShuffle.setOnClickListener {
            val next = !prefs.getBoolean(KEY_SHUFFLE, false)
            prefs.edit().putBoolean(KEY_SHUFFLE, next).apply()
            switchShuffle.isChecked = next
            sendPlayerAction(MusicPlayerService.ACTION_TOGGLE_SHUFFLE)
        }
        btnPlayerStop.setOnClickListener { sendPlayerAction(MusicPlayerService.ACTION_STOP) }

        // Conexión coche
        btnPickDevice.setOnClickListener {
            ensurePermissionsAndRun {
                showPairedDevicesPicker(startAfterPick = false)
            }
        }

        btnPickWifi.setOnClickListener {
            ensurePermissionsAndRun {
                showWifiNetworksPicker(startAfterPick = false)
            }
        }

        btnSaveWifiSystem.setOnClickListener {
            ensurePermissionsAndRun {
                val ssid = getConfiguredWifiSsid()
                val pass = getConfiguredWifiPass()
                if (ssid.isBlank()) {
                    Toast.makeText(
                        this,
                        "Primero escribe o busca el nombre de la red Wi-Fi del coche.",
                        Toast.LENGTH_SHORT
                    ).show()
                    etWifiSsid.requestFocus()
                    return@ensurePermissionsAndRun
                }
                prefs.edit()
                    .putString(KEY_WIFI_SSID, ssid)
                    .putString(KEY_WIFI_PASS, pass)
                    .commit()
                registerWifiSuggestion(getWifiManager(), ssid, pass)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val launched = launchSaveWifiToSystem(ssid, pass)
                    if (!launched) {
                        Toast.makeText(
                            this,
                            "No se pudo abrir el diálogo del sistema. Se usará sugerencia automática.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    tryLegacyWifiConnect(getWifiManager(), ssid, pass)
                    markWifiSavedInSystem(ssid, pass)
                    updateWifiSavedStatusUi()
                    tvStatus.text = "Red Wi-Fi '$ssid' guardada ✓"
                }
            }
        }

        etWifiSsid.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                prefs.edit().putString(KEY_WIFI_SSID, s?.toString()?.trim() ?: "").apply()
                updateWifiSavedStatusUi()
                refreshHardwarePills()
            }
        })

        etWifiPass.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                prefs.edit().putString(KEY_WIFI_PASS, s?.toString() ?: "").apply()
                updateWifiSavedStatusUi()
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

        switchShuffle.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_SHUFFLE, isChecked).apply()
        }

        etPlaylistUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                prefs.edit().putString(KEY_PLAYLIST_URL, s?.toString()?.trim() ?: "").apply()
            }
        })

        btnCheckUpdate.setOnClickListener {
            if (updateJob?.isActive == true) return@setOnClickListener
            val readyUpdate = availableUpdate
            if (readyUpdate != null) {
                downloadAndInstallUpdate(readyUpdate)
            } else {
                checkForAppUpdate(silent = false)
            }
        }

        btnExportConfig.setOnClickListener {
            flushEditableFieldsSync()
            exportConfigLauncher.launch("AutoCoche-ajustes.json")
        }

        btnImportConfig.setOnClickListener {
            importConfigLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
    }

    private fun canInstallUnknownApps(): Boolean {
        return try {
            packageManager.canRequestPackageInstalls()
        } catch (_: Exception) {
            true
        }
    }

    private fun checkForAppUpdate(silent: Boolean) {
        updateJob?.cancel()
        updateJob = lifecycleScope.launch {
            if (!silent) {
                btnCheckUpdate.isEnabled = false
                tvUpdateStatus.text = "Comprobando si hay una versión nueva..."
                tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            }

            when (val res = AppUpdater.checkForUpdate(this@MainActivity)) {
                is UpdateCheckResult.Available -> {
                    availableUpdate = res.info
                    val notesSuffix = if (res.info.notes.isNotBlank()) "\n${res.info.notes}" else ""
                    tvUpdateStatus.text = "✨ Nueva versión v${res.info.versionName} (build ${res.info.versionCode}) disponible.$notesSuffix"
                    tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
                    btnCheckUpdate.text = "Actualizar a v${res.info.versionName}"
                    btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(this@MainActivity, R.color.accent_green)
                    )
                    btnCheckUpdate.setTextColor(android.graphics.Color.parseColor("#052E16"))
                }
                is UpdateCheckResult.UpToDate -> {
                    availableUpdate = null
                    if (!silent) {
                        tvUpdateStatus.text = "✅ Tienes la última versión (v${res.currentVersionName}, build ${res.currentVersionCode})."
                        tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
                    }
                    resetUpdateButtonStyle()
                }
                is UpdateCheckResult.Error -> {
                    if (!silent) {
                        tvUpdateStatus.text = res.message
                        tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_amber))
                    }
                    resetUpdateButtonStyle()
                }
            }
            btnCheckUpdate.isEnabled = true
        }
    }

    private fun resetUpdateButtonStyle() {
        btnCheckUpdate.text = "Buscar actualización"
        btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(android.graphics.Color.parseColor("#1E293B"))
        btnCheckUpdate.setTextColor(android.graphics.Color.parseColor("#38BDF8"))
    }

    private fun downloadAndInstallUpdate(info: UpdateInfo) {
        updateJob?.cancel()
        updateJob = lifecycleScope.launch {
            btnCheckUpdate.isEnabled = false
            tvUpdateStatus.text = "Descargando AutoCoche v${info.versionName}... 0%"
            tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_cyan))

            val download = AppUpdater.downloadAndVerifyApk(this@MainActivity, info) { pct ->
                runOnUiThread {
                    tvUpdateStatus.text = "Descargando AutoCoche v${info.versionName}... $pct%"
                }
            }

            btnCheckUpdate.isEnabled = true
            when (download) {
                is UpdateDownloadResult.Error -> {
                    tvUpdateStatus.text = download.message
                    tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_red))
                }
                is UpdateDownloadResult.Ready -> {
                    flushEditableFieldsSync()
                    if (!download.signatureMatches) {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Firma diferente detectada")
                            .setMessage(
                                "La versión instalada usa una firma distinta a la oficial fija. " +
                                    "Exporta primero tu copia de seguridad, desinstala la versión anterior una sola vez e instala la nueva."
                            )
                            .setPositiveButton("Entendido", null)
                            .show()
                        tvUpdateStatus.text = "Firma distinta a la instalada: exporta copia y reinstala una vez."
                        tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_amber))
                        return@launch
                    }

                    if (!canInstallUnknownApps()) {
                        pendingUpdateApkFile = download.apkFile
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Permiso para instalar actualizaciones")
                            .setMessage(
                                "Activa 'Permitir desde esta fuente' para AutoCoche y vuelve atrás: la actualización se abrirá sola."
                            )
                            .setPositiveButton("Abrir permiso") { _, _ ->
                                try {
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:$packageName")
                                    )
                                    unknownSourcesLauncher.launch(intent)
                                } catch (_: Exception) {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "No se pudo abrir el ajuste de apps desconocidas.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                            .setNegativeButton("Cancelar", null)
                            .show()
                        return@launch
                    }

                    launchApkInstaller(download.apkFile)
                }
            }
        }
    }

    private fun launchApkInstaller(apkFile: File) {
        try {
            tvUpdateStatus.text = "Abriendo instalador de Android para actualizar..."
            tvUpdateStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            startActivity(AppUpdater.buildInstallIntent(this, apkFile))
        } catch (e: Exception) {
            tvUpdateStatus.text = "No se pudo abrir el instalador: ${e.localizedMessage ?: "error"}"
            tvUpdateStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
        }
    }

    private fun flushEditableFieldsSync() {
        try {
            val ssid = etWifiSsid.text?.toString()?.trim() ?: ""
            val pass = etWifiPass.text?.toString() ?: "66668888"
            val playlist = etPlaylistUrl.text?.toString()?.trim() ?: ""
            prefs.edit()
                .putString(KEY_WIFI_SSID, ssid)
                .putString(KEY_WIFI_PASS, pass)
                .putString(KEY_PLAYLIST_URL, playlist)
                .commit()
        } catch (_: Exception) {
        }
    }

    private fun maybeAutoDetectCarWifi() {
        if (getConfiguredWifiSsid().isNotBlank()) return
        val wifiManager = getWifiManager()
        val current = getCurrentWifiSsid(wifiManager) ?: return
        val lower = current.lowercase()
        val looksLikeCar = lower.contains("car") ||
            lower.contains("auto") ||
            lower.contains("smeg") ||
            lower.contains("carlink") ||
            lower.contains("box")
        if (looksLikeCar) {
            etWifiSsid.setText(current)
            prefs.edit().putString(KEY_WIFI_SSID, current).commit()
            updateWifiSavedStatusUi()
            tvStatus.text = "Red Wi-Fi del coche detectada automáticamente: $current"
        }
    }

    private fun exportSettingsToUri(uri: Uri) {
        try {
            val json = JSONObject().apply {
                put("version", 1)
                put(KEY_DEVICE_MAC, prefs.getString(KEY_DEVICE_MAC, "") ?: "")
                put(KEY_DEVICE_NAME, prefs.getString(KEY_DEVICE_NAME, "") ?: "")
                put(KEY_WIFI_SSID, getConfiguredWifiSsid())
                put(KEY_WIFI_PASS, getConfiguredWifiPass())
                put(KEY_DELAY_SECONDS, prefs.getInt(KEY_DELAY_SECONDS, 8))
                put(KEY_AUTO_PLAY, prefs.getBoolean(KEY_AUTO_PLAY, true))
                put(KEY_PLAYLIST_URL, prefs.getString(KEY_PLAYLIST_URL, "") ?: "")
                put(KEY_MUSIC_MODE, prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP)
                put(KEY_MUSIC_APP_PKG, prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG)
                put(KEY_MUSIC_APP_NAME, prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME)
                put(KEY_SAVED_APPS_JSON, prefs.getString(KEY_SAVED_APPS_JSON, "") ?: "")
                put(KEY_SHUFFLE, prefs.getBoolean(KEY_SHUFFLE, false))
            }
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toString(2).toByteArray(Charsets.UTF_8))
            }
            tvStatus.text = "✅ Copia de seguridad guardada."
            Toast.makeText(this, "Ajustes exportados correctamente.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo exportar: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importSettingsFromUri(uri: Uri) {
        try {
            val content = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: throw IllegalStateException("Archivo vacío")
            val json = JSONObject(content)
            val editor = prefs.edit()
            json.optString(KEY_DEVICE_MAC).takeIf { it.isNotBlank() }?.let {
                editor.putString(KEY_DEVICE_MAC, it)
            }
            json.optString(KEY_DEVICE_NAME).takeIf { it.isNotBlank() }?.let {
                editor.putString(KEY_DEVICE_NAME, it)
            }
            if (json.has(KEY_WIFI_SSID)) {
                editor.putString(KEY_WIFI_SSID, json.optString(KEY_WIFI_SSID, "").trim())
            }
            if (json.has(KEY_WIFI_PASS)) {
                editor.putString(KEY_WIFI_PASS, json.optString(KEY_WIFI_PASS, "66668888"))
            }
            if (json.has(KEY_DELAY_SECONDS)) {
                editor.putInt(KEY_DELAY_SECONDS, json.optInt(KEY_DELAY_SECONDS, 8))
            }
            if (json.has(KEY_AUTO_PLAY)) {
                editor.putBoolean(KEY_AUTO_PLAY, json.optBoolean(KEY_AUTO_PLAY, true))
            }
            if (json.has(KEY_PLAYLIST_URL)) {
                editor.putString(KEY_PLAYLIST_URL, json.optString(KEY_PLAYLIST_URL, "").trim())
            }
            json.optString(KEY_MUSIC_MODE).takeIf { it == MODE_APP || it == MODE_FOLDER }?.let {
                editor.putString(KEY_MUSIC_MODE, it)
            }
            json.optString(KEY_MUSIC_APP_PKG).takeIf { it.isNotBlank() }?.let {
                editor.putString(KEY_MUSIC_APP_PKG, it)
            }
            json.optString(KEY_MUSIC_APP_NAME).takeIf { it.isNotBlank() }?.let {
                editor.putString(KEY_MUSIC_APP_NAME, it)
            }
            json.optString(KEY_SAVED_APPS_JSON).takeIf { it.isNotBlank() }?.let {
                editor.putString(KEY_SAVED_APPS_JSON, it)
            }
            if (json.has(KEY_SHUFFLE)) {
                editor.putBoolean(KEY_SHUFFLE, json.optBoolean(KEY_SHUFFLE, false))
            }
            editor.commit()
            loadSavedSettings()
            refreshHardwarePills()
            tvStatus.text = "✅ Ajustes restaurados (Bluetooth, Wi-Fi y música)."
            Toast.makeText(this, "Ajustes importados correctamente.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Archivo no válido: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    // ==================== GESTIÓN DE APPS DE MÚSICA GUARDADAS ====================

    private fun getSavedMusicApps(): MutableList<SavedApp> {
        val list = mutableListOf<SavedApp>()
        val raw = prefs.getString(KEY_SAVED_APPS_JSON, null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val pkg = obj.optString("pkg")
                    val name = obj.optString("name")
                    if (pkg.isNotBlank() && name.isNotBlank()) {
                        list.add(SavedApp(pkg, name))
                    }
                }
            } catch (_: Exception) {
            }
        }
        if (raw == null || (list.isEmpty() && getSavedFolders().isEmpty())) {
            if (list.none { it.pkg == DEFAULT_MUSIC_PKG }) {
                list.add(0, SavedApp(DEFAULT_MUSIC_PKG, DEFAULT_MUSIC_NAME))
            }
        }
        return list
    }

    private fun saveMusicAppsList(apps: List<SavedApp>) {
        val arr = JSONArray()
        apps.distinctBy { it.pkg }.take(12).forEach { app ->
            arr.put(JSONObject().put("pkg", app.pkg).put("name", app.name))
        }
        prefs.edit().putString(KEY_SAVED_APPS_JSON, arr.toString()).apply()
    }

    private fun selectAndSaveMusicApp(pkg: String, name: String) {
        val saved = getSavedMusicApps()
        saved.removeAll { it.pkg == pkg }
        saved.add(0, SavedApp(pkg, name))
        saveMusicAppsList(saved)

        prefs.edit()
            .putString(KEY_MUSIC_MODE, MODE_APP)
            .putString(KEY_MUSIC_APP_PKG, pkg)
            .putString(KEY_MUSIC_APP_NAME, name)
            .apply()
        applyMusicModeUi(MODE_APP)
        tvStatus.text = "Música seleccionada: 🎵 $name"
    }

    private fun renderQuickMusicButtons() {
        containerQuickMusicSources.removeAllViews()

        val mode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        val activeAppPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
        val activeFolderUri = prefs.getString(KEY_FOLDER_URI, null)

        val savedApps = getSavedMusicApps()
        val savedFolders = getSavedFolders()

        savedApps.forEach { app ->
            val isSelected = (mode == MODE_APP && app.pkg == activeAppPkg)
            val canRemove = savedApps.size > 1 || savedFolders.isNotEmpty()
            val btn = createQuickMusicButton(
                label = "🎵 ${app.name}",
                isSelected = isSelected,
                onClick = {
                    selectAndSaveMusicApp(app.pkg, app.name)
                },
                onLongClick = if (canRemove) {
                    { confirmRemoveMusicApp(app) }
                } else {
                    null
                }
            )
            containerQuickMusicSources.addView(btn)
        }

        savedFolders.forEach { folder ->
            val isSelected = (mode == MODE_FOLDER && folder.uri == activeFolderUri)
            val btn = createQuickMusicButton(
                label = "📁 ${folder.name}",
                isSelected = isSelected,
                onClick = {
                    selectAndSaveFolder(folder.uri, folder.name)
                    setMusicMode(MODE_FOLDER)
                    tvStatus.text = "Música seleccionada: 📁 ${folder.name}"
                },
                onLongClick = { confirmRemoveMusicFolder(folder) }
            )
            containerQuickMusicSources.addView(btn)
        }
    }

    private fun createQuickMusicButton(
        label: String,
        isSelected: Boolean,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null
    ): MaterialButton {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        return MaterialButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
            text = if (isSelected) "$label  ✓" else label
            isAllCaps = false
            textSize = 14f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            minimumHeight = dp(48)
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(12)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            typeface = Typeface.create(typeface, Typeface.BOLD)

            val bgColor = if (isSelected) {
                ContextCompat.getColor(this@MainActivity, R.color.accent_blue)
            } else {
                android.graphics.Color.parseColor("#1E293B")
            }
            val txtColor = if (isSelected) {
                android.graphics.Color.WHITE
            } else {
                android.graphics.Color.parseColor("#E2E8F0")
            }
            backgroundTintList = ColorStateList.valueOf(bgColor)
            setTextColor(txtColor)
            if (isSelected) {
                strokeWidth = dp(2)
                strokeColor = ColorStateList.valueOf(android.graphics.Color.parseColor("#93C5FD"))
            } else {
                strokeWidth = dp(1)
                strokeColor = ColorStateList.valueOf(android.graphics.Color.parseColor("#334155"))
            }

            setOnClickListener { onClick() }
            if (onLongClick != null) {
                setOnLongClickListener {
                    onLongClick()
                    true
                }
            }
        }
    }

    private fun confirmRemoveMusicApp(app: SavedApp) {
        AlertDialog.Builder(this)
            .setTitle("Quitar acceso rápido")
            .setMessage("¿Quitar '${app.name}' de tus botones de música?")
            .setPositiveButton("Quitar") { _, _ ->
                val saved = getSavedMusicApps()
                saved.removeAll { it.pkg == app.pkg }
                val arr = JSONArray()
                saved.distinctBy { it.pkg }.take(12).forEach { a ->
                    arr.put(JSONObject().put("pkg", a.pkg).put("name", a.name))
                }
                prefs.edit().putString(KEY_SAVED_APPS_JSON, arr.toString()).apply()

                val currentPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG)
                if (currentPkg == app.pkg) {
                    val fallbackApp = saved.firstOrNull()
                    if (fallbackApp != null) {
                        prefs.edit()
                            .putString(KEY_MUSIC_APP_PKG, fallbackApp.pkg)
                            .putString(KEY_MUSIC_APP_NAME, fallbackApp.name)
                            .apply()
                    } else {
                        val fallbackFolder = getSavedFolders().firstOrNull()
                        if (fallbackFolder != null) {
                            prefs.edit()
                                .putString(KEY_MUSIC_MODE, MODE_FOLDER)
                                .putString(KEY_FOLDER_URI, fallbackFolder.uri)
                                .putString(KEY_FOLDER_NAME, fallbackFolder.name)
                                .apply()
                        }
                    }
                }
                applyMusicModeUi(prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP)
                tvStatus.text = "Quitado de accesos rápidos: ${app.name}"
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmRemoveMusicFolder(folder: SavedFolder) {
        AlertDialog.Builder(this)
            .setTitle("Quitar carpeta rápida")
            .setMessage("¿Quitar la carpeta '${folder.name}' de tus botones de música?")
            .setPositiveButton("Quitar") { _, _ ->
                val saved = getSavedFolders()
                saved.removeAll { it.uri == folder.uri }
                saveFoldersList(saved)

                val currentUri = prefs.getString(KEY_FOLDER_URI, null)
                if (currentUri == folder.uri) {
                    val nextFolder = saved.firstOrNull()
                    if (nextFolder != null) {
                        prefs.edit()
                            .putString(KEY_FOLDER_URI, nextFolder.uri)
                            .putString(KEY_FOLDER_NAME, nextFolder.name)
                            .apply()
                    } else {
                        prefs.edit()
                            .remove(KEY_FOLDER_URI)
                            .remove(KEY_FOLDER_NAME)
                            .putString(KEY_MUSIC_MODE, MODE_APP)
                            .apply()
                    }
                }
                applyMusicModeUi(prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP)
                tvStatus.text = "Carpeta quitada: ${folder.name}"
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showInstalledAppsPicker() {
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = packageManager.queryIntentActivities(mainIntent, 0)
        val apps = resolved
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == packageName) return@mapNotNull null
                val label = ri.loadLabel(packageManager)?.toString()?.trim()
                    ?.takeIf { it.isNotBlank() } ?: pkg
                SavedApp(pkg, label)
            }
            .distinctBy { it.pkg }
            .sortedWith(
                compareByDescending<SavedApp> { app ->
                    val hay = "${app.pkg} ${app.name}".lowercase()
                    KNOWN_MUSIC_KEYWORDS.any { hay.contains(it) }
                }.thenBy { it.name.lowercase() }
            )

        if (apps.isEmpty()) {
            Toast.makeText(this, "No se encontraron aplicaciones instaladas.", Toast.LENGTH_SHORT).show()
            return
        }

        val labels = apps.map { app ->
            val hay = "${app.pkg} ${app.name}".lowercase()
            val prefix = if (KNOWN_MUSIC_KEYWORDS.any { hay.contains(it) }) "🎵 " else ""
            "$prefix${app.name}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Selecciona cualquier app de música")
            .setItems(labels) { _, which ->
                val chosen = apps[which]
                selectAndSaveMusicApp(chosen.pkg, chosen.name)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ==================== GESTIÓN DE CARPETAS DE MÚSICA GUARDADAS ====================

    private fun getSavedFolders(): MutableList<SavedFolder> {
        val list = mutableListOf<SavedFolder>()
        val raw = prefs.getString(KEY_SAVED_FOLDERS_JSON, null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val uri = obj.optString("uri")
                    val name = obj.optString("name")
                    if (uri.isNotBlank() && name.isNotBlank()) {
                        list.add(SavedFolder(uri, name))
                    }
                }
            } catch (_: Exception) {
            }
        }
        return list
    }

    private fun saveFoldersList(folders: List<SavedFolder>) {
        val arr = JSONArray()
        folders.distinctBy { it.uri }.take(10).forEach { f ->
            arr.put(JSONObject().put("uri", f.uri).put("name", f.name))
        }
        prefs.edit().putString(KEY_SAVED_FOLDERS_JSON, arr.toString()).apply()
    }

    private fun selectAndSaveFolder(uri: String, name: String) {
        val saved = getSavedFolders()
        saved.removeAll { it.uri == uri }
        saved.add(0, SavedFolder(uri, name))
        saveFoldersList(saved)

        prefs.edit()
            .putString(KEY_FOLDER_URI, uri)
            .putString(KEY_FOLDER_NAME, name)
            .apply()
        renderQuickMusicButtons()
        updateBigButtonSubtitle()
    }

    private fun startLocalFolderPlayback(uriStr: String, folderName: String) {
        val shuffle = prefs.getBoolean(KEY_SHUFFLE, false)
        val intent = Intent(this, MusicPlayerService::class.java).apply {
            action = MusicPlayerService.ACTION_PLAY_FOLDER
            putExtra(MusicPlayerService.EXTRA_FOLDER_URI, uriStr)
            putExtra(MusicPlayerService.EXTRA_FOLDER_NAME, folderName)
            putExtra(MusicPlayerService.EXTRA_SHUFFLE, shuffle)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun sendPlayerAction(action: String) {
        val intent = Intent(this, MusicPlayerService::class.java).setAction(action)
        startService(intent)
    }

    // ==================== HARDWARE BT / WI-FI / PERMISOS ====================

    private fun getBluetoothAdapter(): BluetoothAdapter? {
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return btManager?.adapter
    }

    private fun getWifiManager(): WifiManager {
        return applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    }

    private fun getConnectivityManager(): ConnectivityManager {
        return applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    private fun isLocationEnabled(): Boolean {
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return try {
            LocationManagerCompat.isLocationEnabled(lm)
        } catch (_: Exception) {
            false
        }
    }

    private fun cleanSsid(raw: String?): String? {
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
    private fun getCurrentWifiSsid(wifiManager: WifiManager): String? {
        if (!wifiManager.isWifiEnabled) return null
        val fromCallback = if (isWifiTransportConnected) currentCallbackWifiSsid else null
        val fromManager = try {
            cleanSsid(wifiManager.connectionInfo?.ssid)
        } catch (_: Exception) {
            null
        }
        return fromCallback ?: fromManager
    }

    private fun isConnectedToTargetWifi(wifiManager: WifiManager, targetSsid: String): Boolean {
        if (!wifiManager.isWifiEnabled || targetSsid.isBlank()) return false
        val current = getCurrentWifiSsid(wifiManager) ?: return false
        return current.equals(targetSsid.trim(), ignoreCase = true)
    }

    private fun getConfiguredWifiSsid(): String {
        return etWifiSsid.text?.toString()?.trim()
            ?: prefs.getString(KEY_WIFI_SSID, "")?.trim()
            ?: ""
    }

    private fun getConfiguredWifiPass(): String {
        return etWifiPass.text?.toString()
            ?: prefs.getString(KEY_WIFI_PASS, "66668888")
            ?: "66668888"
    }

    private fun isWifiSavedInSystem(ssid: String, pass: String): Boolean {
        val savedSsid = prefs.getString(KEY_WIFI_SAVED_SSID, "") ?: ""
        val savedPass = prefs.getString(KEY_WIFI_SAVED_PASS, "") ?: ""
        return ssid.isNotBlank() && savedSsid.equals(ssid, ignoreCase = true) && savedPass == pass
    }

    private fun markWifiSavedInSystem(ssid: String, pass: String) {
        prefs.edit()
            .putString(KEY_WIFI_SAVED_SSID, ssid)
            .putString(KEY_WIFI_SAVED_PASS, pass)
            .apply()
    }

    private fun updateWifiSavedStatusUi() {
        val ssid = getConfiguredWifiSsid()
        val pass = getConfiguredWifiPass()
        when {
            ssid.isBlank() -> {
                tvWifiSavedStatus.text = "Obligatoria: indica el nombre exacto de la Wi-Fi del coche"
                tvWifiSavedStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
            }
            isWifiSavedInSystem(ssid, pass) -> {
                tvWifiSavedStatus.text = "✓ '$ssid' guardada en Android · siempre se conectará"
                tvWifiSavedStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            }
            else -> {
                tvWifiSavedStatus.text = "Pulsa 'Guardar red' una vez para reconexión directa"
                tvWifiSavedStatus.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            }
        }
    }

    private fun refreshHardwarePills() {
        val btOn = try {
            getBluetoothAdapter()?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }
        val wifiManager = getWifiManager()
        val wifiOn = try {
            wifiManager.isWifiEnabled
        } catch (_: Exception) {
            false
        }

        pillBluetooth.text = if (btOn) "BT: ON" else "BT: OFF"
        pillBluetooth.setTextColor(
            ContextCompat.getColor(this, if (btOn) R.color.accent_green else R.color.text_muted)
        )

        val configuredSsid = getConfiguredWifiSsid()
        val currentSsid = if (wifiOn) getCurrentWifiSsid(wifiManager) else null
        val shortCurrent = currentSsid?.let {
            if (it.length > 16) it.take(15) + "…" else it
        }

        when {
            !wifiOn -> {
                pillWifi.text = "Wi-Fi: OFF"
                pillWifi.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            }
            configuredSsid.isNotBlank() &&
                currentSsid != null &&
                currentSsid.equals(configuredSsid, ignoreCase = true) -> {
                pillWifi.text = "Wi-Fi: $shortCurrent ✓"
                pillWifi.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            }
            shortCurrent != null -> {
                pillWifi.text = "Wi-Fi: $shortCurrent"
                val color = if (configuredSsid.isNotBlank()) R.color.accent_amber else R.color.accent_green
                pillWifi.setTextColor(ContextCompat.getColor(this, color))
            }
            else -> {
                pillWifi.text = "Wi-Fi: ON"
                val color = if (configuredSsid.isNotBlank()) R.color.accent_amber else R.color.accent_green
                pillWifi.setTextColor(ContextCompat.getColor(this, color))
            }
        }
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
            list.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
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
            val btOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            val locOk = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (btOk && locOk) {
                action?.invoke()
            } else {
                Toast.makeText(
                    this,
                    "Necesito permisos de Bluetooth y Ubicación para conectar el BT y la Wi-Fi del coche.",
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
                    val wifiSsid = getConfiguredWifiSsid()
                    if (wifiSsid.isBlank()) {
                        tvStatus.text = "Ahora elige o escribe la red Wi-Fi concreta de tu coche."
                        showWifiNetworksPicker(startAfterPick = true)
                    } else {
                        startFullCarSequence()
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ==================== SECUENCIA PRINCIPAL 1 TOQUE ====================

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun startFullCarSequence() {
        val targetMac = prefs.getString(KEY_DEVICE_MAC, null) ?: return
        val targetName = prefs.getString(KEY_DEVICE_NAME, targetMac) ?: targetMac
        val wifiSsid = getConfiguredWifiSsid()
        val wifiPass = getConfiguredWifiPass()
        val delaySec = prefs.getInt(KEY_DELAY_SECONDS, 8)
        val musicMode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        val musicAppPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
        val musicAppName = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
        val folderUri = prefs.getString(KEY_FOLDER_URI, null)
        val folderName = prefs.getString(KEY_FOLDER_NAME, "Música local") ?: "Música local"
        val autoPlay = prefs.getBoolean(KEY_AUTO_PLAY, true)
        val playlistUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim() ?: ""

        if (wifiSsid.isBlank()) {
            tvStatus.text = "Falta indicar la red Wi-Fi concreta de tu coche."
            showWifiNetworksPicker(startAfterPick = true)
            return
        }

        if (musicMode == MODE_FOLDER && folderUri.isNullOrBlank()) {
            tvStatus.text = "Elige primero una carpeta con música descargada."
            folderPickerLauncher.launch(null)
            return
        }

        flowJob?.cancel()
        flowJob = lifecycleScope.launch {
            try {
                setRunningUi("1/4", "Activando\nBT + Wi-Fi", "1/4 Encendiendo Bluetooth y Wi-Fi...")

                // 1. Encender Wi-Fi y ESPERAR hasta que esté realmente activo
                val wifiManager = getWifiManager()
                if (!wifiManager.isWifiEnabled) {
                    val wifiOk = try {
                        wifiManager.setWifiEnabled(true)
                    } catch (_: Exception) {
                        false
                    }
                    if (!wifiOk) {
                        tvStatus.text = "1/4 Activa el Wi-Fi en el panel para continuar..."
                        openQuickWifiPanel()
                        repeat(50) {
                            if (wifiManager.isWifiEnabled) return@repeat
                            delay(300)
                        }
                    } else {
                        repeat(16) {
                            if (wifiManager.isWifiEnabled) return@repeat
                            delay(250)
                        }
                    }
                }
                refreshHardwarePills()

                if (!wifiManager.isWifiEnabled) {
                    resetBigButton("Wi-Fi sigue apagado. Actívalo y vuelve a pulsar.")
                    return@launch
                }

                // 2. Encender Bluetooth y ESPERAR hasta que esté realmente activo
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
                    repeat(28) {
                        if (btAdapter.isEnabled) return@repeat
                        delay(250)
                    }
                }
                refreshHardwarePills()

                if (!btAdapter.isEnabled) {
                    resetBigButton("Bluetooth sigue apagado. Actívalo y vuelve a pulsar.")
                    return@launch
                }

                // 3. Conectar Bluetooth del coche Y SIEMPRE conectar y verificar su red Wi-Fi concreta
                setRunningUi(
                    "2/4",
                    "Conectando\nBT + Wi-Fi",
                    "2/4 Conectando Bluetooth ($targetName) y Wi-Fi ($wifiSsid)..."
                )

                val device = btAdapter.bondedDevices?.firstOrNull {
                    it.address.equals(targetMac, ignoreCase = true)
                }

                if (device == null) {
                    resetBigButton("No encuentro '$targetName' en tus dispositivos emparejados.")
                    return@launch
                }

                triggerCarBluetoothConnection(btAdapter, device)

                tvStatus.text = "2/4 BT listo · Conectando a Wi-Fi '$wifiSsid'..."
                val wifiConnected = ensureCarWifiConnected(wifiManager, wifiSsid, wifiPass)
                refreshHardwarePills()

                if (!wifiConnected) {
                    val extraHint = if (!isLocationEnabled()) {
                        " (activa también Ubicación para que Android muestre el nombre de la red)"
                    } else {
                        ""
                    }
                    resetBigButton(
                        "⚠️ BT conectado, pero no se pudo conectar a la Wi-Fi '$wifiSsid'$extraHint. Comprueba el aparato y vuelve a pulsar."
                    )
                    return@launch
                }

                // 4. Esperar a que el adaptador levante Android Auto
                val targetLabel = if (musicMode == MODE_FOLDER) folderName else musicAppName
                for (sec in delaySec downTo 1) {
                    tvBigIcon.text = "⏳"
                    tvBigLabel.text = "${sec}s"
                    tvBigSub.text = "Esperando Android Auto..."
                    tvStatus.text = "3/4 BT ($targetName) + Wi-Fi ($wifiSsid) ✓ · $targetLabel en ${sec}s..."
                    delay(1000)
                }

                // 5. Lanzar música (Carpeta local o App elegida)
                if (musicMode == MODE_FOLDER && !folderUri.isNullOrBlank()) {
                    setRunningUi("📁", "Reproduciendo\ncarpeta", "4/4 Reproduciendo '$folderName'...")
                    startLocalFolderPlayback(folderUri, folderName)
                    delay(800)
                    resetBigButton("✅ ¡Listo! BT ($targetName) + Wi-Fi ($wifiSsid) · Reproduciendo '$folderName'.")
                } else {
                    setRunningUi("🎵", "Abriendo\n$musicAppName", "4/4 Iniciando $musicAppName...")
                    val launched = launchMusicApp(musicAppPkg, playlistUrl)
                    if (!launched) {
                        resetBigButton("No se encontró '$musicAppName' instalada en el móvil.")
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

                    resetBigButton("✅ ¡Listo! BT ($targetName) + Wi-Fi ($wifiSsid) y $musicAppName en marcha.")
                }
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
        connectProfile(btAdapter, BluetoothProfile.HEADSET, device)
        connectProfile(btAdapter, BluetoothProfile.A2DP, device)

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
    private fun showWifiNetworksPicker(startAfterPick: Boolean) {
        val wifiManager = getWifiManager()
        if (!wifiManager.isWifiEnabled) {
            val enabledDirectly = try {
                wifiManager.setWifiEnabled(true)
            } catch (_: Exception) {
                false
            }
            if (!enabledDirectly) {
                openQuickWifiPanel()
                Toast.makeText(
                    this,
                    "Activa Wi-Fi y vuelve a pulsar Buscar Wi-Fi",
                    Toast.LENGTH_SHORT
                ).show()
                refreshHardwarePills()
                return
            }
            lifecycleScope.launch {
                repeat(16) {
                    if (wifiManager.isWifiEnabled) return@repeat
                    delay(250)
                }
                refreshHardwarePills()
                openWifiScanDialog(wifiManager, startAfterPick)
            }
            return
        }

        openWifiScanDialog(wifiManager, startAfterPick)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun openWifiScanDialog(wifiManager: WifiManager, startAfterPick: Boolean) {
        try {
            wifiManager.startScan()
        } catch (_: Exception) {
        }

        val scanned = try {
            wifiManager.scanResults
                .mapNotNull { it.SSID?.trim() }
                .filter { it.isNotBlank() }
        } catch (_: SecurityException) {
            emptyList()
        }
        val currentConnected = getCurrentWifiSsid(wifiManager)
        val ssids = (listOfNotNull(currentConnected) + scanned)
            .distinct()
            .sortedWith(
                compareByDescending<String> {
                    val lower = it.lowercase()
                    lower.contains("car") || lower.contains("auto") || lower.contains("smeg")
                }.thenBy { it.lowercase() }
            )

        if (ssids.isEmpty()) {
            val msg = if (!isLocationEnabled()) {
                "Activa Ubicación para buscar redes Wi-Fi o escribe 'car-WiFi-...' a mano."
            } else {
                "No se detectaron redes Wi-Fi cercanas. Puedes escribir 'car-WiFi-...' a mano en la casilla."
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            etWifiSsid.requestFocus()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Elige la red Wi-Fi del aparato")
            .setItems(ssids.toTypedArray()) { _, which ->
                val chosen = ssids[which]
                etWifiSsid.setText(chosen)
                prefs.edit().putString(KEY_WIFI_SSID, chosen).apply()
                updateWifiSavedStatusUi()
                refreshHardwarePills()
                tvStatus.text = "Red Wi-Fi guardada: $chosen"
                if (startAfterPick) {
                    startFullCarSequence()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun launchSaveWifiToSystem(ssid: String, password: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return try {
            val builder = WifiNetworkSuggestion.Builder()
                .setSsid(ssid)
                .setPriority(100)
                .setIsAppInteractionRequired(false)
                .setIsInitialAutojoinEnabled(true)
            if (password.isNotBlank()) {
                builder.setWpa2Passphrase(password)
            }
            val suggestion = builder.build()
            pendingSaveSsid = ssid
            pendingSavePass = password
            val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS).apply {
                putParcelableArrayListExtra(
                    Settings.EXTRA_WIFI_NETWORK_LIST,
                    arrayListOf(suggestion)
                )
            }
            addWifiNetworkLauncher.launch(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun registerWifiSuggestion(wifiManager: WifiManager, ssid: String, password: String) {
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
    private fun tryLegacyWifiConnect(wifiManager: WifiManager, ssid: String, password: String) {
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

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun ensureCarWifiConnected(
        wifiManager: WifiManager,
        ssid: String,
        password: String
    ): Boolean {
        if (isConnectedToTargetWifi(wifiManager, ssid)) {
            return true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !isWifiSavedInSystem(ssid, password)) {
            tvStatus.text = "2/4 Guardando '$ssid' en Android (pulsa Guardar una vez)..."
            val deferred = CompletableDeferred<Boolean>()
            pendingSaveWifiDeferred = deferred
            val launched = launchSaveWifiToSystem(ssid, password)
            if (launched) {
                withTimeoutOrNull(20_000L) { deferred.await() }
                if (pendingSaveWifiDeferred === deferred) {
                    pendingSaveWifiDeferred = null
                }
            } else {
                pendingSaveWifiDeferred = null
            }
            delay(500)
            if (isConnectedToTargetWifi(wifiManager, ssid)) {
                return true
            }
        }

        registerWifiSuggestion(wifiManager, ssid, password)
        tryLegacyWifiConnect(wifiManager, ssid, password)
        try {
            wifiManager.startScan()
        } catch (_: Exception) {
        }

        repeat(12) { attempt ->
            if (isConnectedToTargetWifi(wifiManager, ssid)) {
                return true
            }
            if (attempt == 5) {
                try {
                    wifiManager.startScan()
                } catch (_: Exception) {
                }
            }
            delay(400)
        }

        val helperMsg = if (isLocationEnabled()) {
            "Toca '$ssid' en el panel Wi-Fi. AutoCoche continuará solo al conectar."
        } else {
            "Activa Ubicación y toca '$ssid' en el panel Wi-Fi para continuar."
        }
        tvStatus.text = "2/4 $helperMsg"
        Toast.makeText(this, helperMsg, Toast.LENGTH_LONG).show()
        openQuickWifiPanel()

        repeat(75) {
            if (isConnectedToTargetWifi(wifiManager, ssid)) {
                bringMainActivityToFront()
                delay(300)
                return true
            }
            delay(400)
        }

        return isConnectedToTargetWifi(wifiManager, ssid)
    }

    private fun openQuickWifiPanel() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startActivity(Intent(Settings.Panel.ACTION_WIFI))
            } else {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    private fun bringMainActivityToFront() {
        try {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun launchMusicApp(pkg: String, playlistUrl: String): Boolean {
        if (playlistUrl.isNotBlank()) {
            try {
                val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse(playlistUrl)).apply {
                    setPackage(pkg)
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

        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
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
        tvStatus.text = finalStatus
        btnCancel.visibility = View.GONE
        updateBigButtonSubtitle()
        refreshHardwarePills()
    }
}
