package com.jstony.autocoche

import android.Manifest
import android.annotation.SuppressLint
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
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
    private lateinit var btnModeApp: Button
    private lateinit var btnModeFolder: Button
    private lateinit var panelMusicApp: LinearLayout
    private lateinit var panelMusicFolder: LinearLayout
    private lateinit var tvSelectedMusicApp: TextView
    private lateinit var btnPickMusicApp: Button
    private lateinit var switchAutoPlay: SwitchCompat
    private lateinit var etPlaylistUrl: EditText
    private lateinit var tvSelectedFolder: TextView
    private lateinit var btnPickFolder: Button
    private lateinit var switchShuffle: SwitchCompat
    private lateinit var btnPlayFolderNow: Button

    // Conexión coche
    private lateinit var tvSelectedDevice: TextView
    private lateinit var btnPickDevice: Button
    private lateinit var btnPickWifi: Button
    private lateinit var etWifiSsid: EditText
    private lateinit var etWifiPass: EditText
    private lateinit var btnDelayCycle: Button

    private var flowJob: Job? = null
    private var pendingActionAfterPerms: (() -> Unit)? = null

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
        refreshHardwarePills()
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

        btnModeApp = findViewById(R.id.btnModeApp)
        btnModeFolder = findViewById(R.id.btnModeFolder)
        panelMusicApp = findViewById(R.id.panelMusicApp)
        panelMusicFolder = findViewById(R.id.panelMusicFolder)
        tvSelectedMusicApp = findViewById(R.id.tvSelectedMusicApp)
        btnPickMusicApp = findViewById(R.id.btnPickMusicApp)
        switchAutoPlay = findViewById(R.id.switchAutoPlay)
        etPlaylistUrl = findViewById(R.id.etPlaylistUrl)
        tvSelectedFolder = findViewById(R.id.tvSelectedFolder)
        btnPickFolder = findViewById(R.id.btnPickFolder)
        switchShuffle = findViewById(R.id.switchShuffle)
        btnPlayFolderNow = findViewById(R.id.btnPlayFolderNow)

        tvSelectedDevice = findViewById(R.id.tvSelectedDevice)
        btnPickDevice = findViewById(R.id.btnPickDevice)
        btnPickWifi = findViewById(R.id.btnPickWifi)
        etWifiSsid = findViewById(R.id.etWifiSsid)
        etWifiPass = findViewById(R.id.etWifiPass)
        btnDelayCycle = findViewById(R.id.btnDelayCycle)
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

        val appName = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
        tvSelectedMusicApp.text = appName

        val folderName = prefs.getString(KEY_FOLDER_NAME, null)
        val folderUri = prefs.getString(KEY_FOLDER_URI, null)
        tvSelectedFolder.text = if (!folderName.isNullOrBlank() && !folderUri.isNullOrBlank()) {
            folderName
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

        val activeBg = ContextCompat.getColor(this, R.color.accent_blue)
        val inactiveBg = android.graphics.Color.parseColor("#1E293B")
        val activeTxt = android.graphics.Color.WHITE
        val inactiveTxt = android.graphics.Color.parseColor("#CBD5E1")

        btnModeApp.backgroundTintList = ColorStateList.valueOf(if (!isFolder) activeBg else inactiveBg)
        btnModeApp.setTextColor(if (!isFolder) activeTxt else inactiveTxt)
        btnModeFolder.backgroundTintList = ColorStateList.valueOf(if (isFolder) activeBg else inactiveBg)
        btnModeFolder.setTextColor(if (isFolder) activeTxt else inactiveTxt)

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

        // Controles de modo de música
        btnModeApp.setOnClickListener { setMusicMode(MODE_APP) }
        btnModeFolder.setOnClickListener { setMusicMode(MODE_FOLDER) }

        btnPickMusicApp.setOnClickListener { showMusicAppMenu() }
        btnPickFolder.setOnClickListener { showMusicFolderMenu() }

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
        if (list.none { it.pkg == DEFAULT_MUSIC_PKG }) {
            list.add(0, SavedApp(DEFAULT_MUSIC_PKG, DEFAULT_MUSIC_NAME))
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
            .putString(KEY_MUSIC_APP_PKG, pkg)
            .putString(KEY_MUSIC_APP_NAME, name)
            .apply()
        tvSelectedMusicApp.text = name
        updateBigButtonSubtitle()
        tvStatus.text = "App de música guardada: $name"
    }

    private fun showMusicAppMenu() {
        val saved = getSavedMusicApps()
        val currentPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG

        val items = mutableListOf<String>()
        saved.forEach { app ->
            val mark = if (app.pkg == currentPkg) " ✓" else ""
            items.add("🎵 ${app.name}$mark")
        }
        items.add("➕ Elegir otra app instalada...")

        AlertDialog.Builder(this)
            .setTitle("Tus apps de música guardadas")
            .setItems(items.toTypedArray()) { _, which ->
                if (which < saved.size) {
                    val chosen = saved[which]
                    selectAndSaveMusicApp(chosen.pkg, chosen.name)
                } else {
                    showInstalledAppsPicker()
                }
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
        tvSelectedFolder.text = name
        updateBigButtonSubtitle()
    }

    private fun showMusicFolderMenu() {
        val saved = getSavedFolders()
        if (saved.isEmpty()) {
            folderPickerLauncher.launch(null)
            return
        }

        val currentUri = prefs.getString(KEY_FOLDER_URI, null)
        val items = mutableListOf<String>()
        saved.forEach { f ->
            val mark = if (f.uri == currentUri) " ✓" else ""
            items.add("📁 ${f.name}$mark")
        }
        items.add("➕ Seleccionar otra carpeta del móvil...")

        AlertDialog.Builder(this)
            .setTitle("Tus carpetas de música guardadas")
            .setItems(items.toTypedArray()) { _, which ->
                if (which < saved.size) {
                    val chosen = saved[which]
                    selectAndSaveFolder(chosen.uri, chosen.name)
                    tvStatus.text = "Carpeta seleccionada: ${chosen.name}"
                } else {
                    folderPickerLauncher.launch(null)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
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
            // Continuar aunque el usuario haya denegado solo notificaciones opcionales
            val btOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            if (btOk) {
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

    // ==================== SECUENCIA PRINCIPAL 1 TOQUE ====================

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun startFullCarSequence() {
        val targetMac = prefs.getString(KEY_DEVICE_MAC, null) ?: return
        val targetName = prefs.getString(KEY_DEVICE_NAME, targetMac) ?: targetMac
        val wifiSsid = prefs.getString(KEY_WIFI_SSID, "")?.trim() ?: ""
        val wifiPass = prefs.getString(KEY_WIFI_PASS, "66668888") ?: "66668888"
        val delaySec = prefs.getInt(KEY_DELAY_SECONDS, 8)
        val musicMode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        val musicAppPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
        val musicAppName = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
        val folderUri = prefs.getString(KEY_FOLDER_URI, null)
        val folderName = prefs.getString(KEY_FOLDER_NAME, "Música local") ?: "Música local"
        val autoPlay = prefs.getBoolean(KEY_AUTO_PLAY, true)
        val playlistUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim() ?: ""

        if (musicMode == MODE_FOLDER && folderUri.isNullOrBlank()) {
            tvStatus.text = "Elige primero una carpeta con música descargada."
            folderPickerLauncher.launch(null)
            return
        }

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

                // 4. Esperar a que el adaptador levante Android Auto
                val targetLabel = if (musicMode == MODE_FOLDER) folderName else musicAppName
                for (sec in delaySec downTo 1) {
                    tvBigIcon.text = "⏳"
                    tvBigLabel.text = "${sec}s"
                    tvBigSub.text = "Esperando Android Auto..."
                    tvStatus.text = "3/4 Conectado a $targetName · Iniciando $targetLabel en ${sec}s..."
                    delay(1000)
                }

                // 5. Lanzar música (Carpeta local o App elegida)
                if (musicMode == MODE_FOLDER && !folderUri.isNullOrBlank()) {
                    setRunningUi("📁", "Reproduciendo\ncarpeta", "4/4 Reproduciendo '$folderName'...")
                    startLocalFolderPlayback(folderUri, folderName)
                    delay(800)
                    resetBigButton("✅ ¡Listo! Conectado a $targetName · Reproduciendo '$folderName'.")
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

                    resetBigButton("✅ ¡Listo! Conectado a $targetName y $musicAppName en marcha.")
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
