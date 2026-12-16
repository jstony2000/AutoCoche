package com.jstony.autocoche

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AudioTrack(
    val name: String,
    val uri: Uri
)

data class PlayerUiState(
    val isPlaying: Boolean = false,
    val isActive: Boolean = false,
    val trackTitle: String = "",
    val folderName: String = "",
    val currentIndex: Int = 0,
    val totalTracks: Int = 0,
    val shuffle: Boolean = false,
    val errorMessage: String? = null
)

class MusicPlayerService : Service() {

    companion object {
        const val ACTION_PLAY_FOLDER = "com.jstony.autocoche.ACTION_PLAY_FOLDER"
        const val ACTION_TOGGLE = "com.jstony.autocoche.ACTION_TOGGLE"
        const val ACTION_NEXT = "com.jstony.autocoche.ACTION_NEXT"
        const val ACTION_PREV = "com.jstony.autocoche.ACTION_PREV"
        const val ACTION_TOGGLE_SHUFFLE = "com.jstony.autocoche.ACTION_TOGGLE_SHUFFLE"
        const val ACTION_STOP = "com.jstony.autocoche.ACTION_STOP"

        const val EXTRA_FOLDER_URI = "extra_folder_uri"
        const val EXTRA_FOLDER_NAME = "extra_folder_name"
        const val EXTRA_SHUFFLE = "extra_shuffle"

        private const val CHANNEL_ID = "autocoche_music_channel"
        private const val NOTIF_ID = 4201

        private val AUDIO_EXTS = setOf(
            "mp3", "m4a", "aac", "flac", "ogg", "wav", "opus", "wma", "3gp", "mp4"
        )

        private val _uiState = MutableStateFlow(PlayerUiState())
        val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var scanJob: Job? = null

    private var mediaPlayer: MediaPlayer? = null
    private var mediaSession: MediaSession? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var originalTracks: List<AudioTrack> = emptyList()
    private var queue: List<AudioTrack> = emptyList()
    private var currentIndex: Int = 0
    private var currentFolderName: String = ""
    private var shuffleEnabled: Boolean = false
    private var consecutiveErrors: Int = 0
    private var pausedByTransientFocus: Boolean = false

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByTransientFocus = false
                pausePlayback()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (mediaPlayer?.isPlaying == true) {
                    pausedByTransientFocus = true
                    pausePlayback(fromTransientLoss = true)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                mediaPlayer?.setVolume(0.25f, 0.25f)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                mediaPlayer?.setVolume(1.0f, 1.0f)
                if (pausedByTransientFocus) {
                    pausedByTransientFocus = false
                    resumePlayback()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        initMediaSession()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_FOLDER -> {
                val uriStr = intent.getStringExtra(EXTRA_FOLDER_URI)
                val folderName = intent.getStringExtra(EXTRA_FOLDER_NAME) ?: "Música local"
                shuffleEnabled = intent.getBooleanExtra(EXTRA_SHUFFLE, false)
                if (!uriStr.isNullOrBlank()) {
                    loadAndPlayFolder(Uri.parse(uriStr), folderName)
                }
            }
            ACTION_TOGGLE -> togglePlayPause()
            ACTION_NEXT -> playNext()
            ACTION_PREV -> playPrev()
            ACTION_TOGGLE_SHUFFLE -> toggleShuffle()
            ACTION_STOP -> stopAndExit()
        }
        return START_NOT_STICKY
    }

    private fun initMediaSession() {
        mediaSession = MediaSession(this, "AutoCocheMusic").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    resumePlayback()
                }

                override fun onPause() {
                    pausePlayback()
                }

                override fun onSkipToNext() {
                    playNext()
                }

                override fun onSkipToPrevious() {
                    playPrev()
                }

                override fun onStop() {
                    stopAndExit()
                }
            })
            isActive = true
        }
    }

    private fun loadAndPlayFolder(treeUri: Uri, folderName: String) {
        currentFolderName = folderName
        startForegroundSafely(buildLoadingNotification(folderName))
        scanJob?.cancel()
        scanJob = serviceScope.launch {
            _uiState.value = _uiState.value.copy(
                isActive = true,
                isPlaying = false,
                folderName = folderName,
                trackTitle = "Buscando canciones...",
                shuffle = shuffleEnabled,
                errorMessage = null
            )

            val found = withContext(Dispatchers.IO) {
                scanAudioFiles(treeUri)
            }

            if (found.isEmpty()) {
                _uiState.value = PlayerUiState(
                    isActive = false,
                    isPlaying = false,
                    folderName = folderName,
                    shuffle = shuffleEnabled,
                    errorMessage = "No se encontraron archivos de música en '$folderName'."
                )
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }

            originalTracks = found
            queue = if (shuffleEnabled) found.shuffled() else found
            currentIndex = 0
            consecutiveErrors = 0
            playTrackAt(0)
        }
    }

    private fun scanAudioFiles(treeUri: Uri): List<AudioTrack> {
        val root = DocumentFile.fromTreeUri(this, treeUri) ?: return emptyList()
        val result = mutableListOf<AudioTrack>()

        fun walk(dir: DocumentFile, depth: Int) {
            if (depth > 3) return
            val children = try {
                dir.listFiles()
            } catch (_: Exception) {
                emptyArray()
            }
            for (file in children) {
                if (file.isDirectory) {
                    walk(file, depth + 1)
                } else if (file.isFile) {
                    val rawName = file.name ?: continue
                    val mime = file.type ?: ""
                    val ext = rawName.substringAfterLast('.', "").lowercase()
                    if (mime.startsWith("audio/") || ext in AUDIO_EXTS) {
                        val cleanTitle = rawName.substringBeforeLast('.')
                        result.add(AudioTrack(cleanTitle, file.uri))
                    }
                }
            }
        }

        walk(root, 0)
        return result.sortedBy { it.name.lowercase() }
    }

    private fun requestFocus(): Boolean {
        val am = audioManager ?: return true
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
        audioFocusRequest = req
        return am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun playTrackAt(index: Int) {
        if (queue.isEmpty()) return
        pausedByTransientFocus = false
        val safeIdx = ((index % queue.size) + queue.size) % queue.size
        currentIndex = safeIdx
        val track = queue[safeIdx]

        releasePlayer()
        requestFocus()

        try {
            val mp = MediaPlayer().apply {
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(this@MusicPlayerService, track.uri)
                setOnPreparedListener { player ->
                    consecutiveErrors = 0
                    player.start()
                    updateMediaSessionState(true, track, player.duration.toLong())
                    updateStateAndNotification(isPlaying = true, track = track)
                }
                setOnCompletionListener {
                    playNext()
                }
                setOnErrorListener { _, _, _ ->
                    consecutiveErrors++
                    if (consecutiveErrors < queue.size.coerceAtMost(5)) {
                        playNext()
                    } else {
                        failAndStop("No se pudieron reproducir los archivos de audio.")
                    }
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
            updateStateAndNotification(isPlaying = true, track = track)
        } catch (_: Exception) {
            consecutiveErrors++
            if (consecutiveErrors < queue.size.coerceAtMost(5)) {
                playNext()
            } else {
                failAndStop("No se pudieron reproducir los archivos de audio.")
            }
        }
    }

    private fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) {
            pausePlayback()
        } else {
            resumePlayback()
        }
    }

    private fun pausePlayback(fromTransientLoss: Boolean = false) {
        if (!fromTransientLoss) {
            pausedByTransientFocus = false
        }
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) {
            mp.pause()
        }
        val track = queue.getOrNull(currentIndex) ?: return
        updateMediaSessionState(false, track, mp.duration.toLong())
        updateStateAndNotification(isPlaying = false, track = track)
    }

    private fun resumePlayback() {
        val mp = mediaPlayer
        if (mp == null) {
            if (queue.isNotEmpty()) playTrackAt(currentIndex)
            return
        }
        requestFocus()
        if (!mp.isPlaying) {
            mp.start()
        }
        val track = queue.getOrNull(currentIndex) ?: return
        updateMediaSessionState(true, track, mp.duration.toLong())
        updateStateAndNotification(isPlaying = true, track = track)
    }

    private fun playNext() {
        if (queue.isEmpty()) return
        playTrackAt(currentIndex + 1)
    }

    private fun playPrev() {
        if (queue.isEmpty()) return
        val mp = mediaPlayer
        if (mp != null && mp.currentPosition > 3500) {
            mp.seekTo(0)
            return
        }
        playTrackAt(currentIndex - 1)
    }

    private fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        val currentTrack = queue.getOrNull(currentIndex)
        if (originalTracks.isNotEmpty()) {
            queue = if (shuffleEnabled) {
                val others = originalTracks.filter { it != currentTrack }.shuffled()
                if (currentTrack != null) listOf(currentTrack) + others else others
            } else {
                originalTracks
            }
            currentIndex = if (currentTrack != null) {
                queue.indexOf(currentTrack).coerceAtLeast(0)
            } else {
                0
            }
        }
        val track = queue.getOrNull(currentIndex)
        if (track != null && _uiState.value.isActive) {
            updateStateAndNotification(isPlaying = mediaPlayer?.isPlaying == true, track = track)
        } else {
            _uiState.value = _uiState.value.copy(
                shuffle = shuffleEnabled,
                currentIndex = currentIndex,
                totalTracks = queue.size
            )
        }
    }

    private fun failAndStop(message: String) {
        pausedByTransientFocus = false
        releasePlayer()
        audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        _uiState.value = PlayerUiState(
            isActive = false,
            isPlaying = false,
            folderName = currentFolderName,
            shuffle = shuffleEnabled,
            errorMessage = message
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopAndExit() {
        releasePlayer()
        audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        _uiState.value = PlayerUiState(shuffle = shuffleEnabled)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateMediaSessionState(isPlaying: Boolean, track: AudioTrack, durationMs: Long) {
        val session = mediaSession ?: return
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, track.name)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, currentFolderName)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs.coerceAtLeast(0L))
            .build()
        session.setMetadata(metadata)

        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_STOP

        val state = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                mediaPlayer?.currentPosition?.toLong() ?: 0L,
                if (isPlaying) 1.0f else 0.0f
            )
            .build()
        session.setPlaybackState(state)
    }

    private fun updateStateAndNotification(isPlaying: Boolean, track: AudioTrack) {
        _uiState.value = PlayerUiState(
            isPlaying = isPlaying,
            isActive = true,
            trackTitle = track.name,
            folderName = currentFolderName,
            currentIndex = currentIndex,
            totalTracks = queue.size,
            shuffle = shuffleEnabled,
            errorMessage = null
        )

        val notif = buildNotification(isPlaying, track)
        startForegroundSafely(notif)
    }

    private fun startForegroundSafely(notif: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (_: Exception) {
            try {
                startForeground(NOTIF_ID, notif)
            } catch (_: Exception) {
            }
        }
    }

    private fun buildLoadingNotification(folderName: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("AutoCoche")
            .setContentText("Buscando música en $folderName...")
            .setOngoing(true)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun buildNotification(isPlaying: Boolean, track: AudioTrack): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevIntent = servicePendingIntent(ACTION_PREV, 1)
        val toggleIntent = servicePendingIntent(ACTION_TOGGLE, 2)
        val nextIntent = servicePendingIntent(ACTION_NEXT, 3)

        val playPauseIcon = if (isPlaying) {
            android.R.drawable.ic_media_pause
        } else {
            android.R.drawable.ic_media_play
        }
        val playPauseLabel = if (isPlaying) "Pausar" else "Reproducir"

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(track.name)
            .setContentText("$currentFolderName · ${currentIndex + 1}/${queue.size}")
            .setContentIntent(openAppIntent)
            .setOngoing(isPlaying)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous,
                    "Anterior",
                    prevIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    playPauseIcon,
                    playPauseLabel,
                    toggleIntent
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next,
                    "Siguiente",
                    nextIntent
                ).build()
            )

        mediaSession?.sessionToken?.let { token ->
            builder.style = Notification.MediaStyle()
                .setMediaSession(token)
                .setShowActionsInCompactView(0, 1, 2)
        }

        return builder.build()
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, MusicPlayerService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Reproducción de música",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Controles del reproductor de carpetas locales de AutoCoche"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun releasePlayer() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    override fun onDestroy() {
        scanJob?.cancel()
        serviceScope.cancel()
        releasePlayer()
        audioFocusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        mediaSession?.isActive = false
        mediaSession?.release()
        super.onDestroy()
    }
}
