package com.example.data.player

import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.media.AudioAttributes as SystemAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.example.data.model.Song
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.*

enum class RepeatState {
    OFF, ALL, ONE
}

class PlayerManager private constructor(private val context: Context) : Player.Listener {

    private val playerScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // Target Media3 ExoPlayer
    private var exoPlayer: ExoPlayer? = null
    private var equalizer: Equalizer? = null

    // Audio Focus & Playback state management
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null

    @Volatile
    private var userWantsPlayback = false

    @Volatile
    private var isDucked = false

    @Volatile
    private var pausedDueToTransientLoss = false

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        Log.d("PlayerManager", "onAudioFocusChange: focusChange = $focusChange, userWantsPlayback = $userWantsPlayback")
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                Log.d("PlayerManager", "AUDIOFOCUS_GAIN: Regained audio focus.")
                // Restore volume if ducked
                if (isDucked) {
                    isDucked = false
                    restorePlayerVolume()
                }
                // Automatically resume playback if temporarily paused by phone call or transient loss
                if (userWantsPlayback && (pausedDueToTransientLoss || exoPlayer?.isPlaying == false)) {
                    Log.d("PlayerManager", "AUDIOFOCUS_GAIN: Resuming playback automatically without user interaction.")
                    pausedDueToTransientLoss = false
                    exoPlayer?.play()
                    _isPlaying.value = true
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                Log.d("PlayerManager", "AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: Ducking volume, maintaining playback.")
                if (userWantsPlayback) {
                    isDucked = true
                    exoPlayer?.volume = if (_isMuted.value) 0f else 0.25f
                }
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                val isPhoneCall = audioManager.mode == AudioManager.MODE_IN_CALL ||
                        audioManager.mode == AudioManager.MODE_IN_COMMUNICATION ||
                        audioManager.mode == AudioManager.MODE_RINGTONE

                if (isPhoneCall) {
                    Log.d("PlayerManager", "AUDIOFOCUS_LOSS_TRANSIENT: Active phone call detected. Pausing temporarily.")
                    pausedDueToTransientLoss = true
                    exoPlayer?.pause()
                    _isPlaying.value = false
                } else {
                    Log.d("PlayerManager", "AUDIOFOCUS_LOSS_TRANSIENT: Non-call transient audio (e.g. ad). Ducking volume to allow continuous playback.")
                    if (userWantsPlayback) {
                        isDucked = true
                        exoPlayer?.volume = if (_isMuted.value) 0f else 0.25f
                    }
                    if (exoPlayer?.isPlaying == false && userWantsPlayback) {
                        pausedDueToTransientLoss = true
                    }
                }
            }

            AudioManager.AUDIOFOCUS_LOSS -> {
                Log.d("PlayerManager", "AUDIOFOCUS_LOSS: Another application took focus (e.g. game launched). Preserving playback without release.")
                // Maintain playback so user can play games with muted sound while music continues.
            }
        }
    }

    private fun restorePlayerVolume() {
        exoPlayer?.let { player ->
            player.volume = if (_isMuted.value) 0f else 1f
        }
    }

    private fun requestAudioFocus(): Boolean {
        val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attributes = SystemAudioAttributes.Builder()
                .setUsage(SystemAudioAttributes.USAGE_MEDIA)
                .setContentType(SystemAudioAttributes.CONTENT_TYPE_MUSIC)
                .build()

            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setAcceptsDelayedFocusGain(true)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener(audioFocusChangeListener, uiHandler)
                .build()

            audioFocusRequest = request
            audioManager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            )
        }
        val granted = (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED ||
                result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED)
        Log.d("PlayerManager", "requestAudioFocus: result = $result (granted = $granted)")
        return granted
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            audioFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
    }

    // Queue & Track State
    private val _currentSong = MutableStateFlow<Song?>(null)
    val currentSong: StateFlow<Song?> = _currentSong.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _queue = MutableStateFlow<List<Song>>(emptyList())
    val queue: StateFlow<List<Song>> = _queue.asStateFlow()

    private var currentQueueIndex = -1

    // Playback settings state
    private val _isShuffleEnabled = MutableStateFlow(false)
    val isShuffleEnabled: StateFlow<Boolean> = _isShuffleEnabled.asStateFlow()

    private val _repeatState = MutableStateFlow(RepeatState.OFF)
    val repeatState: StateFlow<RepeatState> = _repeatState.asStateFlow()

    // Position & Duration (updated periodically)
    private val _currentPosition = MutableStateFlow(0L)
    val currentPosition: StateFlow<Long> = _currentPosition.asStateFlow()

    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()

    // Equalizer details
    private val _eqEnabled = MutableStateFlow(false)
    val eqEnabled: StateFlow<Boolean> = _eqEnabled.asStateFlow()

    private val _eqBandsValues = MutableStateFlow<Map<Int, Short>>(emptyMap()) // Band index -> gain levels
    val eqBandsValues: StateFlow<Map<Int, Short>> = _eqBandsValues.asStateFlow()

    private val _eqBandsNames = MutableStateFlow<List<Int>>(emptyList()) // Center frequencies in Hz
    val eqBandsNames: StateFlow<List<Int>> = _eqBandsNames.asStateFlow()

    private val _eqMinMaxRange = MutableStateFlow(Pair<Short, Short>(-1500, 1500)) // Min and max decibels in milliBel
    val eqMinMaxRange: StateFlow<Pair<Short, Short>> = _eqMinMaxRange.asStateFlow()

    // Sleep Timer state
    private val _sleepTimeRemaining = MutableStateFlow(0L) // Remaining ms (0 means disabled)
    val sleepTimeRemaining: StateFlow<Long> = _sleepTimeRemaining.asStateFlow()

    // Mute and Playback Speed state
    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private var sleepTimerJob: Job? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private var positionUpdater: Runnable? = null

    init {
        initializePlayer()
    }

    private fun initializePlayer() {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(this)
        exoPlayer = player

        // Start position updates
        setupPositionUpdater()

        // Start local playback service early so the MediaSession is prepared before any tracks play.
        try {
            val serviceIntent = Intent(context, PlaybackService::class.java)
            context.startService(serviceIntent)
        } catch (e: Exception) {
            Log.e("PlayerManager", "Failed to start PlaybackService early", e)
        }
    }

    private fun setupPositionUpdater() {
        positionUpdater = object : Runnable {
            override fun run() {
                exoPlayer?.let { player ->
                    if (player.isPlaying) {
                        _currentPosition.value = player.currentPosition
                        _duration.value = player.duration.coerceAtLeast(0L)
                    }
                }
                uiHandler.postDelayed(this, 500)
            }
        }
        uiHandler.post(positionUpdater!!)
    }

    // --- Audio Session Listener to bind Equalizer ---
    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        if (audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
            setupEqualizer(audioSessionId)
        }
    }

    private fun setupEqualizer(sessionId: Int) {
        try {
            if (equalizer != null) {
                equalizer?.release()
            }
            equalizer = Equalizer(0, sessionId).apply {
                enabled = _eqEnabled.value
                
                // Read bands details
                val numBands = numberOfBands.toInt()
                val bandsList = mutableListOf<Int>()
                val bandsLevelsMap = mutableMapOf<Int, Short>()
                
                for (i in 0 until numBands) {
                    bandsList.add(getCenterFreq(i.toShort()) / 1000) // Convert milliHz to Hz
                    bandsLevelsMap[i] = getBandLevel(i.toShort())
                }
                
                _eqBandsNames.value = bandsList
                _eqBandsValues.value = bandsLevelsMap
                
                val range = bandLevelRange
                if (range != null && range.size >= 2) {
                    _eqMinMaxRange.value = Pair(range[0], range[1])
                }
            }
        } catch (e: Exception) {
            Log.e("PlayerManager", "Failed to setup system Equalizer", e)
        }
    }

    // --- Playback controls ---

    fun playSong(song: Song, newQueue: List<Song> = emptyList()) {
        val player = exoPlayer ?: return

        var queueChanged = false
        if (newQueue.isNotEmpty()) {
            if (_queue.value != newQueue) {
                _queue.value = newQueue
                queueChanged = true
            }
            currentQueueIndex = newQueue.indexOfFirst { it.id == song.id }
        } else {
            // If current queue doesn't have it, add it
            val curQueue = _queue.value.toMutableList()
            val idx = curQueue.indexOfFirst { it.id == song.id }
            if (idx == -1) {
                curQueue.add(song)
                _queue.value = curQueue
                currentQueueIndex = curQueue.size - 1
                queueChanged = true
            } else {
                currentQueueIndex = idx
            }
        }

        _currentSong.value = song
        
        Log.d("PlayerManager", "Playing song: ${song.title} from path ${song.playUri}")

        if (queueChanged || player.mediaItemCount != _queue.value.size) {
            val mediaItems = _queue.value.map { qSong ->
                val mediaMetadata = MediaMetadata.Builder()
                    .setTitle(qSong.title)
                    .setArtist(qSong.artist)
                    .setAlbumTitle(qSong.album)
                    .setArtworkUri(qSong.albumArtUrl?.let { Uri.parse(it) })
                    .build()

                MediaItem.Builder()
                    .setMediaId(qSong.id)
                    .setUri(Uri.parse(qSong.playUri))
                    .setMediaMetadata(mediaMetadata)
                    .build()
            }
            if (currentQueueIndex in mediaItems.indices) {
                player.setMediaItems(mediaItems, currentQueueIndex, 0L)
            } else {
                player.setMediaItems(mediaItems)
            }
        } else {
            if (currentQueueIndex in 0 until _queue.value.size) {
                player.seekTo(currentQueueIndex, 0L)
            }
        }
        userWantsPlayback = true
        pausedDueToTransientLoss = false
        requestAudioFocus()
        player.prepare()
        player.play()
        _isPlaying.value = true

        // Start local playback service for persistent notification tray controls
        try {
            val serviceIntent = Intent(context, PlaybackService::class.java)
            context.startService(serviceIntent)
        } catch (e: Exception) {
            Log.e("PlayerManager", "Failed to start PlaybackService", e)
        }
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) {
            userWantsPlayback = false
            pausedDueToTransientLoss = false
            player.pause()
            _isPlaying.value = false
        } else {
            userWantsPlayback = true
            pausedDueToTransientLoss = false
            requestAudioFocus()
            if (player.playbackState == Player.STATE_IDLE && _currentSong.value != null) {
                _currentSong.value?.let { playSong(it) }
            } else {
                player.play()
                _isPlaying.value = true
            }
        }
    }

    fun pause() {
        val player = exoPlayer ?: return
        userWantsPlayback = false
        pausedDueToTransientLoss = false
        player.pause()
        _isPlaying.value = false
    }

    fun seekToFraction(fraction: Float) {
        val player = exoPlayer ?: return
        val durationMs = player.duration
        if (durationMs > 0) {
            val destMs = (durationMs * fraction).toLong()
            player.seekTo(destMs)
            _currentPosition.value = destMs
        }
    }

    fun seekToMillis(ms: Long) {
        exoPlayer?.seekTo(ms)
        _currentPosition.value = ms
    }

    fun playNext() {
        val player = exoPlayer ?: return
        if (player.hasNextMediaItem()) {
            player.seekToNext()
        } else if (_repeatState.value == RepeatState.ALL && _queue.value.isNotEmpty()) {
            player.seekTo(0, 0L)
        }
    }

    fun playPrevious() {
        val player = exoPlayer ?: return
        if (player.hasPreviousMediaItem()) {
            player.seekToPrevious()
        } else if (_repeatState.value == RepeatState.ALL && _queue.value.isNotEmpty()) {
            player.seekTo(_queue.value.size - 1, 0L)
        }
    }

    fun setShuffleEnabled(enabled: Boolean) {
        _isShuffleEnabled.value = enabled
        exoPlayer?.shuffleModeEnabled = enabled
    }

    fun setRepeatState(state: RepeatState) {
        _repeatState.value = state
        exoPlayer?.repeatMode = when (state) {
            RepeatState.OFF -> Player.REPEAT_MODE_OFF
            RepeatState.ALL -> Player.REPEAT_MODE_ALL
            RepeatState.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    fun toggleMute() {
        exoPlayer?.let { player ->
            val muted = !_isMuted.value
            _isMuted.value = muted
            player.volume = if (muted) 0f else if (isDucked) 0.25f else 1f
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        exoPlayer?.let { player ->
            _playbackSpeed.value = speed
            val params = player.playbackParameters.withSpeed(speed)
            player.playbackParameters = params
        }
    }

    // --- Equalizer Tuning ---
    fun toggleEqualizer(enabled: Boolean) {
        _eqEnabled.value = enabled
        equalizer?.enabled = enabled
    }

    fun setEqualizerBandValue(bandIndex: Short, value: Short) {
        try {
            equalizer?.setBandLevel(bandIndex, value)
            val updatedBands = _eqBandsValues.value.toMutableMap()
            updatedBands[bandIndex.toInt()] = value
            _eqBandsValues.value = updatedBands
        } catch (e: Exception) {
            Log.e("PlayerManager", "Failed to change equalizer band $bandIndex to level $value", e)
        }
    }

    // --- Sleep Timer Settings ---
    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _sleepTimeRemaining.value = 0
            return
        }

        val totalMs = minutes * 60 * 1000L
        _sleepTimeRemaining.value = totalMs
        
        sleepTimerJob = playerScope.launch {
            var timeLeft = totalMs
            while (timeLeft > 0) {
                delay(1000)
                timeLeft -= 1000
                _sleepTimeRemaining.value = timeLeft.coerceAtLeast(0)
            }
            // Timer expired, pause playback!
            Log.d("PlayerManager", "Sleep Timer expired. Pausing audio player.")
            userWantsPlayback = false
            pausedDueToTransientLoss = false
            abandonAudioFocus()
            exoPlayer?.pause()
            _isPlaying.value = false
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        _sleepTimeRemaining.value = 0L
    }

    // --- ExoPlayer Listeners ---
    override fun onIsPlayingChanged(isPlaying: Boolean) {
        _isPlaying.value = isPlaying
        Log.d("PlayerManager", "[STATE CHANGE] onIsPlayingChanged: isPlaying = $isPlaying (Player holds the current active state: ${_currentSong.value?.title})")
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        Log.d("PlayerManager", "[STATE CHANGE] onPlayWhenReadyChanged: playWhenReady = $playWhenReady, reason = $reason")
        if (playWhenReady) {
            userWantsPlayback = true
            pausedDueToTransientLoss = false
            requestAudioFocus()
        } else {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST ||
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                userWantsPlayback = false
                pausedDueToTransientLoss = false
            }
        }
    }

    override fun onPlaybackStateChanged(state: Int) {
        val stateString = when (state) {
            Player.STATE_IDLE -> "STATE_IDLE"
            Player.STATE_BUFFERING -> "STATE_BUFFERING"
            Player.STATE_READY -> "STATE_READY"
            Player.STATE_ENDED -> "STATE_ENDED"
            else -> "STATE_UNKNOWN"
        }
        Log.d("PlayerManager", "[STATE CHANGE] onPlaybackStateChanged: state = $stateString")
        exoPlayer?.let { player ->
            _duration.value = player.duration.coerceAtLeast(0)
            Log.d("PlayerManager", "[STATE CHANGE] Updated details - duration: ${player.duration} ms, currentPosition: ${player.currentPosition} ms")
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val reasonString = when (reason) {
            Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "REASON_REPEAT"
            Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> "REASON_AUTO"
            Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> "REASON_SEEK"
            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> "REASON_PLAYLIST_CHANGED"
            else -> "REASON_UNKNOWN"
        }
        Log.d("PlayerManager", "[STATE CHANGE] onMediaItemTransition: transition reason = $reasonString, item = ${mediaItem?.mediaMetadata?.title}")
        val player = exoPlayer ?: return
        val index = player.currentMediaItemIndex
        val q = _queue.value
        if (index in q.indices) {
            currentQueueIndex = index
            val song = q[index]
            _currentSong.value = song
            _duration.value = player.duration.coerceAtLeast(0L)
            Log.d("PlayerManager", "[STATE CHANGE] Active song updated to: ${song.title} by ${song.artist}")
        }
    }

    fun getExoPlayer(): ExoPlayer? = exoPlayer

    fun updateCurrentSongFavorite(isFavorite: Boolean) {
        val current = _currentSong.value ?: return
        _currentSong.value = current.copy(isFavorite = isFavorite)
        val updatedQueue = _queue.value.map { song ->
            if (song.id == current.id) song.copy(isFavorite = isFavorite) else song
        }
        _queue.value = updatedQueue
    }

    fun release() {
        userWantsPlayback = false
        abandonAudioFocus()
        uiHandler.removeCallbacksAndMessages(null)
        sleepTimerJob?.cancel()
        playerScope.cancel()
        try {
            val serviceIntent = Intent(context, PlaybackService::class.java)
            context.stopService(serviceIntent)
        } catch (e: Exception) {
            Log.e("PlayerManager", "Failed to stop PlaybackService on release", e)
        }
        try {
            equalizer?.release()
        } catch (e: Exception) {}
        exoPlayer?.release()
        INSTANCE = null
    }

    companion object {
        @Volatile
        private var INSTANCE: PlayerManager? = null

        fun getInstance(context: Context): PlayerManager {
            return INSTANCE ?: synchronized(this) {
                val instance = PlayerManager(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }
    }
}
