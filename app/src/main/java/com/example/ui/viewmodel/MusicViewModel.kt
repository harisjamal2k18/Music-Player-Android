package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.database.MusicDatabase
import com.example.data.model.DownloadJob
import com.example.data.model.Playlist
import com.example.data.model.Song
import com.example.data.player.PlayerManager
import com.example.data.player.RepeatState
import com.example.data.repository.MusicRepository
import com.example.data.repository.SafeResolverManager
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class MusicViewModel(
    private val repository: MusicRepository,
    private val playerManager: PlayerManager,
    private val appContext: Context
) : ViewModel() {

    // --- State Streams ---
    val allSongs: StateFlow<List<Song>> = repository.allSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localSongs: StateFlow<List<Song>> = repository.localSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadedSongs: StateFlow<List<Song>> = repository.downloadedSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteSongs: StateFlow<List<Song>> = repository.favoriteSongs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<Playlist>> = repository.allPlaylists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadJobs: StateFlow<List<DownloadJob>> = repository.downloadJobs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- Player Synchronization ---
    val currentSong: StateFlow<Song?> = playerManager.currentSong
    val isPlaying: StateFlow<Boolean> = playerManager.isPlaying
    val currentPosition: StateFlow<Long> = playerManager.currentPosition
    val duration: StateFlow<Long> = playerManager.duration
    val playQueue: StateFlow<List<Song>> = playerManager.queue
    val isShuffleEnabled: StateFlow<Boolean> = playerManager.isShuffleEnabled
    val repeatState: StateFlow<RepeatState> = playerManager.repeatState
    val sleepTimeRemaining: StateFlow<Long> = playerManager.sleepTimeRemaining
    val isMuted: StateFlow<Boolean> = playerManager.isMuted
    val playbackSpeed: StateFlow<Float> = playerManager.playbackSpeed

    // --- Equalizer State Streams ---
    val eqEnabled: StateFlow<Boolean> = playerManager.eqEnabled
    val eqBandsValues: StateFlow<Map<Int, Short>> = playerManager.eqBandsValues
    val eqBandsNames: StateFlow<List<Int>> = playerManager.eqBandsNames
    val eqMinMaxRange: StateFlow<Pair<Short, Short>> = playerManager.eqMinMaxRange

    // --- Media Scanner Scanning Status ---
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scannedSongsCount = MutableStateFlow<Int?>(null)
    val scannedSongsCount: StateFlow<Int?> = _scannedSongsCount.asStateFlow()

    // --- Social Link Downloader Status ---
    private val _downloadStatus = MutableStateFlow<String?>(null)
    val downloadStatus: StateFlow<String?> = _downloadStatus.asStateFlow()

    private val sharedPrefs = appContext.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)

    // --- Settings Preferences ---
    private val _themeMode = MutableStateFlow(sharedPrefs.getString("theme_mode", "system") ?: "system") // light, dark, system
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _audioQuality = MutableStateFlow(sharedPrefs.getString("audio_quality", "High (320kbps)") ?: "High (320kbps)") // Low, Medium, High
    val audioQuality: StateFlow<String> = _audioQuality.asStateFlow()

    private val _customExtractorUrl = MutableStateFlow(sharedPrefs.getString("custom_extractor_url", "") ?: "")
    val customExtractorUrl: StateFlow<String> = _customExtractorUrl.asStateFlow()

    init {
        Log.d("MusicViewModel", "MusicViewModel initialized successfully.")
    }

    // --- Preferences Control ---
    fun setThemeMode(mode: String) {
        _themeMode.value = mode
        sharedPrefs.edit().putString("theme_mode", mode).apply()
    }

    fun setAudioQuality(quality: String) {
        _audioQuality.value = quality
        sharedPrefs.edit().putString("audio_quality", quality).apply()
    }

    fun setCustomExtractorUrl(url: String) {
        _customExtractorUrl.value = url.trim()
        sharedPrefs.edit().putString("custom_extractor_url", url.trim()).apply()
    }

    fun clearAppCache() {
        viewModelScope.launch {
            try {
                appContext.cacheDir.deleteRecursively()
                val offlineDownloads = File(appContext.filesDir, "downloads")
                if (offlineDownloads.exists()) {
                    // Don't delete downloaded songs folder to preserve active downloads, but clear unused tmp
                    val temp = File(offlineDownloads, "temp")
                    if (temp.exists()) temp.deleteRecursively()
                }
            } catch (e: Exception) {
                Log.e("MusicViewModel", "Failed to clear directories.", e)
            }
        }
    }

    // --- Manual Sort Ordering Persistence ---
    fun getSavedManualTracksOrder(): List<String> {
        val raw = sharedPrefs.getString("manual_tracks_order", null) ?: return emptyList()
        return if (raw.isEmpty()) emptyList() else raw.split("|||")
    }

    fun saveManualTracksOrder(order: List<String>) {
        sharedPrefs.edit().putString("manual_tracks_order", order.joinToString("|||")).apply()
    }

    fun getSavedTracksTabSortOrder(): String {
        return sharedPrefs.getString("tracks_tab_sort_order", "A-Z") ?: "A-Z"
    }

    fun saveTracksTabSortOrder(order: String) {
        sharedPrefs.edit().putString("tracks_tab_sort_order", order).apply()
    }

    fun getSavedPlaylistManualOrder(type: String, customPlaylistId: Long?): List<String> {
        val key = "manual_order_${type}" + (if (customPlaylistId != null) "_$customPlaylistId" else "")
        val raw = sharedPrefs.getString(key, null) ?: return emptyList()
        return if (raw.isEmpty()) emptyList() else raw.split("|||")
    }

    fun savePlaylistManualOrder(type: String, customPlaylistId: Long?, order: List<String>) {
        val key = "manual_order_${type}" + (if (customPlaylistId != null) "_$customPlaylistId" else "")
        sharedPrefs.edit().putString(key, order.joinToString("|||")).apply()
    }

    fun getSavedPlaylistSortOrder(type: String, customPlaylistId: Long?): String {
        val key = "sort_order_${type}" + (if (customPlaylistId != null) "_$customPlaylistId" else "")
        return sharedPrefs.getString(key, "Default") ?: "Default"
    }

    fun savePlaylistSortOrder(type: String, customPlaylistId: Long?, order: String) {
        val key = "sort_order_${type}" + (if (customPlaylistId != null) "_$customPlaylistId" else "")
        sharedPrefs.edit().putString(key, order).apply()
    }

    fun getSavedManualTracksLocked(): Boolean {
        return sharedPrefs.getBoolean("manual_tracks_locked", false)
    }

    fun saveManualTracksLocked(locked: Boolean) {
        sharedPrefs.edit().putBoolean("manual_tracks_locked", locked).apply()
    }

    fun getSavedPlaylistManualLocked(type: String, customPlaylistId: Long?): Boolean {
        val key = "manual_locked_${type}" + (if (customPlaylistId != null) "_$customPlaylistId" else "")
        return sharedPrefs.getBoolean(key, false)
    }

    fun savePlaylistManualLocked(type: String, customPlaylistId: Long?, locked: Boolean) {
        val key = "manual_locked_${type}" + (if (customPlaylistId != null) "_$customPlaylistId" else "")
        sharedPrefs.edit().putBoolean(key, locked).apply()
    }

    // --- Player Commands ---
    fun playSong(song: Song, customQueue: List<Song> = emptyList()) {
        playerManager.playSong(song, customQueue)
    }

    fun togglePlayPause() {
        playerManager.togglePlayPause()
    }

    fun pause() {
        playerManager.pause()
    }

    fun seekToFraction(fraction: Float) {
        playerManager.seekToFraction(fraction)
    }

    fun seekToMillis(ms: Long) {
        playerManager.seekToMillis(ms)
    }

    fun seekForward() {
        val target = (currentPosition.value + 10000L).coerceAtMost(duration.value)
        seekToMillis(target)
    }

    fun seekBackward() {
        val target = (currentPosition.value - 10000L).coerceAtLeast(0L)
        seekToMillis(target)
    }

    fun toggleFavorite(song: Song) {
        viewModelScope.launch {
            val newFav = !song.isFavorite
            repository.toggleFavorite(song.id, newFav)
            playerManager.currentSong.value?.let { current ->
                if (current.id == song.id) {
                    playerManager.updateCurrentSongFavorite(newFav)
                }
            }
        }
    }

    fun playNext() {
        playerManager.playNext()
    }

    fun playPrevious() {
        playerManager.playPrevious()
    }

    fun toggleMute() {
        playerManager.toggleMute()
    }

    fun setPlaybackSpeed(speed: Float) {
        playerManager.setPlaybackSpeed(speed)
    }

    fun toggleShuffle() {
        playerManager.setShuffleEnabled(!isShuffleEnabled.value)
    }

    fun cycleRepeatState() {
        val nextState = when (repeatState.value) {
            RepeatState.OFF -> RepeatState.ALL
            RepeatState.ALL -> RepeatState.ONE
            RepeatState.ONE -> RepeatState.OFF
        }
        playerManager.setRepeatState(nextState)
    }

    // --- Sleep Timer ---
    fun setSleepTimer(minutes: Int) {
        playerManager.setSleepTimer(minutes)
    }

    fun cancelSleepTimer() {
        playerManager.cancelSleepTimer()
    }

    // --- EQ Commands ---
    fun toggleEqualizer(enabled: Boolean) {
        playerManager.toggleEqualizer(enabled)
    }

    fun setEqualizerBandValue(bandIndex: Int, value: Short) {
        playerManager.setEqualizerBandValue(bandIndex.toShort(), value)
    }

    // --- Room / Playlist Operations ---
    fun createPlaylist(name: String, desc: String? = null) {
        viewModelScope.launch {
            repository.createPlaylist(name, desc)
        }
    }

    fun createPlaylistAndAddSong(name: String, desc: String? = null, songId: String) {
        viewModelScope.launch {
            val playlistId = repository.createPlaylist(name, desc)
            repository.addSongToPlaylist(playlistId, songId)
        }
    }

    fun addSongToPlaylist(playlistId: Long, songId: String) {
        viewModelScope.launch {
            repository.addSongToPlaylist(playlistId, songId)
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: String) {
        viewModelScope.launch {
            repository.removeSongFromPlaylist(playlistId, songId)
        }
    }

    fun deletePlaylist(playlist: Playlist) {
        viewModelScope.launch {
            repository.deletePlaylist(playlist)
        }
    }

    fun getSongsForPlaylist(playlistId: Long): Flow<List<Song>> {
        return repository.getSongsForPlaylist(playlistId)
    }

    // --- Downloading Logic ---
    fun startDownload(song: Song) {
        repository.startDownload(appContext, song)
    }

    fun cancelDownload(job: DownloadJob) {
        repository.cancelDownload(appContext, job)
    }

    // --- Media scanning ---
    fun scanDeviceLibrary() {
        viewModelScope.launch {
            _isScanning.value = true
            _scannedSongsCount.value = null
            try {
                val count = repository.scanLocalMedia(appContext)
                _scannedSongsCount.value = count
            } catch (e: Exception) {
                Log.e("MusicViewModel", "Failed scan track operation", e)
                _scannedSongsCount.value = 0
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun scanCustomFolder(folderUri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            _scannedSongsCount.value = null
            try {
                val count = repository.scanLocalFolder(appContext, folderUri)
                _scannedSongsCount.value = count
            } catch (e: Exception) {
                Log.e("MusicViewModel", "Failed custom folder scan operation", e)
                _scannedSongsCount.value = 0
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun clearScannedSongsStatus() {
        _scannedSongsCount.value = null
    }

    // --- Custom Direct Link ---
    fun addCustomTrack(title: String, artist: String, album: String, url: String, isVideo: Boolean) {
        viewModelScope.launch {
            try {
                val newSong = repository.addCustomTrack(title, artist, album, url, isVideo)
                Log.d("MusicViewModel", "Added custom url string track successfully: ${newSong.title}")
            } catch (e: Exception) {
                Log.e("MusicViewModel", "Failed adding custom link", e)
            }
        }
    }

    fun downloadFromLink(url: String, isVideo: Boolean, customTitle: String? = null) {
        viewModelScope.launch {
            val sanitizedUrl = SafeResolverManager.sanitizeUrl(url)
            
            // 1. URL Pre-validation & Syntax Check
            val validation = SafeResolverManager.preValidateUrl(sanitizedUrl)
            if (validation is SafeResolverManager.ValidationResult.Error) {
                _downloadStatus.value = "Error: ${validation.message}"
                return@launch
            }

            _downloadStatus.value = "Verifying link integrity..."
            try {
                // 2. High-speed Direct-Media stream check (bypasses heavy external API calls if already direct)
                var song = SafeResolverManager.probeIfDirectMedia(sanitizedUrl)
                if (song != null) {
                    val finalTitle = customTitle?.trim()?.takeIf { it.isNotEmpty() } ?: song.title
                    song = song.copy(title = finalTitle)
                    
                    // Insert verified stream details directly into repository database
                    repository.addCustomTrack(
                        title = song.title,
                        artist = song.artist,
                        album = song.album,
                        url = song.url,
                        isVideo = song.isVideo
                    )
                    
                    _downloadStatus.value = "Direct link verified! Starting download..."
                    startDownload(song)
                    _downloadStatus.value = "Success! Saved in download queue."
                    return@launch
                }

                // 3. Normal resolving strategy via API Scraper endpoints
                _downloadStatus.value = "Resolving link details..."
                val customExtractor = _customExtractorUrl.value.takeIf { it.isNotBlank() }
                val resolvedSong = repository.resolveSocialLink(sanitizedUrl, isVideo, customTitle, customExtractor)
                
                _downloadStatus.value = "Link resolved! Starting background download..."
                startDownload(resolvedSong)
                _downloadStatus.value = "Success! Saved in download queue."
            } catch (e: Exception) {
                Log.e("MusicViewModel", "Failed download from link $sanitizedUrl", e)
                val friendlyMessage = SafeResolverManager.getFriendlyErrorMessage(e, sanitizedUrl)
                _downloadStatus.value = friendlyMessage
            }
        }
    }

    fun clearDownloadStatus() {
        _downloadStatus.value = null
    }

    fun deleteTrack(song: Song) {
        viewModelScope.launch {
            if (playerManager.currentSong.value?.id == song.id) {
                if (playerManager.queue.value.size > 1) {
                    playNext()
                } else {
                    pause()
                }
            }
            repository.deleteTrack(song)
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Note: Singleton PlayerManager lives with application context, so we do not release it on single screen VM clear.
    }
}

// Universal Self-Contained ViewModelProvider.Factory
class MusicViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MusicViewModel::class.java)) {
            val database = MusicDatabase.getDatabase(context)
            val repository = MusicRepository(database.songDao())
            val playerManager = PlayerManager.getInstance(context)
            @Suppress("UNCHECKED_CAST")
            return MusicViewModel(repository, playerManager, context.applicationContext) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class mapping")
    }
}
