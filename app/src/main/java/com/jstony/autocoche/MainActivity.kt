package com.jstony.autocoche

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.SearchManager
import android.app.UiModeManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.transition.TransitionManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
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
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.hypot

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
        private const val KEY_AUTO_CONNECT_DETECTED = "auto_connect_detected"
        private const val KEY_AUTO_CONNECT_ON_OPEN = "auto_connect_on_open"
        private const val KEY_PLAYLIST_URL = "playlist_url"
        private const val KEY_PLAYLIST_NAME = "playlist_name"
        private const val KEY_SAVED_PLAYLISTS_JSON = "saved_playlists_json"
        private const val KEY_APP_ACTIVE_PLAYLISTS_JSON = "active_playlists_by_app_json"

        private const val KEY_MUSIC_MODE = "music_mode" // "app" | "folder"
        private const val KEY_MUSIC_APP_PKG = "music_app_pkg"
        private const val KEY_MUSIC_APP_NAME = "music_app_name"
        private const val KEY_SAVED_APPS_JSON = "saved_music_apps_json"

        private const val KEY_FOLDER_URI = "folder_uri"
        private const val KEY_FOLDER_NAME = "folder_name"
        private const val KEY_SAVED_FOLDERS_JSON = "saved_folders_json"
        private const val KEY_SHUFFLE = "folder_shuffle"

        private const val KEY_CLOUD_URL = "cloud_script_url"
        private const val KEY_CLOUD_SECRET = "cloud_secret"
        private const val KEY_CLOUD_PROFILE_NAME = "cloud_profile_name"
        private const val KEY_CLOUD_AUTO_BACKUP = "cloud_auto_backup"
        private const val KEY_CLOUD_LAST_SYNC_AT = "cloud_last_sync_at"
        private const val KEY_CLOUD_LAST_SYNC_SUMMARY = "cloud_last_sync_summary"
        private const val KEY_CLOUD_DIRTY = "cloud_dirty"
        private const val MAX_CLOUD_JSON_BYTES = 512 * 1024

        private const val MODE_APP = "app"
        private const val MODE_FOLDER = "folder"

        private const val DEFAULT_MUSIC_PKG = "com.amazon.mp3"
        private const val DEFAULT_MUSIC_NAME = "Amazon Music"
        private const val REQ_PERMISSIONS = 1001
        private val DELAY_OPTIONS = intArrayOf(4, 6, 8, 12, 15)

        private val KNOWN_MUSIC_KEYWORDS = listOf(
            "music", "spotify", "amazon.mp3", "deezer", "tidal", "soundcloud",
            "vlc", "poweramp", "musicolet", "pulsar", "aimp", "audible",
            "ivoox", "podcast", "radio", "tunein", "pandora", "napster",
            "shazam", "apple.android.music", "youtube.music", "audiobook", "player"
        )
    }

    private data class SavedApp(val pkg: String, val name: String)
    private data class SavedFolder(val uri: String, val name: String)
    private data class SavedPlaylist(val name: String, val url: String, val appPkg: String)
    private data class CollapsibleSection(
        val card: View,
        val header: View,
        val content: View,
        val arrow: TextView
    )

    private lateinit var rootMainContainer: LinearLayout
    private lateinit var pillBluetooth: TextView
    private lateinit var pillWifi: TextView
    private lateinit var btnVehicleDs4: FrameLayout
    private lateinit var tvVehicleDs4State: TextView
    private lateinit var btnVehicle3008: FrameLayout
    private lateinit var tvVehicle3008State: TextView
    private lateinit var tvActiveMusicSummary: TextView
    private lateinit var btnQuickPlayMusic: TextView
    private lateinit var tvStatus: TextView
    private lateinit var progressConnection: ProgressBar
    private lateinit var btnEnableLocation: MaterialButton
    private lateinit var btnCancel: Button
    private lateinit var vehicleButtonController: VehicleButtonController

    // Secciones desplegables
    private lateinit var btnToggleSettings: MaterialButton
    private lateinit var panelSettingsDrawer: LinearLayout
    private lateinit var cardMusicSection: LinearLayout
    private lateinit var headerMusicSection: LinearLayout
    private lateinit var contentMusicSection: LinearLayout
    private lateinit var tvMusicSectionSummary: TextView
    private lateinit var tvMusicArrow: TextView
    private lateinit var cardCarConfigSection: LinearLayout
    private lateinit var headerCarConfigSection: LinearLayout
    private lateinit var contentCarConfigSection: LinearLayout
    private lateinit var tvCarConfigSummary: TextView
    private lateinit var tvCarConfigArrow: TextView
    private lateinit var cardBackupSection: LinearLayout
    private lateinit var headerBackupSection: LinearLayout
    private lateinit var contentBackupSection: LinearLayout
    private lateinit var tvBackupSectionSummary: TextView
    private lateinit var tvBackupArrow: TextView
    private lateinit var collapsibleSections: List<CollapsibleSection>

    // Mini reproductor local
    private lateinit var cardLocalPlayer: LinearLayout
    private lateinit var tvPlayerFolder: TextView
    private lateinit var tvPlayerTrack: TextView
    private lateinit var btnPlayerPrev: MaterialButton
    private lateinit var btnPlayerToggle: MaterialButton
    private lateinit var btnPlayerNext: MaterialButton
    private lateinit var btnPlayerShuffle: MaterialButton
    private lateinit var btnPlayerStop: MaterialButton

    // Fuente de música
    private lateinit var containerQuickMusicSources: LinearLayout
    private lateinit var panelMusicApp: LinearLayout
    private lateinit var panelMusicFolder: LinearLayout
    private lateinit var btnPickMusicApp: Button
    private lateinit var switchAutoPlay: SwitchCompat
    private lateinit var etPlaylistUrl: EditText
    private lateinit var tvPlaylistUrlError: TextView
    private lateinit var btnManagePlaylists: MaterialButton
    private lateinit var btnPickFolder: Button
    private lateinit var switchShuffle: SwitchCompat
    private lateinit var btnPlayFolderNow: Button

    // Conexión coche (perfiles duales DS4 / Peugeot 3008)
    private lateinit var tvCarConfigTitle: TextView
    private lateinit var btnProfileTabDs4: MaterialButton
    private lateinit var btnProfileTab3008: MaterialButton
    private lateinit var tvSelectedDevice: TextView
    private lateinit var tvBluetoothError: TextView
    private lateinit var btnPickDevice: Button
    private lateinit var btnConnModeWifi: MaterialButton
    private lateinit var btnConnModeUsb: MaterialButton
    private lateinit var panelWifiConfig: LinearLayout
    private lateinit var panelUsbConfigInfo: LinearLayout
    private lateinit var btnPickWifi: Button
    private lateinit var btnSaveWifiSystem: Button
    private lateinit var tvWifiSavedStatus: TextView
    private lateinit var etWifiSsid: EditText
    private lateinit var tvWifiSsidError: TextView
    private lateinit var etWifiPass: EditText
    private lateinit var tvWifiPassError: TextView
    private lateinit var btnDelayCycle: Button
    private lateinit var switchAutoConnectDetected: SwitchCompat
    private lateinit var switchAutoConnectOnOpen: SwitchCompat

    // Actualizaciones, copia de seguridad y versión
    private lateinit var cardAutoUpdate: LinearLayout
    private lateinit var tvUpdateStatus: TextView
    private lateinit var btnCheckUpdate: Button
    private lateinit var tvCloudBackupStatus: TextView
    private lateinit var panelCloudUnconfigured: LinearLayout
    private lateinit var btnCloudSetup: Button
    private lateinit var btnCloudPasteInvite: Button
    private lateinit var panelCloudConfigured: LinearLayout
    private lateinit var btnCloudUpload: Button
    private lateinit var btnCloudRestore: Button
    private lateinit var switchCloudAutoBackup: SwitchCompat
    private lateinit var btnCloudInvite: Button
    private lateinit var btnCloudSettings: Button
    private lateinit var btnExportConfig: Button
    private lateinit var btnImportConfig: Button
    private lateinit var btnShareBackupConfig: Button
    private lateinit var tvAppVersion: TextView

    private var availableUpdate: UpdateInfo? = null
    private var pendingUpdateApkFile: File? = null
    private var downloadedUpdateApk: File? = null
    private var downloadedUpdateCode: Long = -1L
    private var autoUpdateAttemptedCode: Long = -1L
    private var lastUpdateCheckAtMs: Long = 0L
    private var updateJob: Job? = null

    private var flowJob: Job? = null
    private var pendingActionAfterPerms: (() -> Unit)? = null

    private var wifiNetworkCallback: ConnectivityManager.NetworkCallback? = null

    private var pendingSaveWifiDeferred: CompletableDeferred<Boolean>? = null
    private var pendingSaveVehicle: VehicleId = VehicleId.DS4
    private var pendingSaveSsid: String = ""
    private var pendingSavePass: String = ""

    private var isBindingProfileFields: Boolean = false
    private var isBindingPlaylistField: Boolean = false
    private var suppressAutoConnectForShare: Boolean = false
    private var expandedPlaylistsAppPkg: String? = null
    private var sectionChangeSeq: Long = 0L
    private var touchDownX: Float = 0f
    private var touchDownY: Float = 0f
    private var touchDownShouldCollapseOutside: Boolean = false
    private var touchDownSectionSeq: Long = 0L

    @Volatile
    private var connectedBluetoothVehicle: VehicleId? = null

    @Volatile
    private var connectedWifiVehicle: VehicleId? = null

    @Volatile
    private var currentUsbState: UsbConnectionState = UsbConnectionState()

    @Volatile
    private var nearbyDetectedVehicle: VehicleId? = null

    private var nearbyDetectionSource: String? = null
    private var nearbyScanJob: Job? = null
    private var detectVehiclesJob: Job? = null
    private var lastManualSelectionAtMs: Long = 0L

    private var connectingVehicle: VehicleId? = null
    private var connectingLabel: String? = null
    private var lastAutoTriggeredVehicle: VehicleId? = null
    private var lastAutoTriggeredAtMs: Long = 0L
    private var lastFlowCompletedVehicle: VehicleId? = null
    private var lastFlowCompletedAtMs: Long = 0L
    private var lastCancelledVehicle: VehicleId? = null
    private var lastCancelledAtMs: Long = 0L

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    private val vehicleProfileManager by lazy { VehicleProfileManager(prefs) }
    private val carConnectionManager by lazy { CarConnectionManager(this) }
    private val backupManager by lazy { BackupManager(prefs, vehicleProfileManager) }

    private var isBindingCloudUi: Boolean = false
    @Volatile
    private var isRestoringBackup: Boolean = false
    private var cloudAutoBackupJob: Job? = null
    private var cloudSyncJob: Job? = null
    private val cloudPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (isRestoringBackup) return@OnSharedPreferenceChangeListener
        if (!CloudBackupCodec.isCloudSyncablePreferenceKey(key)) return@OnSharedPreferenceChangeListener
        val config = getCloudConfig()
        if (!config.isConfigured) return@OnSharedPreferenceChangeListener
        prefs.edit().putBoolean(KEY_CLOUD_DIRTY, true).apply()
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            updateCloudBackupUi()
            if (config.autoBackup) {
                scheduleAutoCloudBackup(delayMs = 4000L)
            }
        }
    }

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
            vehicleProfileManager.markWifiSavedInSystem(pendingSaveVehicle, pendingSaveSsid, pendingSavePass)
            tvStatus.text = "Red Wi-Fi '$pendingSaveSsid' guardada en Android para ${pendingSaveVehicle.displayName} ✓"
        }
        updateWifiSavedStatusUi()
        pendingSaveWifiDeferred?.complete(saved)
        pendingSaveWifiDeferred = null
    }

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractBluetoothDevice(intent)
                    handleBluetoothAclConnected(device)
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractBluetoothDevice(intent)
                    handleBluetoothAclDisconnected(device)
                }
                BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(
                        BluetoothAdapter.EXTRA_CONNECTION_STATE,
                        BluetoothAdapter.STATE_DISCONNECTED
                    )
                    val device = extractBluetoothDevice(intent)
                    if (state == BluetoothAdapter.STATE_CONNECTED) {
                        handleBluetoothAclConnected(device)
                    } else if (state == BluetoothAdapter.STATE_DISCONNECTED) {
                        if (device != null) {
                            handleBluetoothAclDisconnected(device)
                        } else {
                            clearStaleBluetoothConnectionIfNeeded(liveVehicle = null)
                        }
                    }
                }
                BluetoothDevice.ACTION_FOUND -> {
                    val device = extractBluetoothDevice(intent)
                    handleBluetoothNearbyFound(device)
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (btState == BluetoothAdapter.STATE_OFF || btState == BluetoothAdapter.STATE_TURNING_OFF) {
                        clearStaleBluetoothConnectionIfNeeded(liveVehicle = null)
                    } else if (btState == BluetoothAdapter.STATE_ON) {
                        reconcileConnectedVehiclesOnStart()
                        startNearbyVehicleDetection(forceScan = true)
                    }
                }
                WifiManager.SCAN_RESULTS_AVAILABLE_ACTION -> {
                    evaluateNearbyWifiVehicles()
                }
                WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                    val wifiState = intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN)
                    if (wifiState == WifiManager.WIFI_STATE_DISABLED) {
                        connectedWifiVehicle = null
                        if (nearbyDetectionSource?.startsWith("Wi-Fi") == true) {
                            nearbyDetectedVehicle = null
                            nearbyDetectionSource = null
                        }
                    } else if (wifiState == WifiManager.WIFI_STATE_ENABLED) {
                        evaluateWifiVehicleConnection(triggerAutoFlow = true)
                        startNearbyVehicleDetection(forceScan = true)
                    } else {
                        evaluateWifiVehicleConnection(triggerAutoFlow = true)
                    }
                }
                @Suppress("DEPRECATION") WifiManager.NETWORK_STATE_CHANGED_ACTION -> {
                    evaluateWifiVehicleConnection(triggerAutoFlow = true)
                }
                LocationManager.PROVIDERS_CHANGED_ACTION,
                LocationManager.MODE_CHANGED_ACTION -> {
                    evaluateWifiVehicleConnection(triggerAutoFlow = true)
                    if (isLocationEnabled()) {
                        startNearbyVehicleDetection(forceScan = true)
                    }
                }
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED,
                Intent.ACTION_BATTERY_CHANGED,
                UsbCableDetector.ACTION_USB_STATE,
                UiModeManager.ACTION_ENTER_CAR_MODE,
                UiModeManager.ACTION_EXIT_CAR_MODE -> {
                    evaluateUsbCableConnection(triggerAutoFlow = true)
                }
            }
            refreshHardwarePills()
            updateVehicleButtonsUi()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val migratedLegacy = vehicleProfileManager.migrateLegacyIfNeeded()
        bindViews()
        vehicleButtonController = VehicleButtonController(
            context = this,
            btnDs4 = btnVehicleDs4,
            tvDs4State = tvVehicleDs4State,
            btn3008 = btnVehicle3008,
            tv3008State = tvVehicle3008State
        )
        loadSavedSettings()
        prefs.registerOnSharedPreferenceChangeListener(cloudPrefsListener)
        if (migratedLegacy) {
            tvStatus.text = "Ajustes previos migrados automáticamente al perfil DS4 ✓"
        }
        setupListeners()
        observeLocalPlayer()
        registerWifiNetworkObserver()
        refreshHardwarePills()
        updateVehicleButtonsUi()
        checkForAppUpdate(silent = true, autoInstall = true)
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val vehicleKey = intent?.getStringExtra(CarBluetoothReceiver.EXTRA_AUTO_VEHICLE)
        if (!vehicleKey.isNullOrBlank()) {
            intent.removeExtra(CarBluetoothReceiver.EXTRA_AUTO_VEHICLE)
            val vehicle = VehicleId.fromKey(vehicleKey)
            switchActiveVehicle(vehicle)
            maybeAutoStartFlowForDetectedVehicle(vehicle, source = "Auto-BT")
            return
        }

        if (intent?.action == Intent.ACTION_VIEW) {
            val dataUri = intent.data
            if (dataUri != null && dataUri.scheme.equals("autocoche-cloud", ignoreCase = true)) {
                suppressAutoConnectForShare = true
                val invite = CloudBackupCodec.decodeInviteLink(dataUri.toString())
                intent.action = Intent.ACTION_MAIN
                intent.data = null
                if (invite != null) {
                    toggleSection(contentBackupSection, tvBackupArrow, expand = true)
                    showCloudSetupDialog(prefillInvite = invite)
                } else {
                    Toast.makeText(
                        this,
                        "El enlace de invitación a la nube no es válido.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                return
            }
            if (dataUri != null && (dataUri.scheme == "content" || dataUri.scheme == "file")) {
                suppressAutoConnectForShare = true
                intent.action = Intent.ACTION_MAIN
                intent.data = null
                handleSharedBackupFileUri(dataUri)
                return
            }
        }

        if (intent?.action == Intent.ACTION_SEND) {
            if (intent.type?.startsWith("text/") == true) {
                suppressAutoConnectForShare = true
                val rawText = intent.getStringExtra(Intent.EXTRA_TEXT)
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                intent.action = Intent.ACTION_MAIN
                intent.removeExtra(Intent.EXTRA_TEXT)
                intent.removeExtra(Intent.EXTRA_SUBJECT)
                val cloudInvite = CloudBackupCodec.decodeInviteLink(rawText)
                if (cloudInvite != null) {
                    toggleSection(contentBackupSection, tvBackupArrow, expand = true)
                    showCloudSetupDialog(prefillInvite = cloudInvite)
                } else {
                    handleSharedPlaylistText(rawText, subject)
                }
                return
            }
            val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (streamUri != null) {
                suppressAutoConnectForShare = true
                intent.action = Intent.ACTION_MAIN
                intent.removeExtra(Intent.EXTRA_STREAM)
                handleSharedBackupFileUri(streamUri)
            }
        }
    }

    private fun bindViews() {
        rootMainContainer = findViewById(R.id.rootMainContainer)
        pillBluetooth = findViewById(R.id.pillBluetooth)
        pillWifi = findViewById(R.id.pillWifi)
        btnVehicleDs4 = findViewById(R.id.btnVehicleDs4)
        tvVehicleDs4State = findViewById(R.id.tvVehicleDs4State)
        btnVehicle3008 = findViewById(R.id.btnVehicle3008)
        tvVehicle3008State = findViewById(R.id.tvVehicle3008State)
        tvActiveMusicSummary = findViewById(R.id.tvActiveMusicSummary)
        btnQuickPlayMusic = findViewById(R.id.btnQuickPlayMusic)
        tvStatus = findViewById(R.id.tvStatus)
        progressConnection = findViewById(R.id.progressConnection)
        btnEnableLocation = findViewById(R.id.btnEnableLocation)
        btnCancel = findViewById(R.id.btnCancel)

        btnToggleSettings = findViewById(R.id.btnToggleSettings)
        panelSettingsDrawer = findViewById(R.id.panelSettingsDrawer)
        cardMusicSection = findViewById(R.id.cardMusicSection)
        headerMusicSection = findViewById(R.id.headerMusicSection)
        contentMusicSection = findViewById(R.id.contentMusicSection)
        tvMusicSectionSummary = findViewById(R.id.tvMusicSectionSummary)
        tvMusicArrow = findViewById(R.id.tvMusicArrow)
        cardCarConfigSection = findViewById(R.id.cardCarConfigSection)
        headerCarConfigSection = findViewById(R.id.headerCarConfigSection)
        contentCarConfigSection = findViewById(R.id.contentCarConfigSection)
        tvCarConfigSummary = findViewById(R.id.tvCarConfigSummary)
        tvCarConfigArrow = findViewById(R.id.tvCarConfigArrow)
        cardBackupSection = findViewById(R.id.cardBackupSection)
        headerBackupSection = findViewById(R.id.headerBackupSection)
        contentBackupSection = findViewById(R.id.contentBackupSection)
        tvBackupSectionSummary = findViewById(R.id.tvBackupSectionSummary)
        tvBackupArrow = findViewById(R.id.tvBackupArrow)

        collapsibleSections = listOf(
            CollapsibleSection(cardMusicSection, headerMusicSection, contentMusicSection, tvMusicArrow),
            CollapsibleSection(cardCarConfigSection, headerCarConfigSection, contentCarConfigSection, tvCarConfigArrow),
            CollapsibleSection(cardBackupSection, headerBackupSection, contentBackupSection, tvBackupArrow)
        )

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
        tvPlaylistUrlError = findViewById(R.id.tvPlaylistUrlError)
        btnManagePlaylists = findViewById(R.id.btnManagePlaylists)
        btnPickFolder = findViewById(R.id.btnPickFolder)
        switchShuffle = findViewById(R.id.switchShuffle)
        btnPlayFolderNow = findViewById(R.id.btnPlayFolderNow)

        tvCarConfigTitle = findViewById(R.id.tvCarConfigTitle)
        btnProfileTabDs4 = findViewById(R.id.btnProfileTabDs4)
        btnProfileTab3008 = findViewById(R.id.btnProfileTab3008)
        tvSelectedDevice = findViewById(R.id.tvSelectedDevice)
        tvBluetoothError = findViewById(R.id.tvBluetoothError)
        btnPickDevice = findViewById(R.id.btnPickDevice)
        btnConnModeWifi = findViewById(R.id.btnConnModeWifi)
        btnConnModeUsb = findViewById(R.id.btnConnModeUsb)
        panelWifiConfig = findViewById(R.id.panelWifiConfig)
        panelUsbConfigInfo = findViewById(R.id.panelUsbConfigInfo)
        btnPickWifi = findViewById(R.id.btnPickWifi)
        btnSaveWifiSystem = findViewById(R.id.btnSaveWifiSystem)
        tvWifiSavedStatus = findViewById(R.id.tvWifiSavedStatus)
        etWifiSsid = findViewById(R.id.etWifiSsid)
        tvWifiSsidError = findViewById(R.id.tvWifiSsidError)
        etWifiPass = findViewById(R.id.etWifiPass)
        tvWifiPassError = findViewById(R.id.tvWifiPassError)
        btnDelayCycle = findViewById(R.id.btnDelayCycle)
        switchAutoConnectDetected = findViewById(R.id.switchAutoConnectDetected)
        switchAutoConnectOnOpen = findViewById(R.id.switchAutoConnectOnOpen)

        cardAutoUpdate = findViewById(R.id.cardAutoUpdate)
        tvUpdateStatus = findViewById(R.id.tvUpdateStatus)
        btnCheckUpdate = findViewById(R.id.btnCheckUpdate)
        tvCloudBackupStatus = findViewById(R.id.tvCloudBackupStatus)
        panelCloudUnconfigured = findViewById(R.id.panelCloudUnconfigured)
        btnCloudSetup = findViewById(R.id.btnCloudSetup)
        btnCloudPasteInvite = findViewById(R.id.btnCloudPasteInvite)
        panelCloudConfigured = findViewById(R.id.panelCloudConfigured)
        btnCloudUpload = findViewById(R.id.btnCloudUpload)
        btnCloudRestore = findViewById(R.id.btnCloudRestore)
        switchCloudAutoBackup = findViewById(R.id.switchCloudAutoBackup)
        btnCloudInvite = findViewById(R.id.btnCloudInvite)
        btnCloudSettings = findViewById(R.id.btnCloudSettings)
        btnExportConfig = findViewById(R.id.btnExportConfig)
        btnImportConfig = findViewById(R.id.btnImportConfig)
        btnShareBackupConfig = findViewById(R.id.btnShareBackupConfig)
        tvAppVersion = findViewById(R.id.tvAppVersion)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            @Suppress("DEPRECATION")
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
            addAction(LocationManager.MODE_CHANGED_ACTION)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(UsbCableDetector.ACTION_USB_STATE)
            addAction(UiModeManager.ACTION_ENTER_CAR_MODE)
            addAction(UiModeManager.ACTION_EXIT_CAR_MODE)
        }
        ContextCompat.registerReceiver(this, stateReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        maybeAutoDetectCarWifi()
        reconcileConnectedVehiclesOnStart()
        refreshHardwarePills()
        updateVehicleButtonsUi()
        val now = SystemClock.elapsedRealtime()
        if (flowJob?.isActive != true &&
            updateJob?.isActive != true &&
            (now - lastUpdateCheckAtMs) > 10 * 60 * 1000L
        ) {
            checkForAppUpdate(silent = true, autoInstall = true)
        }
        val cloudConfig = getCloudConfig()
        if (cloudConfig.isConfigured &&
            cloudConfig.autoBackup &&
            prefs.getBoolean(KEY_CLOUD_DIRTY, false) &&
            cloudSyncJob?.isActive != true
        ) {
            scheduleAutoCloudBackup(delayMs = 2500L)
        }
    }

    override fun onPause() {
        super.onPause()
        flushEditableFieldsSync()
    }

    override fun onStop() {
        super.onStop()
        suppressAutoConnectForShare = false
        detectVehiclesJob?.cancel()
        detectVehiclesJob = null
        nearbyScanJob?.cancel()
        nearbyScanJob = null
        stopBluetoothDiscoverySafely()
        try {
            unregisterReceiver(stateReceiver)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        detectVehiclesJob?.cancel()
        cloudAutoBackupJob?.cancel()
        cloudSyncJob?.cancel()
        try {
            prefs.unregisterOnSharedPreferenceChangeListener(cloudPrefsListener)
        } catch (_: Exception) {
        }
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
                    carConnectionManager.isWifiTransportConnected = true
                    runOnUiThread {
                        evaluateWifiVehicleConnection(triggerAutoFlow = true)
                        refreshHardwarePills()
                        updateVehicleButtonsUi()
                    }
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    carConnectionManager.isWifiTransportConnected =
                        networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    val wifiInfo = networkCapabilities.transportInfo as? WifiInfo
                    carConnectionManager.currentCallbackWifiSsid = cleanSsid(wifiInfo?.ssid)
                    runOnUiThread {
                        evaluateWifiVehicleConnection(triggerAutoFlow = true)
                        refreshHardwarePills()
                        updateVehicleButtonsUi()
                    }
                }

                override fun onLost(network: Network) {
                    carConnectionManager.isWifiTransportConnected = false
                    carConnectionManager.currentCallbackWifiSsid = null
                    val prevWifi = connectedWifiVehicle
                    connectedWifiVehicle = null
                    if (prevWifi != null && connectedBluetoothVehicle == null && lastFlowCompletedVehicle == prevWifi) {
                        lastFlowCompletedVehicle = null
                    }
                    runOnUiThread {
                        refreshHardwarePills()
                        updateVehicleButtonsUi()
                    }
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    carConnectionManager.isWifiTransportConnected = true
                    runOnUiThread {
                        evaluateWifiVehicleConnection(triggerAutoFlow = true)
                        refreshHardwarePills()
                        updateVehicleButtonsUi()
                    }
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities
                ) {
                    carConnectionManager.isWifiTransportConnected =
                        networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val wifiInfo = networkCapabilities.transportInfo as? WifiInfo
                        carConnectionManager.currentCallbackWifiSsid = cleanSsid(wifiInfo?.ssid)
                    }
                    runOnUiThread {
                        evaluateWifiVehicleConnection(triggerAutoFlow = true)
                        refreshHardwarePills()
                        updateVehicleButtonsUi()
                    }
                }

                override fun onLost(network: Network) {
                    carConnectionManager.isWifiTransportConnected = false
                    carConnectionManager.currentCallbackWifiSsid = null
                    val prevWifi = connectedWifiVehicle
                    connectedWifiVehicle = null
                    if (prevWifi != null && connectedBluetoothVehicle == null && lastFlowCompletedVehicle == prevWifi) {
                        lastFlowCompletedVehicle = null
                    }
                    runOnUiThread {
                        refreshHardwarePills()
                        updateVehicleButtonsUi()
                    }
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
                updateLocalPlayerCardUi(st)
            }
        }
    }

    private fun updateLocalPlayerCardUi(st: PlayerUiState = MusicPlayerService.uiState.value) {
        if (!::cardLocalPlayer.isInitialized) return
        val musicMode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        val shouldShow = st.isActive && (st.isPlaying || musicMode == MODE_FOLDER)
        if (shouldShow) {
            cardLocalPlayer.visibility = View.VISIBLE
            tvPlayerFolder.text = if (st.totalTracks > 0) {
                "${st.folderName} · ${st.currentIndex + 1} / ${st.totalTracks}"
            } else {
                st.folderName
            }
            tvPlayerTrack.text = st.trackTitle
            btnPlayerToggle.setIconResource(
                if (st.isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play
            )
            btnPlayerShuffle.iconTint = ColorStateList.valueOf(
                ContextCompat.getColor(
                    this,
                    if (st.shuffle) R.color.accent_cyan else R.color.text_muted
                )
            )
        } else {
            cardLocalPlayer.visibility = View.GONE
        }
    }

    private fun loadSavedSettings() {
        bindActiveVehicleFields()

        val delaySec = prefs.getInt(KEY_DELAY_SECONDS, 8)
        btnDelayCycle.text = "$delaySec seg"
        switchAutoConnectDetected.isChecked = prefs.getBoolean(KEY_AUTO_CONNECT_DETECTED, true)
        switchAutoConnectOnOpen.isChecked = prefs.getBoolean(KEY_AUTO_CONNECT_ON_OPEN, true)
        switchAutoPlay.isChecked = prefs.getBoolean(KEY_AUTO_PLAY, true)
        switchShuffle.isChecked = prefs.getBoolean(KEY_SHUFFLE, false)
        isBindingPlaylistField = true
        try {
            etPlaylistUrl.setText(prefs.getString(KEY_PLAYLIST_URL, "") ?: "")
        } finally {
            isBindingPlaylistField = false
        }
        validatePlaylistUrlField(showIfValid = false)

        val versionName = AppUpdater.getInstalledVersionName(this)
        val versionCode = AppUpdater.getInstalledVersionCode(this)
        tvAppVersion.text = "AutoCoche v$versionName (build $versionCode) · Buscar actualización"

        val mode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        applyMusicModeUi(mode)
        updateVehicleButtonsUi()
        updateCloudBackupUi()
    }

    private fun switchActiveVehicle(vehicle: VehicleId, announceStatus: Boolean = false) {
        val current = vehicleProfileManager.getActiveVehicle()
        if (current != vehicle) {
            flushEditableFieldsSync()
            vehicleProfileManager.setActiveVehicle(vehicle)
        }
        bindActiveVehicleFields()
        refreshHardwarePills()
        updateVehicleButtonsUi()
        if (announceStatus) {
            tvStatus.text = "Perfil activo: ${vehicle.displayName}"
        }
    }

    private fun bindActiveVehicleFields() {
        val profile = vehicleProfileManager.getActiveProfile()
        tvCarConfigTitle.text = "🚗 CONEXIÓN DEL COCHE · ${profile.id.displayName.uppercase()}"
        updateCarConfigSummary(profile)
        updateProfileTabsUi(profile.id)

        tvSelectedDevice.text = if (profile.btDeviceName.isNotBlank() && profile.btDeviceMac.isNotBlank()) {
            profile.btDeviceName
        } else {
            "Sin elegir para ${profile.id.displayName} (pulsa Elegir)"
        }

        isBindingProfileFields = true
        try {
            etWifiSsid.setText(profile.wifiSsid)
            etWifiPass.setText(profile.wifiPass)
        } finally {
            isBindingProfileFields = false
        }
        clearCarFormErrors()
        updateConnectionModeUi(profile)
        if (profile.requiresWifi) {
            validateWifiPasswordField()
            if (profile.wifiSsid.isNotBlank()) {
                validateWifiSsidField(allowEmpty = true)
            }
        }
        updateWifiSavedStatusUi()
    }

    private fun updateConnectionModeUi(profile: VehicleProfile) {
        val selectedBg = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_blue))
        val idleBg = ColorStateList.valueOf(android.graphics.Color.parseColor("#1E293B"))
        val selectedTxt = android.graphics.Color.WHITE
        val idleTxt = android.graphics.Color.parseColor("#CBD5E1")

        val isWifi = profile.requiresWifi
        btnConnModeWifi.backgroundTintList = if (isWifi) selectedBg else idleBg
        btnConnModeWifi.setTextColor(if (isWifi) selectedTxt else idleTxt)
        btnConnModeUsb.backgroundTintList = if (!isWifi) selectedBg else idleBg
        btnConnModeUsb.setTextColor(if (!isWifi) selectedTxt else idleTxt)

        panelWifiConfig.visibility = if (isWifi) View.VISIBLE else View.GONE
        panelUsbConfigInfo.visibility = if (isWifi) View.GONE else View.VISIBLE

        if (!isWifi) {
            applyInputError(etWifiSsid, tvWifiSsidError, null)
            applyInputError(etWifiPass, tvWifiPassError, null)
        }
    }

    private fun applyInputError(input: EditText, errorView: TextView, errorMsg: String?) {
        if (errorMsg.isNullOrBlank()) {
            input.setBackgroundResource(R.drawable.bg_input)
            errorView.text = ""
            errorView.visibility = View.GONE
        } else {
            input.setBackgroundResource(R.drawable.bg_input_error)
            errorView.text = errorMsg
            errorView.visibility = View.VISIBLE
        }
    }

    private fun clearCarFormErrors() {
        tvBluetoothError.text = ""
        tvBluetoothError.visibility = View.GONE
        applyInputError(etWifiSsid, tvWifiSsidError, null)
        applyInputError(etWifiPass, tvWifiPassError, null)
    }

    private fun validateWifiSsidField(allowEmpty: Boolean = false): Boolean {
        val raw = etWifiSsid.text?.toString().orEmpty()
        val error = if (allowEmpty && raw.isBlank()) null else FormValidator.validateWifiSsid(raw)
        applyInputError(etWifiSsid, tvWifiSsidError, error)
        return error == null
    }

    private fun validateWifiPasswordField(): Boolean {
        val raw = etWifiPass.text?.toString().orEmpty()
        val error = FormValidator.validateWifiPassword(raw)
        applyInputError(etWifiPass, tvWifiPassError, error)
        return error == null
    }

    private fun validatePlaylistUrlField(showIfValid: Boolean = false): Boolean {
        val raw = etPlaylistUrl.text?.toString().orEmpty()
        val error = FormValidator.validatePlaylistUrl(raw)
        applyInputError(etPlaylistUrl, tvPlaylistUrlError, error)
        if (showIfValid && error != null) {
            touchDownShouldCollapseOutside = false
            toggleSection(contentMusicSection, tvMusicArrow, expand = true)
            etPlaylistUrl.requestFocus()
        }
        return error == null
    }

    private fun updateCarConfigSummary(profile: VehicleProfile) {
        if (!profile.requiresWifi) {
            tvCarConfigSummary.text = if (profile.hasBluetooth) {
                "BT: ${profile.btDeviceName.ifBlank { profile.btDeviceMac }} · BT / USB"
            } else {
                "BT / USB (sin Wi-Fi) · Falta Bluetooth"
            }
            return
        }
        val passErr = FormValidator.validateWifiPassword(profile.wifiPass)
        val ssidErr = if (profile.wifiSsid.isNotBlank()) FormValidator.validateWifiSsid(profile.wifiSsid) else null
        tvCarConfigSummary.text = when {
            ssidErr != null -> "⚠️ Nombre Wi-Fi no válido (revisar)"
            passErr != null -> "⚠️ Clave Wi-Fi no válida (revisar)"
            profile.isConfigured -> "BT: ${profile.btDeviceName.ifBlank { profile.btDeviceMac }} · Wi-Fi: ${profile.wifiSsid}"
            profile.hasBluetooth -> "BT: ${profile.btDeviceName.ifBlank { profile.btDeviceMac }} · Falta Wi-Fi"
            profile.hasWifi -> "Wi-Fi: ${profile.wifiSsid} · Falta Bluetooth"
            else -> "Sin configurar (toca para desplegar)"
        }
    }

    private fun updateProfileTabsUi(active: VehicleId) {
        val selectedBg = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.accent_blue))
        val idleBg = ColorStateList.valueOf(android.graphics.Color.parseColor("#1E293B"))
        val selectedTxt = android.graphics.Color.WHITE
        val idleTxt = android.graphics.Color.parseColor("#CBD5E1")

        val isDs4 = active == VehicleId.DS4
        btnProfileTabDs4.backgroundTintList = if (isDs4) selectedBg else idleBg
        btnProfileTabDs4.setTextColor(if (isDs4) selectedTxt else idleTxt)
        btnProfileTab3008.backgroundTintList = if (!isDs4) selectedBg else idleBg
        btnProfileTab3008.setTextColor(if (!isDs4) selectedTxt else idleTxt)
    }

    private fun findPreferredUsbVehicle(): VehicleId? {
        val btVehicle = connectedBluetoothVehicle
        if (btVehicle != null && !vehicleProfileManager.getProfile(btVehicle).requiresWifi) {
            return btVehicle
        }
        val active = vehicleProfileManager.getActiveVehicle()
        if (!vehicleProfileManager.getProfile(active).requiresWifi) {
            return active
        }
        return VehicleId.entries.firstOrNull { !vehicleProfileManager.getProfile(it).requiresWifi }
    }

    private fun getConnectedUsbVehicle(): VehicleId? {
        if (!currentUsbState.isAndroidAutoCable) return null
        return findPreferredUsbVehicle()
    }

    private fun getConnectedVehicle(): VehicleId? {
        return connectedBluetoothVehicle ?: connectedWifiVehicle ?: getConnectedUsbVehicle()
    }

    private fun evaluateUsbCableConnection(triggerAutoFlow: Boolean) {
        val previous = currentUsbState
        val newState = carConnectionManager.getUsbConnectionState()
        currentUsbState = newState

        val justConnectedCable = !previous.isCableConnected && newState.isCableConnected
        val justEnteredAaCable = !previous.isAndroidAutoCable && newState.isAndroidAutoCable
        val justDisconnectedCable = previous.isCableConnected && !newState.isCableConnected

        if (newState.isAndroidAutoCable) {
            val usbVehicle = findPreferredUsbVehicle()
            if (usbVehicle != null && connectedWifiVehicle == null) {
                nearbyDetectedVehicle = usbVehicle
                nearbyDetectionSource = "Cable USB"
                stopBluetoothDiscoverySafely()
                if (vehicleProfileManager.getActiveVehicle() != usbVehicle) {
                    switchActiveVehicle(usbVehicle)
                }
                if (triggerAutoFlow && (justConnectedCable || justEnteredAaCable)) {
                    tvStatus.text = "🔌 ${usbVehicle.displayName} detectado por ${newState.statusDescription} ✓"
                    maybeAutoStartFlowForDetectedVehicle(usbVehicle, source = "Android Auto USB")
                }
            }
        } else if (justConnectedCable && triggerAutoFlow) {
            val btVehicle = connectedBluetoothVehicle
            if (btVehicle != null && !vehicleProfileManager.getProfile(btVehicle).requiresWifi) {
                tvStatus.text = "🔌 ${newState.statusDescription} detectado en ${btVehicle.displayName} ✓"
                maybeAutoStartFlowForDetectedVehicle(btVehicle, source = "Cable USB")
            } else if (!vehicleProfileManager.getActiveProfile().requiresWifi && flowJob?.isActive != true) {
                tvStatus.text = "🔌 ${newState.statusDescription} detectado."
            }
        } else if (justDisconnectedCable) {
            if (nearbyDetectionSource == "Cable USB") {
                nearbyDetectedVehicle = null
                nearbyDetectionSource = null
            }
            if (connectedBluetoothVehicle == null &&
                !vehicleProfileManager.getActiveProfile().requiresWifi &&
                flowJob?.isActive != true
            ) {
                tvStatus.text = "Cable USB desconectado."
            }
        }
    }

    private fun updateVehicleButtonsUi() {
        if (!::vehicleButtonController.isInitialized) return
        vehicleButtonController.render(
            activeVehicle = vehicleProfileManager.getActiveVehicle(),
            connectedVehicle = getConnectedVehicle(),
            connectingVehicle = connectingVehicle,
            connectingLabel = connectingLabel,
            detectedNearbyVehicle = nearbyDetectedVehicle
        )
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleBluetoothAclConnected(device: BluetoothDevice?) {
        if (device == null) return
        val mac = try { device.address } catch (_: SecurityException) { null }
        val name = try { device.name } catch (_: SecurityException) { null }
        val matched = vehicleProfileManager.matchByBluetooth(mac, name) ?: return
        connectedBluetoothVehicle = matched
        nearbyDetectedVehicle = matched
        nearbyDetectionSource = "Bluetooth (${name ?: mac ?: matched.shortLabel})"
        stopBluetoothDiscoverySafely()
        switchActiveVehicle(matched)
        tvStatus.text = "Detectado ${matched.displayName} por Bluetooth ✓"
        maybeAutoStartFlowForDetectedVehicle(matched, source = "Bluetooth")
    }

    @SuppressLint("MissingPermission")
    private fun handleBluetoothNearbyFound(device: BluetoothDevice?) {
        if (device == null) return
        val mac = try { device.address } catch (_: SecurityException) { null }
        val name = try { device.name } catch (_: SecurityException) { null }
        val matched = vehicleProfileManager.matchByBluetooth(mac, name) ?: return
        val label = name?.takeIf { it.isNotBlank() } ?: mac ?: matched.shortLabel
        stopBluetoothDiscoverySafely()
        onNearbyVehicleDetected(matched, "Bluetooth ($label)")
    }

    private fun clearStaleBluetoothConnectionIfNeeded(liveVehicle: VehicleId?) {
        val prev = connectedBluetoothVehicle
        if (prev != null && prev != liveVehicle) {
            if (lastFlowCompletedVehicle == prev) {
                lastFlowCompletedVehicle = null
            }
            if (nearbyDetectedVehicle == prev && nearbyDetectionSource?.startsWith("Bluetooth") == true) {
                nearbyDetectedVehicle = null
                nearbyDetectionSource = null
            }
        }
        connectedBluetoothVehicle = liveVehicle
    }

    @SuppressLint("MissingPermission")
    private fun handleBluetoothAclDisconnected(device: BluetoothDevice?) {
        if (device == null) return
        val mac = try { device.address } catch (_: SecurityException) { null }
        val name = try { device.name } catch (_: SecurityException) { null }
        val matched = vehicleProfileManager.matchByBluetooth(mac, name)
        if (matched != null && connectedBluetoothVehicle == matched) {
            clearStaleBluetoothConnectionIfNeeded(liveVehicle = null)
            tvStatus.text = "${matched.displayName} desconectado."
        }
    }

    private fun evaluateWifiVehicleConnection(triggerAutoFlow: Boolean) {
        val wifiManager = getWifiManager()
        val currentSsid = getCurrentWifiSsid(wifiManager)
        val matched = vehicleProfileManager.matchByWifi(currentSsid)
        val previous = connectedWifiVehicle
        connectedWifiVehicle = matched

        if (matched != null) {
            val changedToMatched = previous != matched
            nearbyDetectedVehicle = matched
            nearbyDetectionSource = "Wi-Fi ($currentSsid)"
            stopBluetoothDiscoverySafely()
            if (vehicleProfileManager.getActiveVehicle() != matched) {
                switchActiveVehicle(matched)
            }
            if (changedToMatched) {
                tvStatus.text = "Detectado ${matched.displayName} por Wi-Fi ($currentSsid) ✓"
                if (triggerAutoFlow) {
                    maybeAutoStartFlowForDetectedVehicle(matched, source = "Wi-Fi")
                }
            }
        } else if (previous != null &&
            nearbyDetectedVehicle == previous &&
            nearbyDetectionSource?.startsWith("Wi-Fi") == true
        ) {
            nearbyDetectedVehicle = null
            nearbyDetectionSource = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun evaluateNearbyWifiVehicles(): Boolean {
        val wifiManager = getWifiManager()
        if (!wifiManager.isWifiEnabled) return false
        val hasLocPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasLocPerm) return false

        val visible = try {
            wifiManager.scanResults
                .mapNotNull { sr ->
                    val ssid = sr.SSID?.trim().orEmpty()
                    if (ssid.isBlank()) null else ssid to sr.level
                }
        } catch (_: Exception) {
            emptyList()
        }
        val best = vehicleProfileManager.matchBestNearbyWifi(visible) ?: return false
        onNearbyVehicleDetected(best.first, "Wi-Fi (${best.second})")
        return true
    }

    private fun onNearbyVehicleDetected(vehicle: VehicleId, sourceLabel: String) {
        val alreadyConnected = getConnectedVehicle()
        if (alreadyConnected != null && alreadyConnected != vehicle) return

        val now = SystemClock.elapsedRealtime()
        if (lastManualSelectionAtMs > 0L && (now - lastManualSelectionAtMs) < 30_000L &&
            vehicleProfileManager.getActiveVehicle() != vehicle
        ) {
            return
        }

        val changed = nearbyDetectedVehicle != vehicle || vehicleProfileManager.getActiveVehicle() != vehicle
        nearbyDetectedVehicle = vehicle
        nearbyDetectionSource = sourceLabel

        if (vehicleProfileManager.getActiveVehicle() != vehicle) {
            switchActiveVehicle(vehicle)
        } else {
            refreshHardwarePills()
            updateVehicleButtonsUi()
        }

        if (changed && flowJob?.isActive != true && alreadyConnected == null) {
            tvStatus.text = "📡 Estás en ${vehicle.displayName} (detectado por $sourceLabel) · Seleccionado automáticamente."
        }

        if (flowJob?.isActive != true) {
            maybeAutoStartFlowForDetectedVehicle(vehicle, source = sourceLabel)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun startNearbyVehicleDetection(forceScan: Boolean) {
        if (flowJob?.isActive == true) return
        if (getConnectedVehicle() != null) return
        if (!vehicleProfileManager.hasAnyConfiguredIdentifier()) return

        val wifiManager = getWifiManager()
        val wifiOn = try { wifiManager.isWifiEnabled } catch (_: Exception) { false }
        val btAdapter = getBluetoothAdapter()
        val btOn = try { btAdapter?.isEnabled == true } catch (_: SecurityException) { false }
        if (!wifiOn && !btOn) return

        // 1. Comprobación instantánea con resultados Wi-Fi ya disponibles en caché
        val foundByCachedWifi = if (wifiOn) evaluateNearbyWifiVehicles() else false
        if (foundByCachedWifi && !forceScan) return

        nearbyScanJob?.cancel()
        nearbyScanJob = lifecycleScope.launch {
            try {
                // 2. Refrescar escaneo de redes Wi-Fi cercanas (detecta el coche sin estar conectado aún)
                if (wifiOn) {
                    try {
                        wifiManager.startScan()
                    } catch (_: Exception) {
                    }
                }

                // 3. Escaneo breve de Bluetooth cercano si BT está activo y aún no hay coche detectado
                val hasScanPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.BLUETOOTH_SCAN
                    ) == PackageManager.PERMISSION_GRANTED
                } else {
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                }

                var startedDiscovery = false
                if (btOn && btAdapter != null && hasScanPerm && getConnectedVehicle() == null && !foundByCachedWifi) {
                    try {
                        if (btAdapter.isDiscovering) btAdapter.cancelDiscovery()
                        startedDiscovery = btAdapter.startDiscovery()
                    } catch (_: Exception) {
                    }
                }

                delay(3000)
                if (wifiOn && getConnectedVehicle() == null) {
                    evaluateNearbyWifiVehicles()
                }

                if (startedDiscovery) {
                    delay(7000)
                    stopBluetoothDiscoverySafely()
                }
            } catch (_: CancellationException) {
                stopBluetoothDiscoverySafely()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBluetoothDiscoverySafely() {
        try {
            val btAdapter = getBluetoothAdapter() ?: return
            val hasScanPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
            if (hasScanPerm && btAdapter.isDiscovering) {
                btAdapter.cancelDiscovery()
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun reconcileConnectedVehiclesOnStart() {
        detectVehiclesJob?.cancel()
        detectVehiclesJob = null

        evaluateWifiVehicleConnection(triggerAutoFlow = false)
        evaluateUsbCableConnection(triggerAutoFlow = false)

        val btAdapter = getBluetoothAdapter()
        val hasBtPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        if (btAdapter == null || !hasBtPerm || !btAdapter.isEnabled ||
            carConnectionManager.areAudioBluetoothProfilesDisconnected(btAdapter)
        ) {
            clearStaleBluetoothConnectionIfNeeded(liveVehicle = null)
            refreshHardwarePills()
            updateVehicleButtonsUi()
            val wifiVehicle = connectedWifiVehicle
            val usbVehicle = getConnectedUsbVehicle()
            if (wifiVehicle != null) {
                if (flowJob?.isActive != true) {
                    maybeAutoStartFlowForDetectedVehicle(wifiVehicle, source = "Wi-Fi")
                }
            } else if (usbVehicle != null) {
                if (flowJob?.isActive != true) {
                    tvStatus.text = "🔌 ${usbVehicle.displayName} detectado por ${currentUsbState.statusDescription} ✓"
                    maybeAutoStartFlowForDetectedVehicle(usbVehicle, source = "Android Auto USB")
                }
            } else {
                startNearbyVehicleDetection(forceScan = false)
                maybeAutoStartOnAppOpen()
            }
            return
        }

        detectVehiclesJob = lifecycleScope.launch {
            val liveBt = carConnectionManager.findConnectedBluetoothVehicle(btAdapter, vehicleProfileManager)
            clearStaleBluetoothConnectionIfNeeded(liveVehicle = liveBt?.first)
            refreshHardwarePills()
            updateVehicleButtonsUi()

            if (liveBt != null) {
                val (matched, label) = liveBt
                nearbyDetectedVehicle = matched
                nearbyDetectionSource = "Bluetooth ($label)"
                stopBluetoothDiscoverySafely()
                if (vehicleProfileManager.getActiveVehicle() != matched) {
                    switchActiveVehicle(matched)
                } else {
                    updateVehicleButtonsUi()
                }
                if (flowJob?.isActive != true) {
                    val usbSuffix = if (!vehicleProfileManager.getProfile(matched).requiresWifi &&
                        currentUsbState.isCableConnected
                    ) {
                        " + ${currentUsbState.statusDescription}"
                    } else {
                        ""
                    }
                    tvStatus.text = "✅ ${matched.displayName} detectado por Bluetooth$usbSuffix · Seleccionado automáticamente."
                    maybeAutoStartFlowForDetectedVehicle(matched, source = "Bluetooth$usbSuffix")
                }
            } else {
                val wifiVehicle = connectedWifiVehicle
                val usbVehicle = getConnectedUsbVehicle()
                if (wifiVehicle != null) {
                    if (flowJob?.isActive != true) {
                        maybeAutoStartFlowForDetectedVehicle(wifiVehicle, source = "Wi-Fi")
                    }
                } else if (usbVehicle != null) {
                    if (flowJob?.isActive != true) {
                        tvStatus.text = "🔌 ${usbVehicle.displayName} detectado por ${currentUsbState.statusDescription} ✓"
                        maybeAutoStartFlowForDetectedVehicle(usbVehicle, source = "Android Auto USB")
                    }
                } else {
                    startNearbyVehicleDetection(forceScan = false)
                    maybeAutoStartOnAppOpen()
                }
            }
        }
    }

    private fun canAutoStartVehicleFlow(
        vehicle: VehicleId,
        respectManualSelectionCooldown: Boolean
    ): Boolean {
        if (flowJob?.isActive == true) return false
        val now = SystemClock.elapsedRealtime()
        if (respectManualSelectionCooldown &&
            lastManualSelectionAtMs > 0L &&
            (now - lastManualSelectionAtMs) < 30_000L &&
            vehicleProfileManager.getActiveVehicle() != vehicle
        ) {
            return false
        }
        if (lastCancelledVehicle == vehicle && (now - lastCancelledAtMs) < 120_000L) {
            return false
        }
        if (lastFlowCompletedVehicle == vehicle && (now - lastFlowCompletedAtMs) < 90_000L) {
            return false
        }
        if (lastAutoTriggeredVehicle == vehicle && (now - lastAutoTriggeredAtMs) < 20_000L) {
            return false
        }
        val profile = vehicleProfileManager.getProfile(vehicle)
        if (!profile.isConfigured) {
            updateVehicleButtonsUi()
            return false
        }
        if (requiredPermissions().isNotEmpty()) {
            updateVehicleButtonsUi()
            return false
        }
        return true
    }

    private fun maybeAutoStartFlowForDetectedVehicle(vehicle: VehicleId, source: String) {
        if (suppressAutoConnectForShare) return
        if (!prefs.getBoolean(KEY_AUTO_CONNECT_DETECTED, true)) return
        if (!canAutoStartVehicleFlow(vehicle, respectManualSelectionCooldown = true)) return
        lastAutoTriggeredVehicle = vehicle
        lastAutoTriggeredAtMs = SystemClock.elapsedRealtime()
        tvStatus.text = "🚗 ${vehicle.displayName} detectado ($source) · Conectando automáticamente..."
        startFullCarSequence(vehicle)
    }

    private fun maybeAutoStartOnAppOpen() {
        if (suppressAutoConnectForShare) return
        if (!prefs.getBoolean(KEY_AUTO_CONNECT_ON_OPEN, true)) return
        val vehicle = vehicleProfileManager.getActiveVehicle()
        val profile = vehicleProfileManager.getProfile(vehicle)
        val alreadyConnected = if (profile.requiresWifi) {
            connectedBluetoothVehicle == vehicle && connectedWifiVehicle == vehicle
        } else {
            connectedBluetoothVehicle == vehicle
        }
        if (alreadyConnected) return
        if (!canAutoStartVehicleFlow(vehicle, respectManualSelectionCooldown = false)) return
        lastAutoTriggeredVehicle = vehicle
        lastAutoTriggeredAtMs = SystemClock.elapsedRealtime()
        tvStatus.text = "🚗 Conectando automáticamente con ${vehicle.displayName} al abrir la app..."
        startFullCarSequence(vehicle)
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
        updateActiveMusicSummary()
        updateLocalPlayerCardUi()
    }

    private fun updateActiveMusicSummary() {
        val mode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        val summary = if (mode == MODE_FOLDER) {
            val fName = prefs.getString(KEY_FOLDER_NAME, null)
            if (!fName.isNullOrBlank()) "📁 $fName" else "📁 Elige carpeta"
        } else {
            val aName = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
            val pName = prefs.getString(KEY_PLAYLIST_NAME, "")?.trim().orEmpty()
            val pUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim().orEmpty()
            if (pUrl.isNotBlank() && pName.isNotBlank()) {
                "🎵 $aName · $pName"
            } else {
                "🎵 $aName"
            }
        }
        tvActiveMusicSummary.text = summary
        if (::tvMusicSectionSummary.isInitialized) {
            tvMusicSectionSummary.text = summary
        }
    }

    private fun setSettingsDrawerVisible(visible: Boolean, animate: Boolean = true) {
        if (!::panelSettingsDrawer.isInitialized || !::btnToggleSettings.isInitialized) return
        if (visible) {
            btnToggleSettings.text = "⚙️ Ocultar ajustes ▴"
            if (panelSettingsDrawer.visibility == View.VISIBLE) return
            if (animate) {
                try {
                    TransitionManager.beginDelayedTransition(rootMainContainer)
                } catch (_: Exception) {
                }
            }
            touchDownShouldCollapseOutside = false
            panelSettingsDrawer.visibility = View.VISIBLE
            sectionChangeSeq++
        } else {
            btnToggleSettings.text = "⚙️ Ajustes ▾"
            if (panelSettingsDrawer.visibility != View.VISIBLE) return
            if (animate) {
                try {
                    TransitionManager.beginDelayedTransition(rootMainContainer)
                } catch (_: Exception) {
                }
            }
            if (::collapsibleSections.isInitialized) {
                collapsibleSections.forEach { collapseSectionImmediate(it) }
            }
            hideSoftKeyboardIfFocusedInside(panelSettingsDrawer)
            panelSettingsDrawer.visibility = View.GONE
            sectionChangeSeq++
        }
    }

    private fun toggleSection(content: View, arrow: TextView, expand: Boolean? = null) {
        val drawerHidden = ::panelSettingsDrawer.isInitialized && panelSettingsDrawer.visibility != View.VISIBLE
        val shouldExpand = expand ?: (drawerHidden || content.visibility != View.VISIBLE)
        val otherOpenSections = if (::collapsibleSections.isInitialized && shouldExpand) {
            collapsibleSections.filter { it.content !== content && it.content.visibility == View.VISIBLE }
        } else {
            emptyList()
        }
        if ((content.visibility == View.VISIBLE) == shouldExpand &&
            otherOpenSections.isEmpty() &&
            !(shouldExpand && drawerHidden)
        ) {
            return
        }

        try {
            TransitionManager.beginDelayedTransition(rootMainContainer)
        } catch (_: Exception) {
        }

        if (shouldExpand && drawerHidden) {
            panelSettingsDrawer.visibility = View.VISIBLE
            if (::btnToggleSettings.isInitialized) {
                btnToggleSettings.text = "⚙️ Ocultar ajustes ▴"
            }
        }

        otherOpenSections.forEach { collapseSectionImmediate(it) }

        if (shouldExpand) {
            touchDownShouldCollapseOutside = false
            content.visibility = View.VISIBLE
            arrow.animate().rotation(90f).setDuration(180L).start()
        } else {
            val targetSection = if (::collapsibleSections.isInitialized) {
                collapsibleSections.firstOrNull { it.content === content }
            } else {
                null
            }
            if (targetSection != null) {
                collapseSectionImmediate(targetSection)
            } else {
                hideSoftKeyboardIfFocusedInside(content)
                content.visibility = View.GONE
                arrow.animate().rotation(0f).setDuration(180L).start()
            }
        }
        sectionChangeSeq++
    }

    private fun collapseSectionImmediate(section: CollapsibleSection) {
        if (section.content.visibility != View.VISIBLE) return
        hideSoftKeyboardIfFocusedInside(section.content)
        section.content.visibility = View.GONE
        section.arrow.animate().rotation(0f).setDuration(180L).start()
        if (section.content === contentMusicSection && expandedPlaylistsAppPkg != null) {
            expandedPlaylistsAppPkg = null
            renderQuickMusicButtons()
        }
    }

    private fun collapseAllSections(exceptCard: View? = null) {
        if (!::collapsibleSections.isInitialized) return
        val toCollapse = collapsibleSections.filter {
            it.card !== exceptCard && it.content.visibility == View.VISIBLE
        }
        if (toCollapse.isEmpty()) return
        try {
            TransitionManager.beginDelayedTransition(rootMainContainer)
        } catch (_: Exception) {
        }
        toCollapse.forEach { collapseSectionImmediate(it) }
        sectionChangeSeq++
    }

    private fun hideSoftKeyboardIfFocusedInside(container: View) {
        val focused = currentFocus ?: return
        var current: Any? = focused
        var isInside = false
        while (current is View) {
            if (current === container) {
                isInside = true
                break
            }
            current = current.parent
        }
        if (isInside) {
            focused.clearFocus()
            try {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(focused.windowToken, 0)
            } catch (_: Exception) {
            }
        }
    }

    private fun isPointInsideView(view: View, rawX: Float, rawY: Float): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val x = rawX.toInt()
        val y = rawY.toInt()
        return x >= loc[0] && x <= loc[0] + view.width && y >= loc[1] && y <= loc[1] + view.height
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::collapsibleSections.isInitialized) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val isDrawerVisible =
                        ::panelSettingsDrawer.isInitialized && panelSettingsDrawer.visibility == View.VISIBLE
                    val openSection = collapsibleSections.firstOrNull { it.content.visibility == View.VISIBLE }
                    if (!isDrawerVisible && openSection == null) {
                        touchDownShouldCollapseOutside = false
                    } else {
                        touchDownX = ev.rawX
                        touchDownY = ev.rawY
                        touchDownSectionSeq = sectionChangeSeq
                        val insideDrawer =
                            isDrawerVisible && isPointInsideView(panelSettingsDrawer, ev.rawX, ev.rawY)
                        val insideOpenCard =
                            openSection != null && isPointInsideView(openSection.card, ev.rawX, ev.rawY)
                        val insideToggleBtn =
                            ::btnToggleSettings.isInitialized && isPointInsideView(btnToggleSettings, ev.rawX, ev.rawY)
                        val insideMusicSummaryPill = isPointInsideView(tvActiveMusicSummary, ev.rawX, ev.rawY)
                        touchDownShouldCollapseOutside =
                            !insideDrawer && !insideOpenCard && !insideToggleBtn && !insideMusicSummaryPill
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    touchDownShouldCollapseOutside = false
                }
            }
        }

        val handled = super.dispatchTouchEvent(ev)

        if (::collapsibleSections.isInitialized &&
            ev.actionMasked == MotionEvent.ACTION_UP &&
            touchDownShouldCollapseOutside
        ) {
            touchDownShouldCollapseOutside = false
            val distance = hypot((ev.rawX - touchDownX).toDouble(), (ev.rawY - touchDownY).toDouble())
            val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
            if (distance <= touchSlop && sectionChangeSeq == touchDownSectionSeq) {
                setSettingsDrawerVisible(false)
            }
        }

        return handled
    }

    private fun onVehicleButtonClicked(vehicle: VehicleId) {
        suppressAutoConnectForShare = false
        if (flowJob?.isActive == true) {
            if (connectingVehicle == vehicle) return
            flowJob?.cancel()
        }
        switchActiveVehicle(vehicle)
        ensurePermissionsAndRun {
            val profile = vehicleProfileManager.getProfile(vehicle)
            when {
                !profile.hasBluetooth -> {
                    tvStatus.text = "Primero elige el dispositivo Bluetooth de tu ${vehicle.displayName}."
                    showPairedDevicesPicker(vehicle = vehicle, startAfterPick = true)
                }
                profile.requiresWifi && !profile.hasWifi -> {
                    tvStatus.text = "Primero elige o escribe la red Wi-Fi concreta de tu ${vehicle.displayName}."
                    showWifiNetworksPicker(vehicle = vehicle, startAfterPick = true)
                }
                else -> {
                    startFullCarSequence(vehicle)
                }
            }
        }
    }

    private fun setupListeners() {
        btnVehicleDs4.setOnClickListener { onVehicleButtonClicked(VehicleId.DS4) }
        btnVehicle3008.setOnClickListener { onVehicleButtonClicked(VehicleId.PEUGEOT_3008) }
        btnEnableLocation.setOnClickListener { openLocationSettings() }
        pillWifi.setOnClickListener {
            val activeProfile = vehicleProfileManager.getActiveProfile()
            if (!activeProfile.requiresWifi) {
                toggleSection(contentCarConfigSection, tvCarConfigArrow, expand = true)
                val usbInfo = if (currentUsbState.isCableConnected) {
                    "${currentUsbState.statusDescription} detectado ✓. "
                } else {
                    ""
                }
                Toast.makeText(
                    this,
                    "${activeProfile.id.displayName}: ${usbInfo}usa Bluetooth / USB (sin Wi-Fi). Puedes cambiarlo aquí si instalas un adaptador.",
                    Toast.LENGTH_LONG
                ).show()
            } else if (!isLocationEnabled() && getWifiManager().isWifiEnabled) {
                openLocationSettings()
            } else {
                openQuickWifiPanel()
            }
        }

        // Desplegables de la pantalla principal
        btnToggleSettings.setOnClickListener {
            setSettingsDrawerVisible(panelSettingsDrawer.visibility != View.VISIBLE)
        }
        headerMusicSection.setOnClickListener { toggleSection(contentMusicSection, tvMusicArrow) }
        tvActiveMusicSummary.setOnClickListener { toggleSection(contentMusicSection, tvMusicArrow) }
        btnQuickPlayMusic.setOnClickListener { quickLaunchActiveMusic() }
        btnQuickPlayMusic.setOnLongClickListener {
            val mode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
            if (mode == MODE_APP) {
                val pkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
                val name = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
                showPlaylistPickerForApp(pkg, name, launchAfterPick = true)
                true
            } else {
                false
            }
        }
        btnManagePlaylists.setOnClickListener {
            val pkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
            val name = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
            showPlaylistPickerForApp(pkg, name, launchAfterPick = false)
        }
        headerCarConfigSection.setOnClickListener { toggleSection(contentCarConfigSection, tvCarConfigArrow) }
        headerBackupSection.setOnClickListener { toggleSection(contentBackupSection, tvBackupArrow) }
        tvAppVersion.setOnClickListener {
            if (updateJob?.isActive == true) return@setOnClickListener
            cardAutoUpdate.visibility = View.VISIBLE
            checkForAppUpdate(silent = false, autoInstall = true)
        }

        btnProfileTabDs4.setOnClickListener {
            lastManualSelectionAtMs = SystemClock.elapsedRealtime()
            switchActiveVehicle(VehicleId.DS4, announceStatus = true)
        }
        btnProfileTab3008.setOnClickListener {
            lastManualSelectionAtMs = SystemClock.elapsedRealtime()
            switchActiveVehicle(VehicleId.PEUGEOT_3008, announceStatus = true)
        }

        btnCancel.setOnClickListener {
            lastCancelledVehicle = connectingVehicle ?: vehicleProfileManager.getActiveVehicle()
            lastCancelledAtMs = SystemClock.elapsedRealtime()
            flowJob?.cancel()
            resetVehicleButtonsAfterFlow("Secuencia cancelada.")
        }

        // Añadir nueva app o nueva carpeta a los botones rápidos (compartido entre ambos vehículos)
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

        // Controles del mini reproductor (instancia compartida MusicPlayerService)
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

        // Conexión coche (aplica siempre sobre el perfil activo: DS4 o Peugeot 3008)
        btnPickDevice.setOnClickListener {
            val active = vehicleProfileManager.getActiveVehicle()
            ensurePermissionsAndRun {
                showPairedDevicesPicker(vehicle = active, startAfterPick = false)
            }
        }

        btnConnModeWifi.setOnClickListener {
            val active = vehicleProfileManager.getActiveVehicle()
            vehicleProfileManager.saveConnectionMode(active, VehicleConnectionMode.WIFI_ADAPTER)
            bindActiveVehicleFields()
            evaluateWifiVehicleConnection(triggerAutoFlow = false)
            refreshHardwarePills()
            updateVehicleButtonsUi()
            tvStatus.text = "${active.displayName}: modo BT + Wi-Fi."
        }

        btnConnModeUsb.setOnClickListener {
            val active = vehicleProfileManager.getActiveVehicle()
            vehicleProfileManager.saveConnectionMode(active, VehicleConnectionMode.BT_OR_USB)
            bindActiveVehicleFields()
            evaluateWifiVehicleConnection(triggerAutoFlow = false)
            refreshHardwarePills()
            updateVehicleButtonsUi()
            tvStatus.text = "${active.displayName}: modo BT / USB (sin Wi-Fi)."
        }

        btnPickWifi.setOnClickListener {
            val active = vehicleProfileManager.getActiveVehicle()
            ensurePermissionsAndRun {
                showWifiNetworksPicker(vehicle = active, startAfterPick = false)
            }
        }

        btnSaveWifiSystem.setOnClickListener {
            val active = vehicleProfileManager.getActiveVehicle()
            ensurePermissionsAndRun {
                val ssid = getConfiguredWifiSsid(active)
                val pass = getConfiguredWifiPass(active)
                val ssidOk = validateWifiSsidField(allowEmpty = false)
                val passOk = validateWifiPasswordField()
                if (!ssidOk || !passOk) {
                    toggleSection(contentCarConfigSection, tvCarConfigArrow, expand = true)
                    val msg = if (!ssidOk) {
                        etWifiSsid.requestFocus()
                        FormValidator.validateWifiSsid(ssid)
                    } else {
                        etWifiPass.requestFocus()
                        FormValidator.validateWifiPassword(pass)
                    }
                    tvStatus.text = "⚠️ ${msg ?: "Revisa los datos Wi-Fi antes de guardar."}"
                    Toast.makeText(this, msg ?: "Revisa los campos marcados en rojo.", Toast.LENGTH_LONG).show()
                    return@ensurePermissionsAndRun
                }
                vehicleProfileManager.saveWifi(active, ssid, pass, sync = true)
                registerWifiSuggestion(getWifiManager(), ssid, pass)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val launched = launchSaveWifiToSystem(active, ssid, pass)
                    if (!launched) {
                        Toast.makeText(
                            this,
                            "No se pudo abrir el diálogo del sistema. Se usará sugerencia automática.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    tryLegacyWifiConnect(getWifiManager(), ssid, pass)
                    vehicleProfileManager.markWifiSavedInSystem(active, ssid, pass)
                    updateWifiSavedStatusUi()
                    tvStatus.text = "Red Wi-Fi '$ssid' guardada para ${active.displayName} ✓"
                }
            }
        }

        etWifiSsid.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isBindingProfileFields) return
                val active = vehicleProfileManager.getActiveVehicle()
                vehicleProfileManager.saveWifiSsid(active, s?.toString()?.trim() ?: "")
                validateWifiSsidField(allowEmpty = true)
                updateWifiSavedStatusUi()
                updateCarConfigSummary(vehicleProfileManager.getProfile(active))
                evaluateWifiVehicleConnection(triggerAutoFlow = false)
                refreshHardwarePills()
                updateVehicleButtonsUi()
            }
        })

        etWifiPass.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isBindingProfileFields) return
                val active = vehicleProfileManager.getActiveVehicle()
                vehicleProfileManager.saveWifiPass(active, s?.toString() ?: "")
                validateWifiPasswordField()
                updateWifiSavedStatusUi()
                updateCarConfigSummary(vehicleProfileManager.getProfile(active))
            }
        })

        btnDelayCycle.setOnClickListener {
            val current = prefs.getInt(KEY_DELAY_SECONDS, 8)
            val idx = DELAY_OPTIONS.indexOf(current)
            val next = DELAY_OPTIONS[(idx + 1) % DELAY_OPTIONS.size]
            prefs.edit().putInt(KEY_DELAY_SECONDS, next).apply()
            btnDelayCycle.text = "$next seg"
        }

        switchAutoConnectDetected.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_AUTO_CONNECT_DETECTED, isChecked).apply()
        }

        switchAutoConnectOnOpen.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(KEY_AUTO_CONNECT_ON_OPEN, isChecked).apply()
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
                if (isBindingPlaylistField) return
                val url = s?.toString()?.trim() ?: ""
                val activePkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
                val matchedName = getSavedPlaylists()
                    .firstOrNull { (it.appPkg == activePkg || it.appPkg.isBlank()) && it.url == url }
                    ?.name ?: ""
                prefs.edit()
                    .putString(KEY_PLAYLIST_URL, url)
                    .putString(KEY_PLAYLIST_NAME, matchedName)
                    .apply()
                saveActivePlaylistForApp(activePkg, matchedName, url)
                validatePlaylistUrlField(showIfValid = false)
                updateActiveMusicSummary()
                renderQuickMusicButtons()
            }
        })

        btnCheckUpdate.setOnClickListener {
            if (updateJob?.isActive == true) return@setOnClickListener
            val readyUpdate = availableUpdate
            if (readyUpdate != null) {
                downloadAndInstallUpdate(readyUpdate)
            } else {
                checkForAppUpdate(silent = false, autoInstall = true)
            }
        }

        btnCloudSetup.setOnClickListener {
            showCloudSetupDialog()
        }

        btnCloudSettings.setOnClickListener {
            showCloudSetupDialog()
        }

        btnCloudPasteInvite.setOnClickListener {
            val clipText = readClipboardText()
            val invite = CloudBackupCodec.decodeInviteLink(clipText)
            if (invite != null) {
                showCloudSetupDialog(prefillInvite = invite)
            } else {
                Toast.makeText(
                    this,
                    "No había una invitación en el portapapeles. Pégala o rellena los datos.",
                    Toast.LENGTH_LONG
                ).show()
                showCloudSetupDialog()
            }
        }

        btnCloudUpload.setOnClickListener {
            performCloudUpload(silent = false)
        }

        btnCloudRestore.setOnClickListener {
            openCloudRestorePicker()
        }

        btnCloudInvite.setOnClickListener {
            showCloudInviteDialog()
        }

        switchCloudAutoBackup.setOnCheckedChangeListener { _, isChecked ->
            if (isBindingCloudUi) return@setOnCheckedChangeListener
            prefs.edit().putBoolean(KEY_CLOUD_AUTO_BACKUP, isChecked).apply()
            updateCloudBackupUi()
            if (isChecked && getCloudConfig().isConfigured && prefs.getBoolean(KEY_CLOUD_DIRTY, false)) {
                scheduleAutoCloudBackup(delayMs = 1500L)
            }
        }

        btnExportConfig.setOnClickListener {
            flushEditableFieldsSync()
            exportConfigLauncher.launch("AutoCoche-ajustes.json")
        }

        btnImportConfig.setOnClickListener {
            importConfigLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }

        btnShareBackupConfig.setOnClickListener {
            shareBackupFileViaChooser()
        }
    }

    private fun canInstallUnknownApps(): Boolean {
        return try {
            packageManager.canRequestPackageInstalls()
        } catch (_: Exception) {
            true
        }
    }

    private fun checkForAppUpdate(silent: Boolean, autoInstall: Boolean = true) {
        updateJob?.cancel()
        lastUpdateCheckAtMs = SystemClock.elapsedRealtime()
        updateJob = lifecycleScope.launch {
            if (!silent) {
                cardAutoUpdate.visibility = View.VISIBLE
                btnCheckUpdate.isEnabled = false
                tvUpdateStatus.text = "Comprobando si hay una versión nueva..."
                tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            }

            when (val res = AppUpdater.checkForUpdate(this@MainActivity)) {
                is UpdateCheckResult.Available -> {
                    availableUpdate = res.info
                    cardAutoUpdate.visibility = View.VISIBLE
                    val notesSuffix = if (res.info.notes.isNotBlank()) "\n${res.info.notes}" else ""
                    tvUpdateStatus.text = "✨ Nueva versión v${res.info.versionName} (build ${res.info.versionCode}) disponible.$notesSuffix"
                    tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
                    btnCheckUpdate.text = "Instalar v${res.info.versionName}"
                    btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(this@MainActivity, R.color.accent_green)
                    )
                    btnCheckUpdate.setTextColor(android.graphics.Color.parseColor("#052E16"))
                    btnCheckUpdate.isEnabled = true

                    // Descarga e inicia la actualización automáticamente si no hay una conexión de coche en marcha
                    if (autoInstall &&
                        autoUpdateAttemptedCode != res.info.versionCode &&
                        flowJob?.isActive != true
                    ) {
                        autoUpdateAttemptedCode = res.info.versionCode
                        downloadAndInstallUpdate(res.info)
                    }
                    return@launch
                }
                is UpdateCheckResult.UpToDate -> {
                    availableUpdate = null
                    tvAppVersion.text = "AutoCoche v${res.currentVersionName} (build ${res.currentVersionCode}) · Al día ✓"
                    if (silent) {
                        cardAutoUpdate.visibility = View.GONE
                    } else {
                        cardAutoUpdate.visibility = View.VISIBLE
                        tvUpdateStatus.text = "✅ Tienes la última versión (v${res.currentVersionName}, build ${res.currentVersionCode})."
                        tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
                    }
                    resetUpdateButtonStyle()
                }
                is UpdateCheckResult.Error -> {
                    if (silent) {
                        cardAutoUpdate.visibility = View.GONE
                    } else {
                        cardAutoUpdate.visibility = View.VISIBLE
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
        cardAutoUpdate.visibility = View.VISIBLE

        val cachedApk = downloadedUpdateApk
        if (downloadedUpdateCode == info.versionCode && cachedApk != null && cachedApk.exists()) {
            flushEditableFieldsSync()
            proceedToInstallVerifiedApk(cachedApk, info)
            return
        }

        updateJob = lifecycleScope.launch {
            btnCheckUpdate.isEnabled = false
            tvUpdateStatus.text = "⬇️ Actualización automática: descargando v${info.versionName}... 0%"
            tvUpdateStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_cyan))

            val download = AppUpdater.downloadAndVerifyApk(this@MainActivity, info) { pct ->
                runOnUiThread {
                    tvUpdateStatus.text = "⬇️ Actualización automática: descargando v${info.versionName}... $pct%"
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

                    downloadedUpdateApk = download.apkFile
                    downloadedUpdateCode = info.versionCode
                    proceedToInstallVerifiedApk(download.apkFile, info)
                }
            }
        }
    }

    private fun proceedToInstallVerifiedApk(apkFile: File, info: UpdateInfo) {
        if (!canInstallUnknownApps()) {
            pendingUpdateApkFile = apkFile
            tvUpdateStatus.text = "v${info.versionName} lista. Activa 'Permitir desde esta fuente' para instalar."
            tvUpdateStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
            AlertDialog.Builder(this)
                .setTitle("Permiso para actualización automática")
                .setMessage(
                    "Activa 'Permitir desde esta fuente' para AutoCoche y vuelve atrás: la versión v${info.versionName} se instalará automáticamente."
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
                            this,
                            "No se pudo abrir el ajuste de apps desconocidas.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                .setNegativeButton("Más tarde", null)
                .show()
            return
        }

        launchApkInstaller(apkFile)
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
            val activeProfile = vehicleProfileManager.getActiveProfile()
            val active = activeProfile.id
            val ssid = etWifiSsid.text?.toString()?.trim() ?: ""
            val pass = etWifiPass.text?.toString() ?: VehicleProfileManager.DEFAULT_WIFI_PASS
            val playlist = etPlaylistUrl.text?.toString()?.trim() ?: ""
            val activePkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
            val existingUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim() ?: ""
            val playlistName = if (playlist == existingUrl) {
                prefs.getString(KEY_PLAYLIST_NAME, "")?.trim() ?: ""
            } else {
                getSavedPlaylists()
                    .firstOrNull { (it.appPkg == activePkg || it.appPkg.isBlank()) && it.url == playlist }
                    ?.name ?: ""
            }
            if (activeProfile.requiresWifi) {
                vehicleProfileManager.saveWifi(active, ssid, pass, sync = true)
            }
            prefs.edit()
                .putString(KEY_PLAYLIST_URL, playlist)
                .putString(KEY_PLAYLIST_NAME, playlistName)
                .commit()
            saveActivePlaylistForApp(activePkg, playlistName, playlist)
        } catch (_: Exception) {
        }
    }

    private fun maybeAutoDetectCarWifi() {
        val activeProfile = vehicleProfileManager.getActiveProfile()
        if (!activeProfile.requiresWifi) return
        val active = activeProfile.id
        if (getConfiguredWifiSsid(active).isNotBlank()) return
        val wifiManager = getWifiManager()
        val current = getCurrentWifiSsid(wifiManager) ?: return
        if (vehicleProfileManager.matchByWifi(current) != null) return
        val lower = current.lowercase()
        val looksLikeCar = lower.contains("car") ||
            lower.contains("auto") ||
            lower.contains("smeg") ||
            lower.contains("carlink") ||
            lower.contains("box")
        if (looksLikeCar) {
            isBindingProfileFields = true
            try {
                etWifiSsid.setText(current)
            } finally {
                isBindingProfileFields = false
            }
            vehicleProfileManager.saveWifi(active, current, getConfiguredWifiPass(active), sync = true)
            updateWifiSavedStatusUi()
            tvStatus.text = "Red Wi-Fi detectada automáticamente para ${active.displayName}: $current"
        }
    }

    private fun exportSettingsToUri(uri: Uri) {
        try {
            val json = backupManager.exportToJson()
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toString(2).toByteArray(Charsets.UTF_8))
            }
            tvStatus.text = "✅ Copia de seguridad guardada (DS4, 3008 y música)."
            Toast.makeText(this, "Ajustes exportados correctamente.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo exportar: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importSettingsFromUri(uri: Uri) {
        try {
            val content = readBackupJsonFromUri(uri)
            backupManager.unwrapBackupJson(content)
            showImportModeDialog(
                sourceTitle = "Archivo importado",
                rawJson = content,
                isOtherPerson = false,
                fromCloudOwnProfile = false
            )
        } catch (e: Exception) {
            Toast.makeText(this, "Archivo no válido: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleSharedBackupFileUri(uri: Uri) {
        try {
            val content = readBackupJsonFromUri(uri)
            backupManager.unwrapBackupJson(content)
            toggleSection(contentBackupSection, tvBackupArrow, expand = true)
            showImportModeDialog(
                sourceTitle = "Copia recibida",
                rawJson = content,
                isOtherPerson = false,
                fromCloudOwnProfile = false
            )
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "No se pudo abrir la copia recibida: ${e.localizedMessage ?: "archivo no válido"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun readBackupJsonFromUri(uri: Uri): String {
        val bytes = contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(MAX_CLOUD_JSON_BYTES + 1)
            var total = 0
            while (total < buffer.size) {
                val read = input.read(buffer, total, buffer.size - total)
                if (read <= 0) break
                total += read
            }
            if (total > MAX_CLOUD_JSON_BYTES) {
                throw IllegalArgumentException("El archivo supera el límite de 512 KB.")
            }
            buffer.copyOf(total)
        } ?: throw IllegalStateException("Archivo vacío")
        val content = String(bytes, Charsets.UTF_8)
        if (content.isBlank()) throw IllegalStateException("Archivo vacío")
        return content
    }

    private fun shareBackupFileViaChooser() {
        flushEditableFieldsSync()
        try {
            val json = backupManager.exportToJson()
            val backupsDir = File(cacheDir, "backups").apply { mkdirs() }
            backupsDir.listFiles()?.forEach { old ->
                try {
                    old.delete()
                } catch (_: Exception) {
                }
            }
            val config = getCloudConfig()
            val suffix = if (config.isConfigured) config.profileId else "ajustes"
            val outFile = File(backupsDir, "AutoCoche-$suffix.json")
            outFile.writeText(json.toString(2), Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", outFile)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Copia de seguridad AutoCoche")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Compartir copia de AutoCoche"))
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "No se pudo compartir la copia: ${e.localizedMessage}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun readClipboardText(): String? {
        return try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (_: Exception) {
        }
    }

    private fun getCloudConfig(): CloudConfig {
        return CloudConfig(
            scriptUrl = prefs.getString(KEY_CLOUD_URL, "")?.trim().orEmpty(),
            secret = prefs.getString(KEY_CLOUD_SECRET, "")?.trim().orEmpty(),
            profileName = prefs.getString(KEY_CLOUD_PROFILE_NAME, "")?.trim().orEmpty(),
            autoBackup = prefs.getBoolean(KEY_CLOUD_AUTO_BACKUP, true)
        )
    }

    private fun updateCloudBackupUi(syncingMessage: String? = null) {
        if (!::tvCloudBackupStatus.isInitialized) return
        val config = getCloudConfig()
        if (!config.isConfigured) {
            panelCloudUnconfigured.visibility = View.VISIBLE
            panelCloudConfigured.visibility = View.GONE
            tvBackupSectionSummary.text = "Exportar, compartir o activar nube Drive"
            tvCloudBackupStatus.text = syncingMessage ?: "☁️ Nube Google Drive: sin configurar"
            tvCloudBackupStatus.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            return
        }

        panelCloudUnconfigured.visibility = View.GONE
        panelCloudConfigured.visibility = View.VISIBLE
        isBindingCloudUi = true
        try {
            switchCloudAutoBackup.isChecked = config.autoBackup
        } finally {
            isBindingCloudUi = false
        }

        val lastAt = prefs.getLong(KEY_CLOUD_LAST_SYNC_AT, 0L)
        val lastSummary = prefs.getString(KEY_CLOUD_LAST_SYNC_SUMMARY, "")?.trim().orEmpty()
        val isDirty = prefs.getBoolean(KEY_CLOUD_DIRTY, false)
        val timeText = CloudBackupCodec.formatSyncTimestamp(lastAt)

        tvBackupSectionSummary.text = "☁️ Drive · ${config.profileName} ($timeText)"

        if (!syncingMessage.isNullOrBlank()) {
            tvCloudBackupStatus.text = syncingMessage
            tvCloudBackupStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_cyan))
            return
        }

        if (isDirty) {
            val detail = if (lastSummary.isNotBlank()) "Última: $timeText ($lastSummary)" else "Sin subida aún"
            tvCloudBackupStatus.text = "☁️ Perfil: ${config.profileName} · Cambios pendientes por subir\n$detail"
            tvCloudBackupStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
        } else if (lastAt > 0L) {
            val summarySuffix = if (lastSummary.isNotBlank()) "\n$lastSummary" else ""
            tvCloudBackupStatus.text = "✅ Drive (${config.profileName}) · $timeText$summarySuffix"
            tvCloudBackupStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
        } else {
            tvCloudBackupStatus.text = "☁️ Drive conectado (${config.profileName}) · Pulsa Subir para guardar tu copia"
            tvCloudBackupStatus.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
        }
    }

    private fun scheduleAutoCloudBackup(delayMs: Long) {
        cloudAutoBackupJob?.cancel()
        cloudAutoBackupJob = lifecycleScope.launch {
            delay(delayMs)
            performCloudUpload(silent = true)
        }
    }

    private fun performCloudUpload(silent: Boolean) {
        val config = getCloudConfig()
        if (!config.isConfigured) {
            if (!silent) {
                showCloudSetupDialog()
            }
            return
        }
        if (isRestoringBackup) return
        if (cloudSyncJob?.isActive == true) {
            if (!silent) {
                Toast.makeText(this, "Ya hay una sincronización con Drive en curso.", Toast.LENGTH_SHORT).show()
            }
            return
        }

        if (!silent) {
            cloudAutoBackupJob?.cancel()
            flushEditableFieldsSync()
            cloudAutoBackupJob?.cancel()
        }

        cloudSyncJob = lifecycleScope.launch {
            val backupJson = backupManager.exportToJson()
            val (vehicles, playlists, apps) = backupManager.getBackupSummary()
            val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            val appVersion = "v${AppUpdater.getInstalledVersionName(this@MainActivity)}"

            btnCloudUpload.isEnabled = false
            btnCloudRestore.isEnabled = false
            updateCloudBackupUi("⏳ Subiendo copia de ${config.profileName} a Drive...")
            try {
                val result = CloudBackupClient.upload(
                    config = config,
                    backupJson = backupJson,
                    deviceName = deviceName,
                    appVersion = appVersion,
                    vehiclesConfigured = vehicles,
                    playlistsCount = playlists,
                    appsCount = apps
                )
                when (result) {
                    is CloudResult.Success -> {
                        val summaryText = "$vehicles coches · $playlists playlists · $apps apps"
                        prefs.edit()
                            .putLong(KEY_CLOUD_LAST_SYNC_AT, System.currentTimeMillis())
                            .putString(KEY_CLOUD_LAST_SYNC_SUMMARY, summaryText)
                            .putBoolean(KEY_CLOUD_DIRTY, false)
                            .commit()
                        updateCloudBackupUi()
                        if (!silent) {
                            tvStatus.text = "☁️ Copia subida a Google Drive (${config.profileName})."
                            Toast.makeText(
                                this@MainActivity,
                                "Copia subida a Google Drive (${config.profileName}).",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    is CloudResult.Error -> {
                        updateCloudBackupUi()
                        if (!silent) {
                            tvStatus.text = "Error subiendo a Drive: ${result.message}"
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("No se pudo subir a Drive")
                                .setMessage(result.message)
                                .setPositiveButton("Aceptar", null)
                                .show()
                        }
                    }
                }
            } finally {
                btnCloudUpload.isEnabled = true
                btnCloudRestore.isEnabled = true
            }
        }
    }

    private fun openCloudRestorePicker() {
        val config = getCloudConfig()
        if (!config.isConfigured) {
            showCloudSetupDialog()
            return
        }
        if (cloudSyncJob?.isActive == true) {
            Toast.makeText(this, "Ya hay una sincronización en curso.", Toast.LENGTH_SHORT).show()
            return
        }

        cloudSyncJob = lifecycleScope.launch {
            btnCloudUpload.isEnabled = false
            btnCloudRestore.isEnabled = false
            updateCloudBackupUi("⏳ Buscando copias en Google Drive...")
            try {
                when (val listResult = CloudBackupClient.listProfiles(config)) {
                    is CloudResult.Error -> {
                        updateCloudBackupUi()
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Error leyendo Google Drive")
                            .setMessage(listResult.message)
                            .setPositiveButton("Aceptar", null)
                            .show()
                    }
                    is CloudResult.Success -> {
                        updateCloudBackupUi()
                        val profiles = listResult.data
                        if (profiles.isEmpty()) {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("Sin copias en Drive")
                                .setMessage("Aún no hay copias guardadas en Google Drive.\nPulsa ⬆️ Subir para guardar la primera.")
                                .setPositiveButton("Entendido", null)
                                .show()
                            return@launch
                        }

                        val labels = profiles.map { p ->
                            val isOwn = p.profileId == config.profileId
                            val badge = if (isOwn) "⭐ ${p.profileName} (tu perfil)" else "👤 ${p.profileName}"
                            val whenText = CloudBackupCodec.formatSyncTimestamp(p.updatedAtMs)
                            "$badge\n$whenText · ${p.vehiclesConfigured} coches · ${p.playlistsCount} playlists"
                        }.toTypedArray()

                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Copias en Google Drive")
                            .setItems(labels) { _, which ->
                                downloadAndPromptCloudProfile(config, profiles[which])
                            }
                            .setNegativeButton("Cerrar", null)
                            .show()
                    }
                }
            } finally {
                btnCloudUpload.isEnabled = true
                btnCloudRestore.isEnabled = true
            }
        }
    }

    private fun downloadAndPromptCloudProfile(
        config: CloudConfig,
        selected: CloudProfileSummary
    ) {
        if (cloudSyncJob?.isActive == true) {
            Toast.makeText(this, "Espera a que termine la operación actual.", Toast.LENGTH_SHORT).show()
            return
        }
        cloudSyncJob = lifecycleScope.launch {
            btnCloudUpload.isEnabled = false
            btnCloudRestore.isEnabled = false
            updateCloudBackupUi("⏳ Descargando copia de ${selected.profileName}...")
            try {
                when (val dl = CloudBackupClient.downloadProfile(config, selected.profileId)) {
                    is CloudResult.Error -> {
                        updateCloudBackupUi()
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Error descargando copia")
                            .setMessage(dl.message)
                            .setPositiveButton("Aceptar", null)
                            .show()
                    }
                    is CloudResult.Success -> {
                        updateCloudBackupUi()
                        val isOwn = selected.profileId == config.profileId
                        showImportModeDialog(
                            sourceTitle = "Drive · ${dl.data.summary.profileName}",
                            rawJson = dl.data.backupJsonString,
                            isOtherPerson = !isOwn,
                            fromCloudOwnProfile = isOwn
                        )
                    }
                }
            } finally {
                btnCloudUpload.isEnabled = true
                btnCloudRestore.isEnabled = true
            }
        }
    }

    private fun showImportModeDialog(
        sourceTitle: String,
        rawJson: String,
        isOtherPerson: Boolean,
        fromCloudOwnProfile: Boolean
    ) {
        val summary = try {
            backupManager.summarizeJson(rawJson)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Copia no válida: ${e.localizedMessage ?: "formato incorrecto"}",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val (vehicles, playlists, apps) = summary
        val options = mutableListOf<String>()
        val actions = mutableListOf<() -> Pair<String, Boolean>>()

        if (isOtherPerson) {
            options.add("🚗 Copiar coches (DS4 y 3008) + añadir playlists\nConserva tus playlists actuales y suma las nuevas")
            actions.add {
                val (addedApps, addedPlaylists) = backupManager.importVehiclesAndMergePlaylists(rawJson)
                "✅ DS4/3008 copiados + $addedPlaylists playlists nuevas ($addedApps apps)." to false
            }
            options.add("🚗 Copiar solo coches (DS4 y 3008)\nBluetooth y Wi-Fi de ambos coches")
            actions.add {
                backupManager.importVehiclesOnly(rawJson)
                "✅ Perfiles de coches copiados (DS4 y 3008)." to false
            }
            options.add("🎶 Añadir solo sus playlists y apps\nSuma las nuevas sin borrar las tuyas")
            actions.add {
                val (addedApps, addedPlaylists) = backupManager.mergePlaylistsAndAppsFromJson(rawJson)
                "✅ Añadidas $addedPlaylists playlists y $addedApps apps nuevas." to false
            }
            options.add("📦 Restaurar todo tal cual\nSustituye todos tus ajustes por los de esta copia")
            actions.add {
                backupManager.importFromJson(rawJson)
                "✅ Copia restaurada por completo." to false
            }
        } else {
            options.add("📦 Restaurar todo (coches, playlists y ajustes)")
            actions.add {
                backupManager.importFromJson(rawJson)
                "✅ Ajustes restaurados (DS4, 3008 y música)." to fromCloudOwnProfile
            }
            options.add("🚗 Solo coches (DS4 y 3008)")
            actions.add {
                backupManager.importVehiclesOnly(rawJson)
                "✅ Perfiles de coches restaurados (DS4 y 3008)." to false
            }
            options.add("🎶 Añadir playlists y apps sin borrar las mías")
            actions.add {
                val (addedApps, addedPlaylists) = backupManager.mergePlaylistsAndAppsFromJson(rawJson)
                "✅ Añadidas $addedPlaylists playlists y $addedApps apps nuevas." to false
            }
        }

        val dialogTitle = "$sourceTitle\n$vehicles coches · $playlists playlists · $apps apps"

        AlertDialog.Builder(this)
            .setTitle(dialogTitle)
            .setItems(options.toTypedArray()) { _, which ->
                var resultMsg = ""
                var cleanOwnRestore = false
                isRestoringBackup = true
                try {
                    val outcome = actions[which].invoke()
                    resultMsg = outcome.first
                    cleanOwnRestore = outcome.second
                    loadSavedSettings()
                    evaluateWifiVehicleConnection(triggerAutoFlow = false)
                    refreshHardwarePills()
                    updateVehicleButtonsUi()
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        "Error aplicando copia: ${e.localizedMessage}",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setItems
                } finally {
                    isRestoringBackup = false
                }

                val config = getCloudConfig()
                if (config.isConfigured) {
                    if (cleanOwnRestore) {
                        val (v, pl, ap) = backupManager.getBackupSummary()
                        prefs.edit()
                            .putLong(KEY_CLOUD_LAST_SYNC_AT, System.currentTimeMillis())
                            .putString(KEY_CLOUD_LAST_SYNC_SUMMARY, "$v coches · $pl playlists · $ap apps")
                            .putBoolean(KEY_CLOUD_DIRTY, false)
                            .apply()
                    } else {
                        prefs.edit().putBoolean(KEY_CLOUD_DIRTY, true).apply()
                        if (config.autoBackup) {
                            scheduleAutoCloudBackup(delayMs = 4000L)
                        }
                    }
                }
                updateCloudBackupUi()
                tvStatus.text = resultMsg
                Toast.makeText(this, resultMsg, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showCloudSetupDialog(prefillInvite: CloudInvite? = null) {
        val existing = getCloudConfig()
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * density).toInt(), pad, (6 * density).toInt())
        }

        val tvHelp = TextView(this).apply {
            text = if (prefillInvite != null) {
                "Invitación recibida. Comprueba tu nombre de perfil (ej: Vane) y pulsa Probar y guardar."
            } else if (existing.isConfigured) {
                "Conectado como ${existing.profileName} (${CloudBackupCodec.maskScriptUrl(existing.scriptUrl)})."
            } else {
                "Conecta AutoCoche a tu Google Apps Script para guardar copias separadas por persona en Google Drive."
            }
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            textSize = 12f
            setPadding(0, 0, 0, (10 * density).toInt())
        }

        fun makeLabel(labelText: String) = TextView(this).apply {
            text = labelText
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, (8 * density).toInt(), 0, (2 * density).toInt())
        }

        val inputProfile = EditText(this).apply {
            hint = "Ej: Tony o Vane"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            setSingleLine(true)
            setText(
                prefillInvite?.suggestedProfile
                    ?: existing.profileName.ifBlank { "Tony" }
            )
        }

        val inputUrl = EditText(this).apply {
            hint = "https://script.google.com/macros/s/.../exec"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
            setText(prefillInvite?.scriptUrl ?: existing.scriptUrl)
        }

        val inputSecret = EditText(this).apply {
            hint = "Misma SECRET_KEY que pusiste en el script"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setText(prefillInvite?.secret ?: existing.secret)
        }

        val chkShowSecret = CheckBox(this).apply {
            text = "Mostrar clave secreta"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            textSize = 12f
            setOnCheckedChangeListener { _, checked ->
                val cursor = inputSecret.selectionStart.coerceAtLeast(0)
                inputSecret.inputType = if (checked) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                inputSecret.setSelection(cursor.coerceAtMost(inputSecret.text?.length ?: 0))
            }
        }

        val tvError = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_red))
            textSize = 12f
            setPadding(0, (8 * density).toInt(), 0, 0)
            visibility = View.GONE
        }

        val helpersRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (8 * density).toInt(), 0, (4 * density).toInt())
        }

        val btnPasteFromClip = Button(this).apply {
            text = "📋 Pegar invitación"
            isAllCaps = false
            textSize = 12f
            setOnClickListener {
                val invite = CloudBackupCodec.decodeInviteLink(readClipboardText())
                if (invite != null) {
                    inputProfile.setText(invite.suggestedProfile)
                    inputUrl.setText(invite.scriptUrl)
                    inputSecret.setText(invite.secret)
                    tvError.visibility = View.GONE
                    Toast.makeText(
                        this@MainActivity,
                        "Invitación pegada para ${invite.suggestedProfile} ✓",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "No se encontró un enlace autocoche-cloud:// en el portapapeles.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        val btnGuide = Button(this).apply {
            text = "📖 Cómo crear (2 min)"
            isAllCaps = false
            textSize = 12f
            setOnClickListener {
                showCloudHowToDialog()
            }
        }

        helpersRow.addView(
            btnPasteFromClip,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (4 * density).toInt()
            }
        )
        helpersRow.addView(
            btnGuide,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (4 * density).toInt()
            }
        )

        container.addView(tvHelp)
        container.addView(makeLabel("Tu nombre (perfil en Drive)"))
        container.addView(inputProfile)
        container.addView(makeLabel("URL del script Google Apps Script (/exec)"))
        container.addView(inputUrl)
        container.addView(makeLabel("Clave secreta (SECRET_KEY)"))
        container.addView(inputSecret)
        container.addView(chkShowSecret)
        container.addView(helpersRow)
        container.addView(tvError)

        val scrollView = ScrollView(this).apply {
            addView(container)
        }

        val builder = AlertDialog.Builder(this)
            .setTitle("☁️ Nube Google Drive")
            .setView(scrollView)
            .setPositiveButton("Probar y guardar", null)
            .setNegativeButton("Cancelar", null)

        if (existing.isConfigured) {
            builder.setNeutralButton("Desconectar", null)
        }

        val dialog = builder.show()

        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Desconectar nube")
                .setMessage("Se quitará la conexión con Google Drive de este móvil. Tus coches y playlists locales y lo ya guardado en Drive se mantienen.")
                .setPositiveButton("Desconectar") { _, _ ->
                    cloudAutoBackupJob?.cancel()
                    cloudSyncJob?.cancel()
                    prefs.edit()
                        .remove(KEY_CLOUD_URL)
                        .remove(KEY_CLOUD_SECRET)
                        .remove(KEY_CLOUD_PROFILE_NAME)
                        .remove(KEY_CLOUD_AUTO_BACKUP)
                        .remove(KEY_CLOUD_LAST_SYNC_AT)
                        .remove(KEY_CLOUD_LAST_SYNC_SUMMARY)
                        .remove(KEY_CLOUD_DIRTY)
                        .commit()
                    updateCloudBackupUi()
                    dialog.dismiss()
                    Toast.makeText(this, "Nube desconectada.", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val rawName = inputProfile.text?.toString().orEmpty()
            val rawUrl = inputUrl.text?.toString().orEmpty()
            val rawSecret = inputSecret.text?.toString().orEmpty()

            val validationError = when {
                rawName.trim().isEmpty() -> "Escribe un nombre para tu perfil (ej: Tony o Vane)."
                else -> CloudBackupCodec.validateScriptUrl(rawUrl)
                    ?: CloudBackupCodec.validateSecret(rawSecret)
            }
            if (validationError != null) {
                tvError.text = validationError
                tvError.visibility = View.VISIBLE
                return@setOnClickListener
            }

            val candidate = CloudConfig(
                scriptUrl = rawUrl.trim(),
                secret = rawSecret.trim(),
                profileName = CloudBackupCodec.sanitizeDisplayName(rawName),
                autoBackup = if (existing.isConfigured) {
                    prefs.getBoolean(KEY_CLOUD_AUTO_BACKUP, true)
                } else {
                    true
                }
            )

            val btnSave = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val btnCancelDlg = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            val btnDisconnect = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            btnSave.isEnabled = false
            btnCancelDlg.isEnabled = false
            btnDisconnect?.isEnabled = false
            btnSave.text = "Probando..."
            tvError.visibility = View.GONE

            lifecycleScope.launch {
                val pingRes = CloudBackupClient.ping(candidate)
                if (!dialog.isShowing) return@launch

                btnSave.isEnabled = true
                btnCancelDlg.isEnabled = true
                btnDisconnect?.isEnabled = true
                btnSave.text = "Probar y guardar"

                when (pingRes) {
                    is CloudResult.Error -> {
                        tvError.text = pingRes.message
                        tvError.visibility = View.VISIBLE
                    }
                    is CloudResult.Success -> {
                        prefs.edit()
                            .putString(KEY_CLOUD_URL, candidate.scriptUrl)
                            .putString(KEY_CLOUD_SECRET, candidate.secret)
                            .putString(KEY_CLOUD_PROFILE_NAME, candidate.profileName)
                            .putBoolean(KEY_CLOUD_AUTO_BACKUP, candidate.autoBackup)
                            .putBoolean(KEY_CLOUD_DIRTY, true)
                            .commit()
                        updateCloudBackupUi()
                        dialog.dismiss()

                        val remoteCount = pingRes.data
                        val (localVehicles, localPlaylists, _) = backupManager.getBackupSummary()
                        if (remoteCount > 0 && (prefillInvite != null || (localVehicles == 0 && localPlaylists == 0))) {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("☁️ Google Drive conectado")
                                .setMessage(
                                    "Se encontraron $remoteCount copias en Drive.\n" +
                                        "¿Quieres copiar los coches (DS4 / 3008) y playlists de otro perfil ahora?"
                                )
                                .setPositiveButton("Ver copias en Drive") { _, _ ->
                                    openCloudRestorePicker()
                                }
                                .setNegativeButton("Subir mi copia actual") { _, _ ->
                                    performCloudUpload(silent = false)
                                }
                                .show()
                        } else {
                            performCloudUpload(silent = false)
                        }
                    }
                }
            }
        }
    }

    private fun showCloudHowToDialog() {
        val scriptSourceUrl =
            "https://github.com/jstony2000/AutoCoche/blob/main/cloud/google-apps-script/AutoCocheBackup.gs"
        val stepsText = """
            1. Entra en script.google.com con tu cuenta de Google y pulsa Nuevo proyecto.

            2. Borra el código de ejemplo y pega todo el archivo AutoCocheBackup.gs del repositorio de AutoCoche.

            3. Arriba del script, cambia SECRET_KEY por una clave secreta tuya.

            4. Pulsa Implementar → Nueva implementación → Aplicación web:
               • Ejecutar como: Yo (tu cuenta)
               • Quién tiene acceso: Cualquier persona

            5. Autoriza Google Drive, copia la URL que termina en /exec y pégala en AutoCoche.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("📖 Configurar Google Apps Script (2 min)")
            .setMessage(stepsText)
            .setNeutralButton("📋 Copiar enlace .gs") { _, _ ->
                copyToClipboard("AutoCocheBackup.gs URL", scriptSourceUrl)
                Toast.makeText(
                    this,
                    "Enlace a AutoCocheBackup.gs copiado.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setPositiveButton("Entendido", null)
            .show()
    }

    private fun showCloudInviteDialog() {
        val config = getCloudConfig()
        if (!config.isConfigured) {
            showCloudSetupDialog()
            return
        }

        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * density).toInt(), pad, 0)
        }

        val tvInfo = TextView(this).apply {
            text = "Genera una invitación en 1 toque para que la otra persona active su propio perfil en Drive sin escribir URLs ni claves."
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            textSize = 12f
            setPadding(0, 0, 0, (10 * density).toInt())
        }

        val inputTargetProfile = EditText(this).apply {
            hint = "Nombre del otro perfil (ej: Vane)"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            setSingleLine(true)
            setText("Vane")
            setSelection(text.length)
        }

        container.addView(tvInfo)
        container.addView(inputTargetProfile)

        AlertDialog.Builder(this)
            .setTitle("👥 Invitar a otro móvil")
            .setView(container)
            .setPositiveButton("📤 Enviar por WhatsApp") { _, _ ->
                val targetName = CloudBackupCodec.sanitizeDisplayName(
                    inputTargetProfile.text?.toString().orEmpty().ifBlank { "Vane" }
                )
                val msg = CloudBackupCodec.buildInviteShareMessage(
                    scriptUrl = config.scriptUrl,
                    secret = config.secret,
                    suggestedProfile = targetName
                )
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Invitación AutoCoche")
                    putExtra(Intent.EXTRA_TEXT, msg)
                }
                startActivity(Intent.createChooser(sendIntent, "Enviar invitación AutoCoche"))
            }
            .setNeutralButton("📋 Copiar mensaje") { _, _ ->
                val targetName = CloudBackupCodec.sanitizeDisplayName(
                    inputTargetProfile.text?.toString().orEmpty().ifBlank { "Vane" }
                )
                val msg = CloudBackupCodec.buildInviteShareMessage(
                    scriptUrl = config.scriptUrl,
                    secret = config.secret,
                    suggestedProfile = targetName
                )
                copyToClipboard("Invitación AutoCoche", msg)
                Toast.makeText(
                    this,
                    "Invitación copiada para $targetName. Pégala en WhatsApp.",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun quickLaunchActiveMusic() {
        val musicMode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        if (musicMode == MODE_FOLDER) {
            val uri = prefs.getString(KEY_FOLDER_URI, null)
            val name = prefs.getString(KEY_FOLDER_NAME, "Música local") ?: "Música local"
            if (uri.isNullOrBlank()) {
                Toast.makeText(this, "Elige primero una carpeta con música", Toast.LENGTH_SHORT).show()
                folderPickerLauncher.launch(null)
            } else {
                startLocalFolderPlayback(uri, name)
                tvStatus.text = "Reproduciendo carpeta: $name"
            }
        } else {
            val pkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
            val appName = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
            val playlistUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim() ?: ""
            if (!validatePlaylistUrlField(showIfValid = true)) return
            val launched = launchMusicApp(pkg, playlistUrl)
            if (!launched) {
                tvStatus.text = "No se encontró '$appName' instalada en el móvil."
                return
            }
            tvStatus.text = "Abriendo $appName..."
            if (prefs.getBoolean(KEY_AUTO_PLAY, true)) {
                lifecycleScope.launch {
                    triggerAutoPlayRetries()
                }
            }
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

    private fun getActivePlaylistForApp(appPkg: String): Pair<String, String> {
        val raw = prefs.getString(KEY_APP_ACTIVE_PLAYLISTS_JSON, null)
        if (!raw.isNullOrBlank()) {
            try {
                val root = JSONObject(raw)
                val obj = root.optJSONObject(appPkg)
                if (obj != null) {
                    val name = obj.optString("name", "").trim()
                    val url = obj.optString("url", "").trim()
                    return name to url
                }
            } catch (_: Exception) {
            }
        }
        return "" to ""
    }

    private fun saveActivePlaylistForApp(appPkg: String, name: String, url: String) {
        if (appPkg.isBlank()) return
        val targetName = if (url.isBlank()) "" else name
        val targetUrl = if (url.isBlank()) "" else url
        val root = try {
            val raw = prefs.getString(KEY_APP_ACTIVE_PLAYLISTS_JSON, null)
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
        val existing = root.optJSONObject(appPkg)
        if (existing != null &&
            existing.optString("name", "") == targetName &&
            existing.optString("url", "") == targetUrl
        ) {
            return
        }
        root.put(appPkg, JSONObject().put("name", targetName).put("url", targetUrl))
        prefs.edit().putString(KEY_APP_ACTIVE_PLAYLISTS_JSON, root.toString()).apply()
    }

    private fun selectAndSaveMusicApp(pkg: String, name: String, expandDropdown: Boolean = false) {
        val saved = getSavedMusicApps()
        val existingIdx = saved.indexOfFirst { it.pkg == pkg }
        if (existingIdx < 0) {
            saved.add(0, SavedApp(pkg, name))
            saveMusicAppsList(saved)
        } else if (saved[existingIdx].name != name) {
            saved[existingIdx] = SavedApp(pkg, name)
            saveMusicAppsList(saved)
        }

        val currentMode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        val currentPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
        val currentUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim().orEmpty()
        val currentName = prefs.getString(KEY_PLAYLIST_NAME, "")?.trim().orEmpty()
        if (currentMode == MODE_APP && currentPkg.isNotBlank() && currentPkg != pkg) {
            saveActivePlaylistForApp(currentPkg, currentName, currentUrl)
        }

        var (nextName, nextUrl) = getActivePlaylistForApp(pkg)
        val hasStoredEntry = try {
            val raw = prefs.getString(KEY_APP_ACTIVE_PLAYLISTS_JSON, null)
            !raw.isNullOrBlank() && JSONObject(raw).has(pkg)
        } catch (_: Exception) {
            false
        }
        if (!hasStoredEntry) {
            if (currentPkg == pkg && currentUrl.isNotBlank()) {
                nextName = currentName
                nextUrl = currentUrl
            } else if (currentUrl.isNotBlank()) {
                val matchedForTarget = getSavedPlaylists().firstOrNull {
                    it.appPkg == pkg && it.url == currentUrl
                }
                if (matchedForTarget != null) {
                    nextName = matchedForTarget.name
                    nextUrl = matchedForTarget.url
                }
            }
        }

        if (expandDropdown) {
            expandedPlaylistsAppPkg = pkg
        }

        prefs.edit()
            .putString(KEY_MUSIC_MODE, MODE_APP)
            .putString(KEY_MUSIC_APP_PKG, pkg)
            .putString(KEY_MUSIC_APP_NAME, name)
            .putString(KEY_PLAYLIST_URL, nextUrl)
            .putString(KEY_PLAYLIST_NAME, nextName)
            .apply()

        isBindingPlaylistField = true
        try {
            etPlaylistUrl.setText(nextUrl)
        } finally {
            isBindingPlaylistField = false
        }
        validatePlaylistUrlField(showIfValid = false)
        applyMusicModeUi(MODE_APP)
        tvStatus.text = if (nextUrl.isNotBlank() && nextName.isNotBlank()) {
            "🎵 $name · Playlist activa: $nextName"
        } else {
            "Música seleccionada: 🎵 $name"
        }
    }

    private fun getSavedPlaylists(): MutableList<SavedPlaylist> {
        val list = mutableListOf<SavedPlaylist>()
        val raw = prefs.getString(KEY_SAVED_PLAYLISTS_JSON, null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val name = obj.optString("name").trim()
                    val url = obj.optString("url").trim()
                    val appPkg = obj.optString("appPkg").trim()
                    if (name.isNotBlank() && url.isNotBlank()) {
                        list.add(SavedPlaylist(name, url, appPkg))
                    }
                }
            } catch (_: Exception) {
            }
        }
        return list
    }

    private fun savePlaylistsList(playlists: List<SavedPlaylist>) {
        val arr = JSONArray()
        playlists.distinctBy { "${it.appPkg}|${it.url}" }.take(50).forEach { p ->
            arr.put(
                JSONObject()
                    .put("name", p.name)
                    .put("url", p.url)
                    .put("appPkg", p.appPkg)
            )
        }
        prefs.edit().putString(KEY_SAVED_PLAYLISTS_JSON, arr.toString()).apply()
    }

    private fun applyPlaylistSelection(
        name: String,
        url: String,
        appName: String,
        appPkg: String = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
    ) {
        prefs.edit()
            .putString(KEY_PLAYLIST_URL, url)
            .putString(KEY_PLAYLIST_NAME, name)
            .apply()
        saveActivePlaylistForApp(appPkg, name, url)
        isBindingPlaylistField = true
        try {
            etPlaylistUrl.setText(url)
        } finally {
            isBindingPlaylistField = false
        }
        validatePlaylistUrlField(showIfValid = false)
        updateActiveMusicSummary()
        renderQuickMusicButtons()
        tvStatus.text = if (url.isBlank()) {
            "🎵 $appName · Se abrirá la app normal"
        } else {
            "🎶 Playlist activa para $appName: $name"
        }
    }

    private fun handleSharedPlaylistText(rawText: String?, subject: String?) {
        val parsed = PlaylistShareParser.extractFromSharedText(rawText, subject)
        if (parsed == null) {
            Toast.makeText(
                this,
                "No se encontró un enlace válido de playlist en el texto compartido.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val savedApps = getSavedMusicApps()
        val fallbackPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
        val targetPkg = PlaylistShareParser.resolveBestSavedAppPkg(
            provider = parsed.provider,
            savedApps = savedApps.map { it.pkg to it.name },
            fallbackPkg = fallbackPkg
        )
        val targetName = savedApps.firstOrNull { it.pkg == targetPkg }?.name
            ?: prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME)
            ?: DEFAULT_MUSIC_NAME

        showAddPlaylistDialog(
            appPkg = targetPkg,
            appName = targetName,
            launchAfterSave = false,
            prefillUrl = parsed.url,
            prefillName = parsed.suggestedName,
            fromShare = true
        )
    }

    private fun showPlaylistPickerForApp(
        appPkg: String,
        appName: String,
        launchAfterPick: Boolean
    ) {
        val allPlaylists = getSavedPlaylists()
        val appPlaylists = allPlaylists.filter { it.appPkg.isBlank() || it.appPkg == appPkg }
        val currentUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim().orEmpty()

        val items = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()

        val normalPrefix = if (currentUrl.isBlank()) "✓ " else ""
        items.add("${normalPrefix}▶ Abrir $appName normal (sin playlist)")
        actions.add {
            applyPlaylistSelection("", "", appName, appPkg)
            if (launchAfterPick) quickLaunchActiveMusic()
        }

        appPlaylists.forEach { playlist ->
            val mark = if (playlist.url == currentUrl) "✓ " else ""
            items.add("${mark}🎶 ${playlist.name}")
            actions.add {
                applyPlaylistSelection(playlist.name, playlist.url, appName, appPkg)
                if (launchAfterPick) quickLaunchActiveMusic()
            }
        }

        items.add("➕ Añadir / pegar nueva playlist...")
        actions.add {
            showAddPlaylistDialog(appPkg, appName, launchAfterPick)
        }

        if (appPlaylists.isNotEmpty()) {
            items.add("🗑 Quitar una playlist guardada...")
            actions.add {
                showRemovePlaylistDialog(appPkg, appName, appPlaylists)
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Playlists de $appName")
            .setItems(items.toTypedArray()) { _, which ->
                actions[which].invoke()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun showAddPlaylistDialog(
        appPkg: String,
        appName: String,
        launchAfterSave: Boolean,
        prefillUrl: String? = null,
        prefillName: String? = null,
        fromShare: Boolean = false,
        editingOldUrl: String? = null
    ) {
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * density).toInt(), pad, 0)
        }

        var initialUrl = prefillUrl?.trim().orEmpty()
        var initialName = prefillName?.trim().orEmpty()
        if (prefillUrl == null && editingOldUrl == null) {
            val existingUrl = etPlaylistUrl.text?.toString()?.trim().orEmpty()
            val savedPlaylists = getSavedPlaylists()
            if (existingUrl.isNotBlank() && savedPlaylists.none { (it.appPkg == appPkg || it.appPkg.isBlank()) && it.url == existingUrl }) {
                initialUrl = existingUrl
            } else {
                val clipText = try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
                } catch (_: Exception) {
                    null
                }
                val parsedClip = PlaylistShareParser.extractFromSharedText(clipText)
                if (parsedClip != null && savedPlaylists.none { (it.appPkg == appPkg || it.appPkg.isBlank()) && it.url == parsedClip.url }) {
                    initialUrl = parsedClip.url
                    if (initialName.isBlank()) {
                        initialName = parsedClip.suggestedName
                    }
                }
            }
        }

        val searchCapable = PlaylistShareParser.isSearchCapableApp(appPkg, appName)
        val helpText = TextView(this).apply {
            text = when {
                fromShare -> "Enlace recibido por Compartir. Revisa el nombre y pulsa Guardar."
                searchCapable -> "Comparte el enlace → AutoCoche, o deja el enlace vacío para abrir una lista por nombre (ej: Descargado)."
                else -> "Truco: desde la app pulsa Compartir → AutoCoche para guardarla en 1 toque."
            }
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            textSize = 12f
            setPadding(0, 0, 0, (10 * density).toInt())
        }

        val inputName = EditText(this).apply {
            hint = "Nombre (ej: Rock coche, Viaje...)"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            setSingleLine(true)
            if (initialName.isNotBlank()) {
                setText(initialName)
            }
        }
        val inputUrl = EditText(this).apply {
            hint = if (searchCapable) {
                "Enlace (o vacío para buscar por nombre)"
            } else {
                "Enlace (https://... o spotify:...)"
            }
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            setSingleLine(true)
            if (initialUrl.isNotBlank()) {
                setText(initialUrl)
            }
        }
        container.addView(helpText)
        container.addView(inputName)
        container.addView(inputUrl)

        val scrollView = ScrollView(this).apply {
            addView(container)
        }

        val title = if (editingOldUrl != null) "Editar playlist · $appName" else "Nueva playlist para $appName"
        val builder = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(scrollView)
            .setPositiveButton("Guardar") { _, _ ->
                val rawInputUrl = inputUrl.text?.toString()?.trim().orEmpty()
                val rawInputName = inputName.text?.toString()?.trim().orEmpty()
                val extractedUrl = if (rawInputUrl.isNotBlank() && !PlaylistShareParser.isSearchTarget(rawInputUrl)) {
                    PlaylistShareParser.extractFromSharedText(rawInputUrl)?.url ?: rawInputUrl
                } else {
                    rawInputUrl
                }
                val finalUrl = if (extractedUrl.isBlank() &&
                    rawInputName.isNotBlank() &&
                    PlaylistShareParser.isSearchCapableApp(appPkg, appName)
                ) {
                    PlaylistShareParser.buildSearchTarget(rawInputName)
                } else {
                    extractedUrl
                }
                if (finalUrl.isBlank()) {
                    Toast.makeText(this, "Pega el enlace de la playlist o álbum.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val urlErr = FormValidator.validatePlaylistUrl(finalUrl)
                if (urlErr != null) {
                    Toast.makeText(this, urlErr, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val name = rawInputName.ifBlank { "Playlist $appName" }
                val list = getSavedPlaylists()
                list.removeAll {
                    (it.appPkg == appPkg || it.appPkg.isBlank()) &&
                        (it.url == finalUrl || (editingOldUrl != null && it.url == editingOldUrl))
                }
                list.add(0, SavedPlaylist(name = name, url = finalUrl, appPkg = appPkg))
                savePlaylistsList(list)

                val currentMode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
                val currentPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
                expandedPlaylistsAppPkg = appPkg
                if (currentMode != MODE_APP || currentPkg != appPkg) {
                    selectAndSaveMusicApp(appPkg, appName, expandDropdown = true)
                }
                applyPlaylistSelection(name, finalUrl, appName, appPkg)
                toggleSection(contentMusicSection, tvMusicArrow, expand = true)
                if (launchAfterSave) quickLaunchActiveMusic()
            }
            .setNegativeButton("Cancelar", null)

        if (fromShare && getSavedMusicApps().size > 1) {
            builder.setNeutralButton("Cambiar app") { _, _ ->
                val apps = getSavedMusicApps()
                val labels = apps.map { "🎵 ${it.name}" }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("Guardar playlist en...")
                    .setItems(labels) { _, which ->
                        val chosen = apps[which]
                        showAddPlaylistDialog(
                            appPkg = chosen.pkg,
                            appName = chosen.name,
                            launchAfterSave = launchAfterSave,
                            prefillUrl = inputUrl.text?.toString()?.trim().orEmpty().ifBlank { initialUrl },
                            prefillName = inputName.text?.toString()?.trim().orEmpty(),
                            fromShare = true,
                            editingOldUrl = editingOldUrl
                        )
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        } else if (!fromShare && editingOldUrl == null) {
            builder.setNeutralButton("Abrir app") { _, _ ->
                val launchIntent = packageManager.getLaunchIntentForPackage(appPkg)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    Toast.makeText(
                        this,
                        "Pulsa Compartir → AutoCoche en tu playlist.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        val dialog = builder.show()
        if ((initialUrl.startsWith("http://", ignoreCase = true) ||
                initialUrl.startsWith("https://", ignoreCase = true)) &&
            inputName.text.isNullOrBlank()
        ) {
            lifecycleScope.launch {
                val fetched = fetchPlaylistTitleFromUrl(initialUrl)
                if (!fetched.isNullOrBlank() && dialog.isShowing && inputName.text.isNullOrBlank()) {
                    inputName.setText(fetched)
                    inputName.setSelection(fetched.length)
                }
            }
        }
    }

    private suspend fun fetchPlaylistTitleFromUrl(url: String): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
                )
            }
            if (conn.responseCode !in 200..399) return@withContext null
            val html = conn.inputStream.use { stream ->
                val buffer = ByteArray(65_536)
                var total = 0
                while (total < buffer.size) {
                    val read = stream.read(buffer, total, buffer.size - total)
                    if (read <= 0) break
                    total += read
                }
                String(buffer, 0, total, Charsets.UTF_8)
            }
            PlaylistShareParser.extractHtmlTitle(html)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun removeSinglePlaylist(appPkg: String, appName: String, target: SavedPlaylist) {
        val list = getSavedPlaylists()
        list.removeAll { it.url == target.url && (it.appPkg == target.appPkg || it.appPkg == appPkg) }
        savePlaylistsList(list)
        if (prefs.getString(KEY_PLAYLIST_URL, "")?.trim() == target.url) {
            applyPlaylistSelection("", "", appName, appPkg)
        } else {
            val (_, savedActiveUrl) = getActivePlaylistForApp(appPkg)
            if (savedActiveUrl == target.url) {
                saveActivePlaylistForApp(appPkg, "", "")
            }
            renderQuickMusicButtons()
        }
        Toast.makeText(this, "Playlist '${target.name}' quitada.", Toast.LENGTH_SHORT).show()
    }

    private fun showRemovePlaylistDialog(
        appPkg: String,
        appName: String,
        appPlaylists: List<SavedPlaylist>
    ) {
        val labels = appPlaylists.map { "🗑 ${it.name}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Quitar playlist de $appName")
            .setItems(labels) { _, which ->
                removeSinglePlaylist(appPkg, appName, appPlaylists[which])
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun renderQuickMusicButtons() {
        containerQuickMusicSources.removeAllViews()

        val mode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        val activeAppPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
        val activeFolderUri = prefs.getString(KEY_FOLDER_URI, null)
        val currentUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim().orEmpty()
        val currentName = prefs.getString(KEY_PLAYLIST_NAME, "")?.trim().orEmpty()
        val allPlaylists = getSavedPlaylists()

        val savedApps = getSavedMusicApps()
        val savedFolders = getSavedFolders()

        savedApps.forEach { app ->
            val isSelected = (mode == MODE_APP && app.pkg == activeAppPkg)
            val appPlaylists = allPlaylists.filter {
                it.appPkg == app.pkg || (it.appPkg.isBlank() && isSelected)
            }
            val (activeName, activeUrl) = if (isSelected) {
                currentName to currentUrl
            } else {
                getActivePlaylistForApp(app.pkg)
            }
            val isExpanded = (expandedPlaylistsAppPkg == app.pkg)
            val canRemove = savedApps.size > 1 || savedFolders.isNotEmpty()

            val row = createQuickMusicAppRow(
                app = app,
                isSelected = isSelected,
                isExpanded = isExpanded,
                activePlaylistName = activeName,
                activePlaylistUrl = activeUrl,
                playlistCount = appPlaylists.size,
                onClick = {
                    try {
                        TransitionManager.beginDelayedTransition(rootMainContainer)
                    } catch (_: Exception) {
                    }
                    if (!isSelected) {
                        expandedPlaylistsAppPkg = app.pkg
                        selectAndSaveMusicApp(app.pkg, app.name, expandDropdown = true)
                    } else {
                        expandedPlaylistsAppPkg = if (isExpanded) null else app.pkg
                        renderQuickMusicButtons()
                    }
                },
                onLongClick = if (canRemove) {
                    { confirmRemoveMusicApp(app) }
                } else {
                    null
                }
            )
            containerQuickMusicSources.addView(row)

            if (isExpanded) {
                val drawer = createInlinePlaylistsDrawer(
                    app = app,
                    appPlaylists = appPlaylists,
                    isAppSelected = isSelected,
                    activePlaylistUrl = activeUrl
                )
                containerQuickMusicSources.addView(drawer)
            }
        }

        savedFolders.forEach { folder ->
            val isSelected = (mode == MODE_FOLDER && folder.uri == activeFolderUri)
            val btn = createQuickMusicButton(
                label = "📁 ${folder.name}",
                isSelected = isSelected,
                onClick = {
                    expandedPlaylistsAppPkg = null
                    selectAndSaveFolder(folder.uri, folder.name)
                    setMusicMode(MODE_FOLDER)
                    tvStatus.text = "Música seleccionada: 📁 ${folder.name}"
                },
                onLongClick = { confirmRemoveMusicFolder(folder) }
            )
            containerQuickMusicSources.addView(btn)
        }
    }

    private fun createQuickMusicAppRow(
        app: SavedApp,
        isSelected: Boolean,
        isExpanded: Boolean,
        activePlaylistName: String,
        activePlaylistUrl: String,
        playlistCount: Int,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null
    ): LinearLayout {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val bgColor = if (isSelected) {
            ContextCompat.getColor(this, R.color.accent_blue)
        } else {
            android.graphics.Color.parseColor("#1E293B")
        }
        val strokeColor = if (isSelected) {
            android.graphics.Color.parseColor("#93C5FD")
        } else {
            android.graphics.Color.parseColor("#334155")
        }
        val shape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(bgColor)
            setStroke(if (isSelected) dp(2) else dp(1), strokeColor)
        }
        val ripple = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null)

        val subtitleText = when {
            activePlaylistUrl.isNotBlank() -> "🎶 ${activePlaylistName.ifBlank { "Playlist activa" }}"
            playlistCount > 0 -> "$playlistCount ${if (playlistCount == 1) "playlist guardada" else "playlists guardadas"}"
            else -> ""
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(52)
            background = ripple
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = if (isExpanded) dp(4) else dp(8)
            }

            val textCol = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val titleView = TextView(this@MainActivity).apply {
                text = "🎵 ${app.name}"
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(
                    if (isSelected) android.graphics.Color.WHITE
                    else android.graphics.Color.parseColor("#E2E8F0")
                )
            }
            textCol.addView(titleView)

            if (subtitleText.isNotEmpty()) {
                val subView = TextView(this@MainActivity).apply {
                    text = subtitleText
                    textSize = 12f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(
                        if (isSelected) android.graphics.Color.parseColor("#DBEAFE")
                        else android.graphics.Color.parseColor("#38BDF8")
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = dp(2)
                    }
                }
                textCol.addView(subView)
            }
            addView(textCol)

            val rightCol = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8)
                }
            }
            if (isSelected) {
                val checkView = TextView(this@MainActivity).apply {
                    text = "✓"
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(android.graphics.Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = dp(6)
                    }
                }
                rightCol.addView(checkView)
            }
            val arrowView = TextView(this@MainActivity).apply {
                text = if (isExpanded) "▾" else "▸"
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(
                    if (isSelected) android.graphics.Color.WHITE
                    else android.graphics.Color.parseColor("#93C5FD")
                )
            }
            rightCol.addView(arrowView)
            addView(rightCol)

            setOnClickListener { onClick() }
            if (onLongClick != null) {
                setOnLongClickListener {
                    onLongClick()
                    true
                }
            }
        }
    }

    private fun createInlinePlaylistsDrawer(
        app: SavedApp,
        appPlaylists: List<SavedPlaylist>,
        isAppSelected: Boolean,
        activePlaylistUrl: String
    ): LinearLayout {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val drawerBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(12).toFloat()
            setColor(android.graphics.Color.parseColor("#0B1222"))
            setStroke(dp(1), android.graphics.Color.parseColor("#263554"))
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = drawerBg
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(8)
                bottomMargin = dp(10)
            }

            addView(
                createInlinePlaylistRow(
                    label = "▶ Abrir normal (sin playlist)",
                    isActive = activePlaylistUrl.isBlank(),
                    onClick = {
                        if (!isAppSelected) {
                            selectAndSaveMusicApp(app.pkg, app.name, expandDropdown = true)
                        }
                        applyPlaylistSelection("", "", app.name, app.pkg)
                    }
                )
            )

            appPlaylists.forEach { playlist ->
                addView(
                    createInlinePlaylistRow(
                        label = "🎶 ${playlist.name}",
                        isActive = (activePlaylistUrl == playlist.url),
                        onClick = {
                            if (!isAppSelected) {
                                selectAndSaveMusicApp(app.pkg, app.name, expandDropdown = true)
                            }
                            applyPlaylistSelection(playlist.name, playlist.url, app.name, app.pkg)
                        },
                        onLongClick = {
                            val opts = arrayOf("✏️ Editar playlist", "🗑 Quitar playlist")
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle(playlist.name)
                                .setItems(opts) { _, which ->
                                    if (which == 0) {
                                        showAddPlaylistDialog(
                                            appPkg = app.pkg,
                                            appName = app.name,
                                            launchAfterSave = false,
                                            prefillUrl = playlist.url,
                                            prefillName = playlist.name,
                                            editingOldUrl = playlist.url
                                        )
                                    } else {
                                        removeSinglePlaylist(app.pkg, app.name, playlist)
                                    }
                                }
                                .setNegativeButton("Cancelar", null)
                                .show()
                        }
                    )
                )
            }

            val addBtn = MaterialButton(this@MainActivity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(4)
                }
                text = "➕ Añadir playlist"
                isAllCaps = false
                textSize = 13f
                minHeight = dp(44)
                minimumHeight = dp(44)
                insetTop = 0
                insetBottom = 0
                cornerRadius = dp(10)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setTypeface(typeface, Typeface.BOLD)
                backgroundTintList = ColorStateList.valueOf(android.graphics.Color.parseColor("#1E293B"))
                setTextColor(android.graphics.Color.parseColor("#38BDF8"))
                setOnClickListener {
                    showAddPlaylistDialog(app.pkg, app.name, launchAfterSave = false)
                }
            }
            addView(addBtn)
        }
    }

    private fun createInlinePlaylistRow(
        label: String,
        isActive: Boolean,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null
    ): LinearLayout {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val rowShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            if (isActive) {
                setColor(android.graphics.Color.parseColor("#1E3A8A"))
                setStroke(dp(1), android.graphics.Color.parseColor("#60A5FA"))
            } else {
                setColor(android.graphics.Color.parseColor("#131C31"))
            }
        }
        val ripple = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rowShape, null)

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = dp(44)
            background = ripple
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(4)
            }

            val titleView = TextView(this@MainActivity).apply {
                text = label
                textSize = 13f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                if (isActive) setTypeface(typeface, Typeface.BOLD)
                setTextColor(
                    if (isActive) android.graphics.Color.WHITE
                    else android.graphics.Color.parseColor("#E2E8F0")
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            addView(titleView)

            if (isActive) {
                val markView = TextView(this@MainActivity).apply {
                    text = "✓"
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(android.graphics.Color.parseColor("#4ADE80"))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginStart = dp(8)
                    }
                }
                addView(markView)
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
                saveMusicAppsList(saved)
                if (expandedPlaylistsAppPkg == app.pkg) {
                    expandedPlaylistsAppPkg = null
                }

                val currentPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG)
                if (currentPkg == app.pkg) {
                    val fallbackApp = saved.firstOrNull()
                    if (fallbackApp != null) {
                        val (nextName, nextUrl) = getActivePlaylistForApp(fallbackApp.pkg)
                        prefs.edit()
                            .putString(KEY_MUSIC_APP_PKG, fallbackApp.pkg)
                            .putString(KEY_MUSIC_APP_NAME, fallbackApp.name)
                            .putString(KEY_PLAYLIST_URL, nextUrl)
                            .putString(KEY_PLAYLIST_NAME, nextName)
                            .apply()
                        isBindingPlaylistField = true
                        try {
                            etPlaylistUrl.setText(nextUrl)
                        } finally {
                            isBindingPlaylistField = false
                        }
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
                selectAndSaveMusicApp(chosen.pkg, chosen.name, expandDropdown = true)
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
        updateActiveMusicSummary()
        updateLocalPlayerCardUi()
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

    private fun getBluetoothAdapter(): BluetoothAdapter? = carConnectionManager.getBluetoothAdapter()

    private fun getWifiManager(): WifiManager = carConnectionManager.getWifiManager()

    private fun getConnectivityManager(): ConnectivityManager = carConnectionManager.getConnectivityManager()

    private fun isLocationEnabled(): Boolean = carConnectionManager.isLocationEnabled()

    private fun cleanSsid(raw: String?): String? = carConnectionManager.cleanSsid(raw)

    private fun getCurrentWifiSsid(wifiManager: WifiManager): String? =
        carConnectionManager.getCurrentWifiSsid(wifiManager)

    private fun isConnectedToTargetWifi(wifiManager: WifiManager, targetSsid: String): Boolean =
        carConnectionManager.isConnectedToTargetWifi(wifiManager, targetSsid)

    private fun getConfiguredWifiSsid(vehicle: VehicleId = vehicleProfileManager.getActiveVehicle()): String {
        return if (vehicle == vehicleProfileManager.getActiveVehicle() && ::etWifiSsid.isInitialized) {
            etWifiSsid.text?.toString()?.trim() ?: vehicleProfileManager.getProfile(vehicle).wifiSsid
        } else {
            vehicleProfileManager.getProfile(vehicle).wifiSsid
        }
    }

    private fun getConfiguredWifiPass(vehicle: VehicleId = vehicleProfileManager.getActiveVehicle()): String {
        return if (vehicle == vehicleProfileManager.getActiveVehicle() && ::etWifiPass.isInitialized) {
            etWifiPass.text?.toString() ?: vehicleProfileManager.getProfile(vehicle).wifiPass
        } else {
            vehicleProfileManager.getProfile(vehicle).wifiPass
        }
    }

    private fun updateWifiSavedStatusUi() {
        val active = vehicleProfileManager.getActiveVehicle()
        val ssid = getConfiguredWifiSsid(active)
        val pass = getConfiguredWifiPass(active)
        when {
            ssid.isBlank() -> {
                tvWifiSavedStatus.text = "Obligatoria: indica el nombre exacto de la Wi-Fi de ${active.displayName}"
                tvWifiSavedStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
            }
            vehicleProfileManager.isWifiSavedInSystem(active, ssid, pass) -> {
                tvWifiSavedStatus.text = "✓ '$ssid' guardada en Android (${active.displayName})"
                tvWifiSavedStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            }
            else -> {
                tvWifiSavedStatus.text = "Pulsa 'Guardar red' una vez para reconexión directa (${active.displayName})"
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

        val activeProfile = vehicleProfileManager.getActiveProfile()
        if (!activeProfile.requiresWifi) {
            btnEnableLocation.visibility = View.GONE
            val usbState = carConnectionManager.getUsbConnectionState()
            currentUsbState = usbState
            pillWifi.text = usbState.shortPillLabel
            val pillColor = if (usbState.isCableConnected) R.color.accent_green else R.color.accent_cyan
            pillWifi.setTextColor(ContextCompat.getColor(this, pillColor))
            return
        }

        val configuredSsid = getConfiguredWifiSsid()
        val currentSsid = if (wifiOn) getCurrentWifiSsid(wifiManager) else null
        val locationOn = isLocationEnabled()
        val wifiTransportActive = if (wifiOn) carConnectionManager.isWifiTransportActive(wifiManager) else false
        val localCarWifiActive = if (wifiOn) carConnectionManager.isConnectedToLocalCarLikeWifi(wifiManager) else false
        val carWifiConnectedWithoutSsid = wifiOn &&
            currentSsid == null &&
            !locationOn &&
            localCarWifiActive
        val shortCurrent = currentSsid?.let {
            if (it.length > 16) it.take(15) + "…" else it
        }

        val showLocationButton = wifiOn &&
            currentSsid == null &&
            !locationOn &&
            !carWifiConnectedWithoutSsid &&
            configuredSsid.isNotBlank() &&
            wifiTransportActive
        btnEnableLocation.visibility = if (showLocationButton) View.VISIBLE else View.GONE

        when {
            !wifiOn -> {
                pillWifi.text = "Wi-Fi: OFF"
                pillWifi.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            }
            configuredSsid.isNotBlank() &&
                currentSsid != null &&
                currentSsid.equals(configuredSsid, ignoreCase = true) -> {
                pillWifi.text = "📶 $shortCurrent ✓"
                pillWifi.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            }
            shortCurrent != null -> {
                pillWifi.text = "📶 $shortCurrent"
                val color = if (configuredSsid.isNotBlank()) R.color.accent_amber else R.color.accent_green
                pillWifi.setTextColor(ContextCompat.getColor(this, color))
            }
            carWifiConnectedWithoutSsid -> {
                pillWifi.text = "📶 Wi-Fi coche ✓"
                pillWifi.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            }
            showLocationButton -> {
                pillWifi.text = "📶 Ubicación OFF"
                pillWifi.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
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
    private fun showPairedDevicesPicker(vehicle: VehicleId, startAfterPick: Boolean) {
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
                openBondedDevicesDialog(btAdapter, vehicle, startAfterPick)
            }
            return
        }

        openBondedDevicesDialog(btAdapter, vehicle, startAfterPick)
    }

    @SuppressLint("MissingPermission")
    private fun openBondedDevicesDialog(
        btAdapter: BluetoothAdapter,
        vehicle: VehicleId,
        startAfterPick: Boolean
    ) {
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
            .setTitle("Elige el Bluetooth de ${vehicle.displayName}")
            .setItems(labels) { _, which ->
                val chosen = devices[which]
                val name = chosen.name ?: chosen.address
                vehicleProfileManager.saveBluetooth(vehicle, chosen.address, name)
                if (vehicleProfileManager.getActiveVehicle() == vehicle) {
                    tvSelectedDevice.text = name
                    tvBluetoothError.text = ""
                    tvBluetoothError.visibility = View.GONE
                    updateCarConfigSummary(vehicleProfileManager.getProfile(vehicle))
                }
                tvStatus.text = "Bluetooth guardado para ${vehicle.displayName}: $name"
                updateVehicleButtonsUi()
                if (startAfterPick) {
                    val updatedProfile = vehicleProfileManager.getProfile(vehicle)
                    val wifiSsid = getConfiguredWifiSsid(vehicle)
                    if (updatedProfile.requiresWifi && wifiSsid.isBlank()) {
                        tvStatus.text = "Ahora elige o escribe la red Wi-Fi concreta de ${vehicle.displayName}."
                        showWifiNetworksPicker(vehicle = vehicle, startAfterPick = true)
                    } else {
                        startFullCarSequence(vehicle)
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ==================== SECUENCIA PRINCIPAL 1 TOQUE (PERFIL DUAL) ====================

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun startFullCarSequence(vehicle: VehicleId = vehicleProfileManager.getActiveVehicle()) {
        val profile = vehicleProfileManager.getProfile(vehicle)
        val requiresWifi = profile.requiresWifi
        val targetMac = profile.btDeviceMac
        val targetName = profile.btDeviceName.ifBlank { targetMac }
        val wifiSsid = getConfiguredWifiSsid(vehicle)
        val wifiPass = getConfiguredWifiPass(vehicle)
        val delaySec = prefs.getInt(KEY_DELAY_SECONDS, 8)
        val musicMode = prefs.getString(KEY_MUSIC_MODE, MODE_APP) ?: MODE_APP
        val musicAppPkg = prefs.getString(KEY_MUSIC_APP_PKG, DEFAULT_MUSIC_PKG) ?: DEFAULT_MUSIC_PKG
        val musicAppName = prefs.getString(KEY_MUSIC_APP_NAME, DEFAULT_MUSIC_NAME) ?: DEFAULT_MUSIC_NAME
        val folderUri = prefs.getString(KEY_FOLDER_URI, null)
        val folderName = prefs.getString(KEY_FOLDER_NAME, "Música local") ?: "Música local"
        val autoPlay = prefs.getBoolean(KEY_AUTO_PLAY, true)
        val playlistUrl = prefs.getString(KEY_PLAYLIST_URL, "")?.trim() ?: ""

        if (targetMac.isBlank()) {
            val btErr = FormValidator.validateBluetooth(profile)
            tvBluetoothError.text = btErr ?: ""
            tvBluetoothError.visibility = View.VISIBLE
            tvStatus.text = btErr ?: "Primero elige el dispositivo Bluetooth de tu ${vehicle.displayName}."
            showPairedDevicesPicker(vehicle = vehicle, startAfterPick = true)
            return
        } else {
            tvBluetoothError.text = ""
            tvBluetoothError.visibility = View.GONE
        }

        if (requiresWifi) {
            if (wifiSsid.isBlank()) {
                applyInputError(etWifiSsid, tvWifiSsidError, FormValidator.validateWifiSsid(wifiSsid))
                tvStatus.text = "Falta indicar la red Wi-Fi concreta de tu ${vehicle.displayName}."
                showWifiNetworksPicker(vehicle = vehicle, startAfterPick = true)
                return
            }

            val ssidErr = FormValidator.validateWifiSsid(wifiSsid)
            if (ssidErr != null) {
                switchActiveVehicle(vehicle)
                toggleSection(contentCarConfigSection, tvCarConfigArrow, expand = true)
                applyInputError(etWifiSsid, tvWifiSsidError, ssidErr)
                etWifiSsid.requestFocus()
                tvStatus.text = "⚠️ $ssidErr"
                return
            }

            val passErr = FormValidator.validateWifiPassword(wifiPass)
            if (passErr != null) {
                switchActiveVehicle(vehicle)
                toggleSection(contentCarConfigSection, tvCarConfigArrow, expand = true)
                applyInputError(etWifiPass, tvWifiPassError, passErr)
                etWifiPass.requestFocus()
                tvStatus.text = "⚠️ $passErr"
                return
            }
        }

        if (musicMode == MODE_APP) {
            val urlErr = FormValidator.validatePlaylistUrl(playlistUrl)
            if (urlErr != null) {
                toggleSection(contentMusicSection, tvMusicArrow, expand = true)
                applyInputError(etPlaylistUrl, tvPlaylistUrlError, urlErr)
                etPlaylistUrl.requestFocus()
                tvStatus.text = "⚠️ $urlErr"
                return
            }
        }

        if (musicMode == MODE_FOLDER && folderUri.isNullOrBlank()) {
            tvStatus.text = "Elige primero una carpeta con música descargada."
            folderPickerLauncher.launch(null)
            return
        }

        setSettingsDrawerVisible(false)
        nearbyScanJob?.cancel()
        nearbyScanJob = null
        stopBluetoothDiscoverySafely()
        flowJob?.cancel()
        flowJob = lifecycleScope.launch {
            try {
                setRunningUi(
                    vehicle = vehicle,
                    badge = if (requiresWifi) "1/4 BT+WiFi" else "1/3 BT",
                    status = if (requiresWifi) {
                        "1/4 [${vehicle.displayName}] Encendiendo Bluetooth y Wi-Fi..."
                    } else {
                        "1/3 [${vehicle.displayName}] Encendiendo Bluetooth..."
                    }
                )

                val wifiManager = getWifiManager()
                if (requiresWifi) {
                    // 1. Encender Wi-Fi y ESPERAR hasta que esté realmente activo
                    if (!wifiManager.isWifiEnabled) {
                        val wifiOk = try {
                            wifiManager.setWifiEnabled(true)
                        } catch (_: Exception) {
                            false
                        }
                        if (!wifiOk) {
                            tvStatus.text = "1/4 [${vehicle.displayName}] Activa el Wi-Fi en el panel para continuar..."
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
                        resetVehicleButtonsAfterFlow("Wi-Fi sigue apagado. Actívalo y vuelve a tocar ${vehicle.shortLabel}.")
                        return@launch
                    }
                }

                // 2. Encender Bluetooth y ESPERAR hasta que esté realmente activo
                val btAdapter = getBluetoothAdapter()
                if (btAdapter == null) {
                    resetVehicleButtonsAfterFlow("No se encontró adaptador Bluetooth.")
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
                    resetVehicleButtonsAfterFlow("Bluetooth sigue apagado. Actívalo y vuelve a tocar ${vehicle.shortLabel}.")
                    return@launch
                }

                // 3. Conectar Bluetooth del coche (y Wi-Fi solo si el vehículo usa adaptador inalámbrico)
                setRunningUi(
                    vehicle = vehicle,
                    badge = if (requiresWifi) "2/4 BT+WiFi" else "2/3 BT",
                    status = if (requiresWifi) {
                        "2/4 [${vehicle.displayName}] Conectando Bluetooth ($targetName) y Wi-Fi ($wifiSsid)..."
                    } else {
                        "2/3 [${vehicle.displayName}] Conectando Bluetooth ($targetName)..."
                    }
                )

                val device = btAdapter.bondedDevices?.firstOrNull {
                    it.address.equals(targetMac, ignoreCase = true)
                }

                if (device == null) {
                    resetVehicleButtonsAfterFlow("No encuentro '$targetName' (${vehicle.displayName}) en tus dispositivos emparejados.")
                    return@launch
                }

                val btConnected = carConnectionManager.triggerCarBluetoothConnection(
                    btAdapter = btAdapter,
                    device = device,
                    scope = lifecycleScope
                )
                if (btConnected) {
                    connectedBluetoothVehicle = vehicle
                    updateVehicleButtonsUi()
                }
                refreshHardwarePills()

                val verifiedTransportSummary: String
                val targetLabel = if (musicMode == MODE_FOLDER) folderName else musicAppName
                if (requiresWifi) {
                    tvStatus.text = if (btConnected) {
                        "2/4 [${vehicle.displayName}] BT conectado ✓ · Conectando a Wi-Fi '$wifiSsid'..."
                    } else {
                        "2/4 [${vehicle.displayName}] BT solicitado · Conectando a Wi-Fi '$wifiSsid'..."
                    }
                    val wifiConnected = ensureCarWifiConnected(
                        vehicle = vehicle,
                        wifiManager = wifiManager,
                        ssid = wifiSsid,
                        password = wifiPass
                    )
                    if (wifiConnected) {
                        connectedWifiVehicle = vehicle
                        updateVehicleButtonsUi()
                    }
                    refreshHardwarePills()

                    if (!wifiConnected) {
                        val locationOn = isLocationEnabled()
                        val finalMsg = if (!locationOn) {
                            "⚠️ [${vehicle.displayName}] No se detectó conexión a la Wi-Fi '$wifiSsid'. Conéctate a '$wifiSsid' en Wi-Fi o activa Ubicación."
                        } else {
                            "⚠️ [${vehicle.displayName}] BT conectado, pero no se pudo conectar a la Wi-Fi '$wifiSsid'."
                        }
                        resetVehicleButtonsAfterFlow(finalMsg)
                        return@launch
                    }

                    val verifiedSsidLabel = getCurrentWifiSsid(wifiManager) ?: "$wifiSsid*"
                    verifiedTransportSummary = "BT ($targetName) + Wi-Fi ($verifiedSsidLabel)"
                    for (sec in delaySec downTo 1) {
                        setRunningUi(
                            vehicle = vehicle,
                            badge = "⏳ ${sec}s",
                            status = "3/4 [${vehicle.displayName}] $verifiedTransportSummary ✓ · $targetLabel en ${sec}s..."
                        )
                        delay(1000)
                    }
                } else {
                    val usbState = carConnectionManager.getUsbConnectionState()
                    currentUsbState = usbState
                    val isBtNowConnected = btConnected || connectedBluetoothVehicle == vehicle
                    if (!isBtNowConnected && !usbState.isAndroidAutoCable) {
                        if (connectedBluetoothVehicle == vehicle) {
                            clearStaleBluetoothConnectionIfNeeded(null)
                        }
                        resetVehicleButtonsAfterFlow(
                            "⚠️ [${vehicle.displayName}] No se pudo conectar al Bluetooth '$targetName' ni se detectó Android Auto por cable USB."
                        )
                        return@launch
                    }
                    verifiedTransportSummary = when {
                        isBtNowConnected && usbState.isAndroidAutoCable -> "BT ($targetName) + Android Auto USB"
                        isBtNowConnected && usbState.isCableConnected -> "BT ($targetName) + Cable USB"
                        usbState.isAndroidAutoCable -> "Android Auto por cable USB"
                        else -> "BT ($targetName)"
                    }
                    for (sec in delaySec downTo 1) {
                        setRunningUi(
                            vehicle = vehicle,
                            badge = "⏳ ${sec}s",
                            status = "2/3 [${vehicle.displayName}] $verifiedTransportSummary ✓ · $targetLabel en ${sec}s..."
                        )
                        delay(1000)
                    }
                }

                // 4. Lanzar música (instancia compartida MusicPlayerService o App elegida)
                val finalStepPrefix = if (requiresWifi) "4/4" else "3/3"
                if (musicMode == MODE_FOLDER && !folderUri.isNullOrBlank()) {
                    setRunningUi(
                        vehicle,
                        "📁 Sonando...",
                        "$finalStepPrefix [${vehicle.displayName}] Reproduciendo '$folderName'..."
                    )
                    startLocalFolderPlayback(folderUri, folderName)
                    delay(800)
                    lastFlowCompletedVehicle = vehicle
                    lastFlowCompletedAtMs = SystemClock.elapsedRealtime()
                    resetVehicleButtonsAfterFlow("✅ ${vehicle.displayName} listo: $verifiedTransportSummary · '$folderName'.")
                } else {
                    setRunningUi(
                        vehicle,
                        "🎵 Abriendo...",
                        "$finalStepPrefix [${vehicle.displayName}] Iniciando $musicAppName..."
                    )
                    val launched = launchMusicApp(musicAppPkg, playlistUrl)
                    if (!launched) {
                        resetVehicleButtonsAfterFlow("No se encontró '$musicAppName' instalada en el móvil.")
                        return@launch
                    }

                    if (autoPlay) {
                        triggerAutoPlayRetries()
                    }

                    lastFlowCompletedVehicle = vehicle
                    lastFlowCompletedAtMs = SystemClock.elapsedRealtime()
                    resetVehicleButtonsAfterFlow("✅ ${vehicle.displayName} listo: $verifiedTransportSummary y $musicAppName.")
                }
            } catch (_: CancellationException) {
                resetVehicleButtonsAfterFlow("Secuencia cancelada.")
            } catch (e: Exception) {
                resetVehicleButtonsAfterFlow("Error: ${e.localizedMessage ?: "desconocido"}")
            }
        }
    }

    private fun registerWifiSuggestion(wifiManager: WifiManager, ssid: String, password: String) =
        carConnectionManager.registerWifiSuggestion(wifiManager, ssid, password)

    private fun tryLegacyWifiConnect(wifiManager: WifiManager, ssid: String, password: String) =
        carConnectionManager.tryLegacyWifiConnect(wifiManager, ssid, password)

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun showWifiNetworksPicker(vehicle: VehicleId, startAfterPick: Boolean) {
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
                openWifiScanDialog(wifiManager, vehicle, startAfterPick)
            }
            return
        }

        openWifiScanDialog(wifiManager, vehicle, startAfterPick)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun openWifiScanDialog(
        wifiManager: WifiManager,
        vehicle: VehicleId,
        startAfterPick: Boolean
    ) {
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
            val locationOn = isLocationEnabled()
            val msg = if (!locationOn) {
                btnEnableLocation.visibility = View.VISIBLE
                "Activa Ubicación para buscar redes Wi-Fi o escribe 'car-WiFi-...' a mano."
            } else {
                "No se detectaron redes Wi-Fi cercanas. Puedes escribir 'car-WiFi-...' a mano en la casilla."
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            toggleSection(contentCarConfigSection, tvCarConfigArrow, expand = true)
            etWifiSsid.requestFocus()
            return
        }

        AlertDialog.Builder(this)
            .setTitle("Elige la Wi-Fi de ${vehicle.displayName}")
            .setItems(ssids.toTypedArray()) { _, which ->
                val chosen = ssids[which]
                vehicleProfileManager.saveWifiSsid(vehicle, chosen)
                if (vehicleProfileManager.getActiveVehicle() == vehicle) {
                    isBindingProfileFields = true
                    try {
                        etWifiSsid.setText(chosen)
                    } finally {
                        isBindingProfileFields = false
                    }
                }
                updateWifiSavedStatusUi()
                evaluateWifiVehicleConnection(triggerAutoFlow = false)
                refreshHardwarePills()
                updateVehicleButtonsUi()
                tvStatus.text = "Red Wi-Fi guardada para ${vehicle.displayName}: $chosen"
                if (startAfterPick) {
                    startFullCarSequence(vehicle)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun launchSaveWifiToSystem(vehicle: VehicleId, ssid: String, password: String): Boolean {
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
            pendingSaveVehicle = vehicle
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

    private fun isCarWifiReady(
        wifiManager: WifiManager,
        targetSsid: String
    ): Boolean {
        if (isConnectedToTargetWifi(wifiManager, targetSsid)) {
            return true
        }
        // Si Ubicación está apagada, Android devuelve <unknown ssid> aunque el móvil SÍ esté conectado
        // a la Wi-Fi del adaptador del coche. Lo confirmamos si la red Wi-Fi activa es local sin internet
        // validado (patrón de los adaptadores Android Auto inalámbricos como CAR-xxxx), evitando
        // confundirla con la Wi-Fi de casa (que sí tiene internet validado).
        if (!isLocationEnabled() && carConnectionManager.isConnectedToLocalCarLikeWifi(wifiManager)) {
            return true
        }
        return false
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun ensureCarWifiConnected(
        vehicle: VehicleId,
        wifiManager: WifiManager,
        ssid: String,
        password: String
    ): Boolean {
        if (isCarWifiReady(wifiManager, ssid)) {
            return true
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            !vehicleProfileManager.isWifiSavedInSystem(vehicle, ssid, password)
        ) {
            tvStatus.text = "2/4 [${vehicle.displayName}] Guardando '$ssid' en Android (pulsa Guardar una vez)..."
            val deferred = CompletableDeferred<Boolean>()
            pendingSaveWifiDeferred = deferred
            val launched = launchSaveWifiToSystem(vehicle, ssid, password)
            if (launched) {
                withTimeoutOrNull(20_000L) { deferred.await() }
                if (pendingSaveWifiDeferred === deferred) {
                    pendingSaveWifiDeferred = null
                }
            } else {
                pendingSaveWifiDeferred = null
            }
            delay(500)
            if (isCarWifiReady(wifiManager, ssid)) {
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
            if (isCarWifiReady(wifiManager, ssid)) {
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

        val helperMsg = "Toca '$ssid' en el panel Wi-Fi. AutoCoche continuará solo al conectar."
        tvStatus.text = "2/4 $helperMsg"
        Toast.makeText(this, helperMsg, Toast.LENGTH_LONG).show()
        openQuickWifiPanel()

        repeat(75) {
            if (isCarWifiReady(wifiManager, ssid)) {
                bringMainActivityToFront()
                delay(300)
                return true
            }
            delay(400)
        }

        return isCarWifiReady(wifiManager, ssid)
    }

    private fun openLocationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {
            }
        }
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

    @Suppress("DEPRECATION")
    private fun launchMusicApp(pkg: String, playlistUrl: String): Boolean {
        if (PlaylistShareParser.isSearchTarget(playlistUrl)) {
            val query = PlaylistShareParser.searchQueryFromTarget(playlistUrl)
            try {
                val searchIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                    setPackage(pkg)
                    putExtra(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE)
                    putExtra(MediaStore.EXTRA_MEDIA_PLAYLIST, query)
                    putExtra(SearchManager.QUERY, query)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(searchIntent)
                return true
            } catch (_: Exception) {
            }
        } else if (playlistUrl.isNotBlank()) {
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

    private suspend fun triggerAutoPlayRetries() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        delay(2200)
        if (audioManager.isMusicActive) return
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)

        delay(1600)
        if (audioManager.isMusicActive) return
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)

        delay(1800)
        if (audioManager.isMusicActive) return
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }

    private fun sendMediaPlay() {
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
    }

    private fun sendMediaKey(keyCode: Int) {
        try {
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
            audioManager.dispatchMediaKeyEvent(down)
            audioManager.dispatchMediaKeyEvent(up)
        } catch (_: Exception) {
        }
    }

    private fun setRunningUi(vehicle: VehicleId, badge: String, status: String) {
        connectingVehicle = vehicle
        connectingLabel = badge
        tvStatus.text = status
        progressConnection.visibility = View.VISIBLE
        btnCancel.visibility = View.VISIBLE
        updateVehicleButtonsUi()
    }

    private fun resetVehicleButtonsAfterFlow(finalStatus: String) {
        connectingVehicle = null
        connectingLabel = null
        tvStatus.text = finalStatus
        progressConnection.visibility = View.GONE
        btnCancel.visibility = View.GONE
        updateActiveMusicSummary()
        refreshHardwarePills()
        updateVehicleButtonsUi()
    }
}
