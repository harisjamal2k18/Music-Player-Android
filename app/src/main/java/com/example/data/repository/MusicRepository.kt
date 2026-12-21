package com.example.data.repository

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.database.SongDao
import com.example.data.download.DownloadWorker
import com.example.data.model.DownloadJob
import com.example.data.model.Playlist
import com.example.data.model.PlaylistSongCrossRef
import com.example.data.model.Song
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DefinitiveExtractionException(message: String) : java.io.IOException(message)

class MusicRepository(private val songDao: SongDao) {

    private val repositoryScope = CoroutineScope(Dispatchers.IO)

    // Flow API streams with automatic high-fidelity metadata deduplication
    val allSongs: Flow<List<Song>> = songDao.getAllSongs().map { deduplicateSongs(it) }
    val localSongs: Flow<List<Song>> = songDao.getLocalSongs().map { deduplicateSongs(it) }
    val downloadedSongs: Flow<List<Song>> = songDao.getDownloadedSongs().map { deduplicateSongs(it) }
    val favoriteSongs: Flow<List<Song>> = songDao.getFavoriteSongs().map { deduplicateSongs(it) }
    val allPlaylists: Flow<List<Playlist>> = songDao.getAllPlaylists()
    val downloadJobs: Flow<List<DownloadJob>> = songDao.getAllDownloadJobs()

    private fun deduplicateSongs(songs: List<Song>): List<Song> {
        val groups = songs.groupBy { song ->
            val normalizedTitle = song.title.lowercase().trim()
            val normalizedArtist = song.artist.lowercase().trim()
            val durationSec = song.duration / 1000
            "$normalizedTitle|$normalizedArtist|$durationSec"
        }
        return groups.map { (_, groupList) ->
            if (groupList.size <= 1) {
                groupList.first()
            } else {
                // Find the best song among duplicates
                var bestSong = groupList.first()
                for (song in groupList) {
                    if (song.isFavorite && !bestSong.isFavorite) {
                        bestSong = song
                    } else if (song.isFavorite == bestSong.isFavorite) {
                        val songHasLocal = song.isDownloaded && song.localUri != null
                        val bestHasLocal = bestSong.isDownloaded && bestSong.localUri != null
                        if (songHasLocal && !bestHasLocal) {
                            bestSong = song
                        } else if (songHasLocal == bestHasLocal) {
                            if (song.isLocal && !bestSong.isLocal) {
                                bestSong = song
                            }
                        }
                    }
                }
                bestSong
            }
        }
    }

    init {
        repositoryScope.launch {
            prepopulateDefaultStreamsIfEmpty()
        }
    }

    private suspend fun prepopulateDefaultStreamsIfEmpty() {
        val currentSongs = songDao.getAllSongs().first()
        if (currentSongs.isEmpty()) {
            Log.d("MusicRepository", "Database is empty! Prepopulating high-quality streaming catalog.")
            val sampleSongs = listOf(
                Song(
                    id = "stream_1",
                    title = "Lofi Sunset Breeze",
                    artist = "Sonic Voyager",
                    album = "Chillhop Journeys",
                    duration = 212000L, // ~3.5 min
                    url = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3",
                    albumArtUrl = "https://images.unsplash.com/photo-1518609878373-06d740f60d8b?w=400"
                ),
                Song(
                    id = "stream_2",
                    title = "Retro Synthwave Drive",
                    artist = "Neon Pixel",
                    album = "Grid Runner Ost",
                    duration = 185000L,
                    url = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-2.mp3",
                    albumArtUrl = "https://images.unsplash.com/photo-1508700115892-45ecd05ae2ad?w=400"
                ),
                Song(
                    id = "stream_3",
                    title = "Midnight Coffee Jazz",
                    artist = "Miles Duo",
                    album = "Cafe Sessions",
                    duration = 344000L,
                    url = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-3.mp3",
                    albumArtUrl = "https://images.unsplash.com/photo-1511192336575-5a79af67a629?w=400"
                ),
                Song(
                    id = "stream_4",
                    title = "Ambient Space Waves",
                    artist = "Solar Nebula",
                    album = "Cosmic Meditation",
                    duration = 270000L,
                    url = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-4.mp3",
                    albumArtUrl = "https://images.unsplash.com/photo-1462331940025-496dfbfc7564?w=400"
                ),
                Song(
                    id = "stream_bunny",
                    title = "Big Buck Bunny Cinema",
                    artist = "Blender Foundation",
                    album = "Open Movie Project",
                    duration = 600000L,
                    url = "https://storage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
                    isVideo = true,
                    albumArtUrl = "https://images.unsplash.com/photo-1536440136628-849c177e76a1?w=400"
                ),
                Song(
                    id = "stream_sintel",
                    title = "Sintel Film Trailer",
                    artist = "Blender Foundation",
                    album = "Open Movie Project",
                    duration = 52000L,
                    url = "https://storage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4",
                    isVideo = true,
                    albumArtUrl = "https://images.unsplash.com/photo-1542204172-e70528091869?w=400"
                )
            )
            songDao.insertSongs(sampleSongs)
        }
    }

    // --- Device Scan Method ---
    suspend fun scanLocalMedia(context: Context): Int = withContext(Dispatchers.IO) {
        val contentResolver = context.contentResolver
        val audioUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        
        // No strict IS_MUSIC filter to allow all audio sources (WhatsApp, recordings, etc.)
        val audioProjection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED
        )

        var scannedCount = 0
        val scannedSongs = mutableListOf<Song>()

        // Pre-fetch already scanned songs from the Room database to bypass heavy MediaMetadataRetriever calls
        val existingSongsMap = try {
            songDao.getAllSongs().first().associateBy { it.id }
        } catch (e: Exception) {
            emptyMap()
        }

        // 1. Scan Audio Files
        try {
            val cursor = contentResolver.query(audioUri, audioProjection, null, null, null)
            cursor?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val dateAddedCol = c.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)

                while (c.moveToNext()) {
                    val mediaId = if (idCol != -1) c.getLong(idCol) else continue
                    val songId = "local_$mediaId"

                    // If already processed and stored in database, reuse it directly to avoid expensive disk/Metadata extraction
                    val existing = existingSongsMap[songId]
                    if (existing != null) {
                        scannedSongs.add(existing)
                        scannedCount++
                        continue
                    }

                    val title = if (titleCol != -1) c.getString(titleCol) ?: "Unknown Track" else "Unknown Track"
                    val artist = if (artistCol != -1) c.getString(artistCol) ?: "Unknown Artist" else "Unknown Artist"
                    val album = if (albumCol != -1) c.getString(albumCol) ?: "Unknown Album" else "Unknown Album"
                    val albumId = if (albumIdCol != -1) c.getLong(albumIdCol) else -1L
                    val duration = if (durationCol != -1) c.getLong(durationCol) else 0L
                    val dateAddedSec = if (dateAddedCol != -1) c.getLong(dateAddedCol) else 0L
                    val dateAddedMs = if (dateAddedSec > 0L) dateAddedSec * 1000L else System.currentTimeMillis()
                    
                    val fileUri = ContentUris.withAppendedId(audioUri, mediaId).toString()

                    var artPath: String? = null
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, Uri.parse(fileUri))
                        val artBytes = retriever.embeddedPicture
                        if (artBytes != null) {
                            val artDir = File(context.cacheDir, "album_art").apply { mkdirs() }
                            val artFile = File(artDir, "art_local_$mediaId.jpg")
                            java.io.FileOutputStream(artFile).use { out ->
                                out.write(artBytes)
                            }
                            artPath = "file://${artFile.absolutePath}"
                        }
                    } catch (ex: Exception) {
                        Log.w("MusicRepository", "No embedded artwork found for local_$mediaId via retriever: ${ex.message}")
                    } finally {
                        try {
                            retriever.release()
                        } catch (ex: Exception) {
                            // ignored
                        }
                    }

                    if (artPath == null && albumId != -1L) {
                        artPath = "content://media/external/audio/albumart/$albumId"
                    }

                    val song = Song(
                        id = songId,
                        title = title,
                        artist = artist,
                        album = album,
                        duration = duration,
                        url = fileUri,
                        localUri = fileUri,
                        isDownloaded = false,
                        isLocal = true,
                        isVideo = false,
                        albumArtUrl = artPath,
                        dateAdded = dateAddedMs
                    )
                    scannedSongs.add(song)
                    scannedCount++
                }
            }
        } catch (e: Exception) {
            Log.e("MusicRepository", "Failed to scan Audio MediaStore", e)
        }

        // 2. Scan Video Files
        val videoUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val videoProjection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_ADDED
        )
        try {
            val cursor = contentResolver.query(videoUri, videoProjection, null, null, null)
            cursor?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.Video.Media._ID)
                val titleCol = c.getColumnIndex(MediaStore.Video.Media.TITLE)
                val durationCol = c.getColumnIndex(MediaStore.Video.Media.DURATION)
                val dateAddedCol = c.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)

                while (c.moveToNext()) {
                    val mediaId = if (idCol != -1) c.getLong(idCol) else continue
                    val songId = "local_video_$mediaId"

                    // If already processed and stored in database, reuse it directly list
                    val existing = existingSongsMap[songId]
                    if (existing != null) {
                        scannedSongs.add(existing)
                        scannedCount++
                        continue
                    }

                    val title = if (titleCol != -1) c.getString(titleCol) ?: "Unknown Video" else "Unknown Video"
                    val duration = if (durationCol != -1) c.getLong(durationCol) else 0L
                    val dateAddedSec = if (dateAddedCol != -1) c.getLong(dateAddedCol) else 0L
                    val dateAddedMs = if (dateAddedSec > 0L) dateAddedSec * 1000L else System.currentTimeMillis()

                    val fileUri = ContentUris.withAppendedId(videoUri, mediaId).toString()

                    val song = Song(
                        id = songId,
                        title = title,
                        artist = "Local Video",
                        album = "Device Videos",
                        duration = duration,
                        url = fileUri,
                        localUri = fileUri,
                        isDownloaded = false,
                        isLocal = true,
                        isVideo = true,
                        albumArtUrl = "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400",
                        dateAdded = dateAddedMs
                    )
                    scannedSongs.add(song)
                    scannedCount++
                }
            }
        } catch (e: Exception) {
            Log.e("MusicRepository", "Failed to scan Video MediaStore", e)
        }

        // Insert all scanned media files into local Room database
        if (scannedSongs.isNotEmpty()) {
            songDao.insertSongs(scannedSongs)
        }

        scannedCount
    }

    // --- Custom Folder Scan Method via Document Tree URI ---
    suspend fun scanLocalFolder(context: Context, folderUri: Uri): Int = withContext(Dispatchers.IO) {
        val contentResolver = context.contentResolver
        
        // Take persistable permission so we can access it across app restarts
        try {
            val takeFlags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            contentResolver.takePersistableUriPermission(folderUri, takeFlags)
        } catch (e: Exception) {
            Log.e("MusicRepository", "Failed taking persistable permission for $folderUri", e)
        }

        var scannedCount = 0
        val scannedSongs = mutableListOf<Song>()

        // Pre-fetch already scanned songs from the Room database to bypass heavy MediaMetadataRetriever calls
        val existingSongsMap = try {
            songDao.getAllSongs().first().associateBy { it.id }
        } catch (e: Exception) {
            emptyMap()
        }
        
        try {
            val treeId = DocumentsContract.getTreeDocumentId(folderUri)
            
            // Queue for directory IDs so we can scan subdirectories too
            val dirQueue = java.util.ArrayDeque<String>()
            dirQueue.add(treeId)

            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )

            while (dirQueue.isNotEmpty()) {
                val currentDirId = dirQueue.poll()
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(folderUri, currentDirId)

                val cursor = contentResolver.query(childrenUri, projection, null, null, null)
                cursor?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)

                    while (c.moveToNext()) {
                        val childId = c.getString(idCol)
                        val displayName = c.getString(nameCol) ?: "Unknown File"
                        val mimeType = c.getString(mimeCol) ?: ""

                        if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                            // Subfolder found, queue for scanning
                            dirQueue.add(childId)
                        } else if (mimeType.startsWith("audio/") || 
                                   mimeType.startsWith("video/") || 
                                   displayName.endsWith(".mp3", ignoreCase = true) || 
                                   displayName.endsWith(".m4a", ignoreCase = true) || 
                                   displayName.endsWith(".wav", ignoreCase = true) ||
                                   displayName.endsWith(".ogg", ignoreCase = true) ||
                                   displayName.endsWith(".aac", ignoreCase = true) ||
                                   displayName.endsWith(".flac", ignoreCase = true) ||
                                   displayName.endsWith(".mp4", ignoreCase = true)) {
                            
                            val isVideo = mimeType.startsWith("video/") || displayName.endsWith(".mp4", ignoreCase = true)
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(folderUri, childId)
                            val songId = "folder_${childId.hashCode()}"

                            // If already processed and stored in database, reuse it directly to avoid duplicate expensive metadata retrieval
                            val existing = existingSongsMap[songId]
                            if (existing != null) {
                                scannedSongs.add(existing)
                                scannedCount++
                                continue
                            }

                            var title = displayName.substringBeforeLast(".")
                            var artist = "Local Folder"
                            var album = "Local Folder"
                            var duration = 0L

                            var artPath: String? = null

                            // Parse metadata tags using MediaMetadataRetriever
                            val retriever = android.media.MediaMetadataRetriever()
                            try {
                                retriever.setDataSource(context, docUri)
                                val tagTitle = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                                val tagArtist = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                                val tagAlbum = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)
                                val durationStr = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                                val artBytes = retriever.embeddedPicture
                                
                                if (!tagTitle.isNullOrBlank()) title = tagTitle
                                if (!tagArtist.isNullOrBlank()) artist = tagArtist
                                if (!tagAlbum.isNullOrBlank()) album = tagAlbum
                                if (durationStr != null) {
                                    duration = durationStr.toLongOrNull() ?: 0L
                                }
                                if (artBytes != null) {
                                    val artDir = File(context.cacheDir, "album_art").apply { mkdirs() }
                                    val artFile = File(artDir, "art_folder_${childId.hashCode()}.jpg")
                                    java.io.FileOutputStream(artFile).use { out ->
                                        out.write(artBytes)
                                    }
                                    artPath = "file://${artFile.absolutePath}"
                                }
                            } catch (e: Exception) {
                                Log.e("MusicRepository", "Could not parse metadata for $displayName, fallback to filename", e)
                                val cleanName = displayName.substringBeforeLast(".")
                                val parts = cleanName.split(" - ", "-", limit = 2)
                                if (parts.size == 2) {
                                    artist = parts[0].trim()
                                    title = parts[1].trim()
                                } else {
                                    title = cleanName.trim()
                                }
                            } finally {
                                try {
                                    retriever.release()
                                } catch (ex: Exception) {
                                    // ignored
                                }
                            }

                            val song = Song(
                                id = songId,
                                title = title,
                                artist = artist,
                                album = album,
                                duration = duration,
                                url = docUri.toString(),
                                localUri = docUri.toString(),
                                isDownloaded = false,
                                isLocal = true,
                                isVideo = isVideo,
                                albumArtUrl = if (isVideo) {
                                    "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400"
                                } else {
                                    artPath ?: "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=400"
                                }
                            )
                            scannedSongs.add(song)
                            scannedCount++
                        }
                    }
                }
            }

            if (scannedSongs.isNotEmpty()) {
                songDao.insertSongs(scannedSongs)
            }
        } catch (e: Exception) {
            Log.e("MusicRepository", "Failed to scan folder with tree URI: $folderUri", e)
        }
        scannedCount
    }

    // --- Add Direct Custom URLs ---
    suspend fun addCustomTrack(
        title: String,
        artist: String,
        album: String,
        url: String,
        isVideo: Boolean
    ): Song = withContext(Dispatchers.IO) {
        val uniqueId = "custom_${UUID.randomUUID().hashCode()}"
        val albumArtPlaceholder = if (isVideo) {
            "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400"
        } else {
            "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=400"
        }
        
        val song = Song(
            id = uniqueId,
            title = title,
            artist = artist,
            album = album,
            duration = if (isVideo) 120000L else 180000L, // Estimated / loaded on play
            url = url,
            localUri = null,
            isDownloaded = false,
            isLocal = false,
            isVideo = isVideo,
            albumArtUrl = albumArtPlaceholder
        )
        songDao.insertSong(song)
        song
    }

    // --- Delete custom track ---
    suspend fun deleteTrack(song: Song) = withContext(Dispatchers.IO) {
        if (song.localUri != null) {
            try {
                val file = File(song.localUri)
                if (file.exists()) {
                    file.delete()
                }
            } catch (e: Exception) {
                Log.e("MusicRepository", "Failed to delete physical media file", e)
            }
        }
        songDao.deleteSong(song)
        songDao.deleteDownloadJob(song.url)
    }

    // --- Playlist DAO Wrappers ---
    suspend fun createPlaylist(name: String, description: String? = null): Long = withContext(Dispatchers.IO) {
        songDao.insertPlaylist(Playlist(name = name, description = description))
    }

    suspend fun addSongToPlaylist(playlistId: Long, songId: String) = withContext(Dispatchers.IO) {
        val count = songDao.isSongInPlaylist(playlistId, songId)
        if (count == 0) {
            songDao.insertPlaylistSongCrossRef(PlaylistSongCrossRef(playlistId, songId))
        }
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: String) = withContext(Dispatchers.IO) {
        songDao.deletePlaylistSongCrossRef(PlaylistSongCrossRef(playlistId, songId))
    }

    suspend fun deletePlaylist(playlist: Playlist) = withContext(Dispatchers.IO) {
        songDao.deletePlaylistSongs(playlist.id)
        songDao.deletePlaylist(playlist)
    }

    fun getSongsForPlaylist(playlistId: Long): Flow<List<Song>> {
        return songDao.getSongsForPlaylist(playlistId).map { deduplicateSongs(it) }
    }

    // --- WorkManager Download Interface ---
    fun startDownload(context: Context, song: Song) {
        val inputData = workDataOf(
            DownloadWorker.KEY_SONG_ID to song.id,
            DownloadWorker.KEY_URL to song.url,
            DownloadWorker.KEY_TITLE to song.title
        )

        val workRequest = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(inputData)
            .addTag("download_${song.id}")
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                "download_${song.id}",
                ExistingWorkPolicy.KEEP, // Keep running if identical work requested
                workRequest
            )
    }

    fun cancelDownload(context: Context, downloadJob: DownloadJob) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork("download_${downloadJob.songId}")
        
        repositoryScope.launch {
            songDao.deleteDownloadJob(downloadJob.id)
        }
    }

    suspend fun toggleFavorite(songId: String, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        songDao.updateSongFavoriteStatus(songId, isFavorite)
    }

    suspend fun resolveSocialLink(
        url: String,
        isVideo: Boolean,
        customTitle: String? = null,
        customExtractorUrl: String? = null
    ): Song = withContext(Dispatchers.IO) {
        val client = try {
            val trustAllCerts = arrayOf<javax.net.ssl.TrustManager>(
                object : javax.net.ssl.X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                    override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                    override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                }
            )
            val sslContext = javax.net.ssl.SSLContext.getInstance("SSL")
            sslContext.init(null, trustAllCerts, java.security.SecureRandom())
            OkHttpClient.Builder()
                .sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as javax.net.ssl.X509TrustManager)
                .hostnameVerifier { _, _ -> true }
                .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        } catch (e: Exception) {
            OkHttpClient.Builder()
                .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        }
        val mediaType = "application/json; charset=utf-8".toMediaTypeOrNull()
        val cleanUrl = url.trim()

        val lowerUrl = cleanUrl.lowercase()
        if (lowerUrl.endsWith(".mp3") || lowerUrl.endsWith(".mp4") || lowerUrl.endsWith(".m4a") || 
            lowerUrl.endsWith(".mkv") || lowerUrl.endsWith(".aac") || lowerUrl.endsWith(".opus") || 
            lowerUrl.endsWith(".ogg") || lowerUrl.endsWith(".wav") || lowerUrl.endsWith(".flac") ||
            lowerUrl.contains(".mp3?") || lowerUrl.contains(".mp4?") || lowerUrl.contains(".m4a?") ||
            lowerUrl.contains(".aac?") || lowerUrl.contains(".ogg?") || lowerUrl.contains(".wav?")
        ) {
            val title = customTitle ?: run {
                val lastSegment = cleanUrl.substringAfterLast("/").substringBefore("?")
                if (lastSegment.isNotBlank() && lastSegment.contains(".")) {
                    lastSegment.substringBeforeLast(".")
                } else {
                    "Direct Media Stream"
                }
            }
            val uniqueId = "link_${UUID.randomUUID().hashCode()}"
            val song = Song(
                id = uniqueId,
                title = title,
                artist = "Direct URL",
                album = "Direct Stream",
                duration = if (isVideo) 120000L else 180000L,
                url = cleanUrl,
                localUri = null,
                isDownloaded = false,
                isLocal = false,
                isVideo = isVideo,
                albumArtUrl = "https://images.unsplash.com/photo-1511671782779-c97d3d27a1d4?w=400"
            )
            songDao.insertSong(song)
            Log.i("MusicRepository", "Successfully resolved direct media stream link: $title")
            return@withContext song
        }

        val encodedUrl = try {
            java.net.URLEncoder.encode(cleanUrl, "UTF-8")
        } catch (e: Exception) {
            cleanUrl
        }

        var lastException: Exception? = null

        // -------------------------------------------------------------
        // STRATEGY 1: Dedicated YouTube Pipeline via Piped & Invidious APIs.
        // YouTube frequently changes signature mechanisms, breaking generic scraping pipelines.
        // Dedicated open-source YouTube frontends automatically update daily and offer high-speed,
        // direct audio and video stream extraction.
        // -------------------------------------------------------------
        if (cleanUrl.contains("youtube.com") || cleanUrl.contains("youtu.be")) {
            val videoId = extractYoutubeVideoId(cleanUrl)
            if (videoId != null) {
                // Try Piped API instances first (high-speed audio and video stream extraction)
                val pipedInstances = listOf(
                    "https://api-piped.mha.fi",
                    "https://pipedapi.adminforge.de",
                    "https://pipedapi.colby.solutions",
                    "https://piped-api.privacydev.net",
                    "https://api.piped.projectsegfau.lt",
                    "https://pipedapi.kavin.rocks",
                    "https://piped-api.lre.yt",
                    "https://api.piped.yt",
                    "https://pipedapi.projectsegfau.lt",
                    "https://piped-api.rgba.dev",
                    "https://pipedapi.synesthesiamc.com",
                    "https://pipedapi.tokhmi.xyz",
                    "https://piped-api.hostux.net",
                    "https://api.piped.privacydev.net"
                )
                for (pipedBase in pipedInstances) {
                    try {
                        val request = Request.Builder()
                            .url("$pipedBase/streams/$videoId")
                            .addHeader("Accept", "application/json")
                            .build()
                        client.newCall(request).execute().use { response ->
                            if (response.isSuccessful) {
                                val rawStr = response.body?.string()?.trim() ?: ""
                                if (rawStr.startsWith("<")) {
                                    throw IOException("Streaming service returned HTML instead of data.")
                                }
                                val json = JSONObject(rawStr)
                                val title = json.optString("title").ifBlank { customTitle ?: "YouTube Media" }
                                val artist = json.optString("uploader", "YouTube Channel")
                                val durSec = json.optLong("duration", 180)
                                val durMs = if (durSec > 0) durSec * 1000L else (if (isVideo) 120000L else 180000L)
                                val albumArt = json.optString("thumbnailUrl").ifBlank {
                                    "https://img.youtube.com/vi/$videoId/0.jpg"
                                }

                                var directUrl: String? = null
                                if (!isVideo) {
                                    val audioStreams = json.optJSONArray("audioStreams")
                                    if (audioStreams != null && audioStreams.length() > 0) {
                                        directUrl = audioStreams.getJSONObject(0).optString("url")
                                    }
                                } else {
                                    val videoStreams = json.optJSONArray("videoStreams")
                                    if (videoStreams != null && videoStreams.length() > 0) {
                                        directUrl = videoStreams.getJSONObject(0).optString("url")
                                    }
                                }

                                if (!directUrl.isNullOrBlank()) {
                                    val uniqueId = "link_${UUID.randomUUID().hashCode()}"
                                    val song = Song(
                                        id = uniqueId,
                                        title = title,
                                        artist = artist,
                                        album = "Web Downloads",
                                        duration = durMs,
                                        url = directUrl,
                                        localUri = null,
                                        isDownloaded = false,
                                        isLocal = false,
                                        isVideo = isVideo,
                                        albumArtUrl = albumArt
                                    )
                                    songDao.insertSong(song)
                                    Log.i("MusicRepository", "Successfully resolved YouTube stream via Piped: $title")
                                    return@withContext song
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w("MusicRepository", "Piped fails on $pipedBase: ${e.message}")
                    }
                }

                // Fallback to Invidious API instances
                val invidiousInstances = listOf(
                    "https://inv.privacydev.net",
                    "https://invidious.nervuri.net",
                    "https://invidious.flokinet.to",
                    "https://vid.konst.fish",
                    "https://yewtu.be",
                    "https://invidious.lunar.icu",
                    "https://invidious.projectsegfau.lt",
                    "https://iv.melmac.space",
                    "https://invidious.lre.yt",
                    "https://invidious.fdn.fr",
                    "https://inv.tux.im",
                    "https://yt.artemislena.eu",
                    "https://invidious.privacydev.net"
                )
                for (invBase in invidiousInstances) {
                    try {
                        val request = Request.Builder()
                            .url("$invBase/api/v1/videos/$videoId")
                            .addHeader("Accept", "application/json")
                            .build()
                        client.newCall(request).execute().use { response ->
                            if (response.isSuccessful) {
                                val rawStr = response.body?.string()?.trim() ?: ""
                                if (rawStr.startsWith("<")) {
                                    throw IOException("Streaming service returned HTML instead of data.")
                                }
                                val json = JSONObject(rawStr)
                                val title = json.optString("title").ifBlank { customTitle ?: "YouTube Media" }
                                val artist = json.optString("author", "YouTube Channel")
                                val durSec = json.optLong("lengthSeconds", 180)
                                val durMs = if (durSec > 0) durSec * 1000L else (if (isVideo) 120000L else 180000L)
                                val albumArt = "https://img.youtube.com/vi/$videoId/0.jpg"

                                var directUrl: String? = null
                                if (!isVideo) {
                                    val adaptive = json.optJSONArray("adaptiveFormats")
                                    if (adaptive != null) {
                                        for (i in 0 until adaptive.length()) {
                                            val fmt = adaptive.getJSONObject(i)
                                            val type = fmt.optString("type", "")
                                            if (type.startsWith("audio/")) {
                                                directUrl = fmt.optString("url")
                                                break
                                            }
                                        }
                                    }
                                }

                                if (directUrl.isNullOrBlank()) {
                                    val regular = json.optJSONArray("formatStreams")
                                    if (regular != null && regular.length() > 0) {
                                        directUrl = regular.getJSONObject(0).optString("url")
                                    }
                                }

                                if (!directUrl.isNullOrBlank()) {
                                    val uniqueId = "link_${UUID.randomUUID().hashCode()}"
                                    val song = Song(
                                        id = uniqueId,
                                        title = title,
                                        artist = artist,
                                        album = "Web Downloads",
                                        duration = durMs,
                                        url = directUrl,
                                        localUri = null,
                                        isDownloaded = false,
                                        isLocal = false,
                                        isVideo = isVideo,
                                        albumArtUrl = albumArt
                                    )
                                    songDao.insertSong(song)
                                    Log.i("MusicRepository", "Successfully resolved YouTube stream via Invidious: $title")
                                    return@withContext song
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w("MusicRepository", "Invidious fails on $invBase: ${e.message}")
                    }
                }
            }
        }

        // -------------------------------------------------------------
        // STRATEGY 2: Query public REST API wrappers for yt-dlp.
        // These microservices run full server-side yt-dlp with auto-updates.
        // -------------------------------------------------------------
        val ytdlpEndpoints = listOf(
            "https://ytdl-api-server.vercel.app/api/info?url=",
            "https://yt-dlp-api.up.railway.app/api/info?url=",
            "https://api.ytdlp.online/video?url=",
            "https://ytdl-api.xyz/api/info?url=",
            "https://youtube-dl-api.online/api/info?url="
        )

        for (endpoint in ytdlpEndpoints) {
            try {
                val fullUrl = "$endpoint$encodedUrl"
                val request = Request.Builder()
                    .url(fullUrl)
                    .addHeader("Accept", "application/json")
                    .addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                    .build()

                client.newCall(request).execute().use { response ->
                    val responseStr = response.body?.string()?.trim() ?: throw IOException("Empty response from yt-dlp API service")
                    if (responseStr.startsWith("<")) {
                        throw IOException("Under heavy load or blocked (returned HTML/Cloudflare).")
                    }
                    if (!response.isSuccessful) {
                        var detailedError = ""
                        try {
                            val jsonError = JSONObject(responseStr)
                            detailedError = jsonError.optString("text")
                                .ifBlank { jsonError.optString("error") }
                                .ifBlank { jsonError.optString("message", "") }
                        } catch (errEx: Exception) {
                            // Ignore
                        }
                        if (detailedError.isNotBlank()) {
                            val isUnsupported = detailedError.contains("unsupported", ignoreCase = true) ||
                                                detailedError.contains("not supported", ignoreCase = true) ||
                                                detailedError.contains("only support", ignoreCase = true)
                            val isInvalid = detailedError.contains("invalid", ignoreCase = true)
                            if (isUnsupported) {
                                throw DefinitiveExtractionException("This website or link is not supported by the video/audio resolver. Please try another link or platform.")
                            } else if (isInvalid) {
                                throw DefinitiveExtractionException("The link is invalid or incorrect. Please copy/paste the link directly from the browser or app.")
                            }
                        }
                        throw IOException("HTTP ${response.code} from yt-dlp API: $detailedError")
                    }

                    val json = JSONObject(responseStr)

                    var directUrl = json.optString("url")
                        .ifBlank { json.optString("download_url") }

                    if (directUrl.isNullOrBlank()) {
                        val formats = json.optJSONArray("formats")
                        if (formats != null && formats.length() > 0) {
                            var bestUrl: String? = null
                            for (i in 0 until formats.length()) {
                                val f = formats.optJSONObject(i)
                                if (f != null) {
                                    val fUrl = f.optString("url")
                                    if (!fUrl.isNullOrBlank()) {
                                        bestUrl = fUrl
                                        val acodec = f.optString("acodec")
                                        val vcodec = f.optString("vcodec")
                                        if (!isVideo && vcodec == "none" && acodec != "none") {
                                            bestUrl = fUrl
                                            break
                                        }
                                    }
                                }
                            }
                            if (!bestUrl.isNullOrBlank()) {
                                directUrl = bestUrl
                            }
                        }
                    }

                    if (!directUrl.isNullOrBlank()) {
                        var title = json.optString("title")
                        if (title.isNullOrBlank()) {
                            title = json.optString("filename")
                        }
                        val cleanTitle = if (!customTitle.isNullOrBlank()) {
                            customTitle
                        } else if (!title.isNullOrBlank()) {
                            title
                        } else {
                            val parsedUri = android.net.Uri.parse(url)
                            val domain = parsedUri.host?.removePrefix("www.")?.substringBefore(".") ?: "Link"
                            "${domain.replaceFirstChar { it.uppercase() }} Media"
                        }

                        val durationSec = json.optLong("duration", 0L)
                        val durationMs = if (durationSec > 0) durationSec * 1000L else (if (isVideo) 120000L else 180000L)

                        var albumArt = json.optString("thumbnail")
                        if (albumArt.isNullOrBlank()) {
                            val thumbnails = json.optJSONArray("thumbnails")
                            if (thumbnails != null && thumbnails.length() > 0) {
                                albumArt = thumbnails.optJSONObject(thumbnails.length() - 1)?.optString("url") ?: ""
                            }
                        }
                        if (albumArt.isNullOrBlank()) {
                            albumArt = if (isVideo) {
                                "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400"
                            } else {
                                "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=400"
                            }
                        }

                        val artist = when {
                            url.contains("youtube") || url.contains("youtu.be") -> "YouTube"
                            url.contains("instagram") -> "Instagram"
                            url.contains("facebook") -> "Facebook"
                            url.contains("tiktok") -> "TikTok"
                            else -> "Web Link"
                        }

                        val song = Song(
                            id = "link_${UUID.randomUUID().hashCode()}",
                            title = cleanTitle,
                            artist = artist,
                            album = "Web Downloads",
                            duration = durationMs,
                            url = directUrl,
                            localUri = null,
                            isDownloaded = false,
                            isLocal = false,
                            isVideo = isVideo,
                            albumArtUrl = albumArt
                        )

                        songDao.insertSong(song)
                        Log.i("MusicRepository", "Successfully resolved media using primary yt-dlp API: $cleanTitle")
                        return@withContext song
                    }
                }
            } catch (e: Exception) {
                Log.w("MusicRepository", "Primary yt-dlp extraction failed on $endpoint: ${e.message}")
                lastException = e
            }
        }

        // -------------------------------------------------------------
        // STRATEGY 3: Fallback to highly reliable public Cobalt endpoints.
        // We dynamically probe modern root path `/` (v10) and legacy `/api/json` (v7/v8) paths.
        // We optimize loop efficiency by breaking out of a host immediately on connection failure/CORS blocks.
        // -------------------------------------------------------------
        val endpoints = mutableListOf<String>()
        if (!customExtractorUrl.isNullOrBlank()) {
            endpoints.add(customExtractorUrl.trim().removeSuffix("/"))
        }
        endpoints.addAll(listOf(
            "https://co.wuk.ko/",
            "https://cobalt.moe/",
            "https://cobalt.privacydev.net/",
            "https://cobalt-api.lre.yt/",
            "https://cobalt.synesthesiamc.com/",
            "https://cobalt.colby.solutions/",
            "https://cobalt.g6.cx/",
            "https://cobalt.syntal.win/",
            "https://cobalt.v0.pw/",
            "https://c.mly.gay/",
            "https://cobalt.colb.solutions/",
            "https://cobalt.api.rybbel.de/",
            "https://api.kuko.me/",
            "https://api.cobalt2.tools/",
            "https://cobalt.rip/",
            "https://cobalt.su/",
            "https://cobalt.fair.pm/",
            "https://api.cobalt.tools/"
        ))

        for (baseEndpoint in endpoints) {
            val cleanBase = baseEndpoint.trim().removeSuffix("/")
            var hostFailed = false
            
            // Try variations in priority order. If one fails with a connection or Cloudflare error,
            // we immediately skip trying any other paths or payloads on this same host.
            val variations = listOf("$cleanBase/", "$cleanBase/api/json")
            
            for (targetUrl in variations) {
                if (hostFailed) break
                val isLegacyPath = targetUrl.contains("/api/json")
                
                // Modern Cobalt v10 format specs
                val v10PayloadObj = JSONObject().apply {
                    put("url", cleanUrl)
                    if (isVideo) {
                        put("downloadMode", "video")
                        put("videoQuality", "720")
                    } else {
                        put("downloadMode", "audio")
                        put("audioFormat", "mp3")
                    }
                }

                // Legacy Cobalt v7/v8 format specs
                val v7PayloadObj = JSONObject().apply {
                    put("url", cleanUrl)
                    if (isVideo) {
                        put("isAudioOnly", false)
                        put("vQuality", "720")
                    } else {
                        put("isAudioOnly", true)
                        put("aFormat", "mp3")
                    }
                }

                // Simplest minimal payload accepted by all versions
                val minimalPayloadObj = JSONObject().apply {
                    put("url", cleanUrl)
                }

                val payloadsToTry = if (isLegacyPath) {
                    listOf(v7PayloadObj.toString(), minimalPayloadObj.toString())
                } else {
                    listOf(v10PayloadObj.toString(), minimalPayloadObj.toString())
                }

                for (payload in payloadsToTry) {
                    if (hostFailed) break
                    
                    val parsedHostUri = android.net.Uri.parse(targetUrl)
                    val selfOrigin = if (parsedHostUri != null && !parsedHostUri.host.isNullOrBlank()) {
                        "${parsedHostUri.scheme ?: "https"}://${parsedHostUri.host}"
                    } else {
                        "https://cobalt.tools"
                    }

                    val headerSets = listOf(
                        // Set 1: self-referencing Origin to cleanly bypass mirror hotlinking anti-abuse blocks
                        mapOf(
                            "Accept" to "application/json",
                            "Content-Type" to "application/json",
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36",
                            "Origin" to selfOrigin,
                            "Referer" to "$selfOrigin/"
                        ),
                        // Set 2: Official Origin / Referer for official endpoints
                        mapOf(
                            "Accept" to "application/json",
                            "Content-Type" to "application/json",
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36",
                            "Origin" to "https://cobalt.tools",
                            "Referer" to "https://cobalt.tools/"
                        ),
                        // Set 3: Minimal, clean API headers to bypass host/header checks altogether
                        mapOf(
                            "Accept" to "application/json",
                            "Content-Type" to "application/json",
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
                        )
                    )

                    for (headers in headerSets) {
                        if (hostFailed) break
                        try {
                            val body = payload.toRequestBody(mediaType)
                            val requestBuilder = Request.Builder()
                                .url(targetUrl)
                                .post(body)

                            headers.forEach { (name, value) ->
                                requestBuilder.addHeader(name, value)
                            }
                            val request = requestBuilder.build()

                            client.newCall(request).execute().use { response ->
                                val responseStr = response.body?.string()?.trim() ?: throw IOException("Empty response from Cobalt fallback extractor")
                                
                                if (responseStr.startsWith("<")) {
                                    throw IOException("Endpoint returned HTML content.")
                                }

                                if (!response.isSuccessful) {
                                    Log.e("MusicRepository", "Fallback Cobalt fail on $targetUrl with code ${response.code}: $responseStr")

                                    var detailedError = ""
                                    try {
                                        val jsonError = JSONObject(responseStr)
                                        detailedError = jsonError.optString("text").ifBlank {
                                            val errObj = jsonError.optJSONObject("error")
                                            if (errObj != null) {
                                                errObj.optString("code").ifBlank { errObj.optString("message", "") }
                                            } else {
                                                jsonError.optString("error", "")
                                            }
                                        }
                                    } catch (errEx: Exception) {
                                        // Ignore
                                    }
                                    if (detailedError.isBlank()) {
                                        detailedError = responseStr.trim()
                                    }

                                    val hasUnsupportedStr = detailedError.contains("unsupported", ignoreCase = true) ||
                                                           detailedError.contains("not supported", ignoreCase = true) ||
                                                           detailedError.contains("host_unsupported", ignoreCase = true) ||
                                                           responseStr.contains("unsupported", ignoreCase = true)
                                    val hasInvalidStr = detailedError.contains("invalid", ignoreCase = true) ||
                                                       responseStr.contains("invalid", ignoreCase = true)

                                    if (hasUnsupportedStr) {
                                        throw DefinitiveExtractionException("This website or link is not supported by the video/audio resolver. Please try another link or platform.")
                                    } else if (hasInvalidStr) {
                                        throw DefinitiveExtractionException("The link is invalid or incorrect. Please copy/paste the link directly from the browser or app.")
                                    }

                                    val displayMsg = if (detailedError.isNotBlank() && detailedError.length < 200) {
                                        "Extractor code ${response.code} ($detailedError)"
                                    } else {
                                        "Extractor code ${response.code}"
                                    }
                                    throw IOException(displayMsg)
                                }

                                val json = JSONObject(responseStr)
                                val status = json.optString("status")
                                if (status == "error") {
                                    val errMsgObj = json.optJSONObject("error")
                                    val errMsg = if (errMsgObj != null) {
                                        errMsgObj.optString("code").ifBlank { errMsgObj.optString("message", "Extract service error") }
                                    } else {
                                        json.optString("text").ifBlank { json.optString("error", "Extract service error") }
                                    }

                                    val hasUnsupportedStr = errMsg.contains("unsupported", ignoreCase = true) ||
                                                           errMsg.contains("not supported", ignoreCase = true) ||
                                                           errMsg.contains("host_unsupported", ignoreCase = true) ||
                                                           responseStr.contains("unsupported", ignoreCase = true)
                                    val hasInvalidStr = errMsg.contains("invalid", ignoreCase = true) ||
                                                       responseStr.contains("invalid", ignoreCase = true)
                                    
                                    if (hasUnsupportedStr) {
                                        throw DefinitiveExtractionException("This website or link is not supported by the video/audio resolver. Please try another link or platform.")
                                    } else if (hasInvalidStr) {
                                        throw DefinitiveExtractionException("The link is invalid or incorrect. Please copy/paste the link directly from the browser or app.")
                                    } else if (errMsg.contains("rate limit", ignoreCase = true) || errMsg.contains("too many requests", ignoreCase = true)) {
                                        throw IOException("Rate limited")
                                    }
                                    throw IOException(errMsg)
                                }

                                var directUrl = json.optString("url")
                                var title = json.optString("title")
                                if (title.isNullOrBlank()) {
                                    title = json.optString("filename")
                                }

                                if (status == "picker") {
                                    val picker = json.optJSONArray("picker")
                                    if (picker != null && picker.length() > 0) {
                                        val first = picker.optJSONObject(0)
                                        directUrl = first.optString("url")
                                        if (title.isNullOrBlank()) {
                                            title = first.optString("title")
                                        }
                                    }
                                }

                                if (directUrl.isNullOrBlank()) {
                                    throw IOException("Fallback Cobalt extractor did not return a valid direct URL")
                                }

                                val cleanTitle = if (!customTitle.isNullOrBlank()) {
                                    customTitle
                                } else if (!title.isNullOrBlank()) {
                                    title
                                } else {
                                    val parsedUri = android.net.Uri.parse(url)
                                    val domain = parsedUri.host?.removePrefix("www.")?.substringBefore(".") ?: "Link"
                                    "${domain.replaceFirstChar { it.uppercase() }} Media"
                                }

                                val uniqueId = "link_${UUID.randomUUID().hashCode()}"
                                val albumArt = if (isVideo) {
                                    "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400"
                                } else {
                                    "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=400"
                                }

                                val artist = when {
                                    url.contains("youtube") || url.contains("youtu.be") -> "YouTube"
                                    url.contains("instagram") -> "Instagram"
                                    url.contains("facebook") -> "Facebook"
                                    url.contains("tiktok") -> "TikTok"
                                    else -> "Web Link"
                                }

                                val song = Song(
                                    id = uniqueId,
                                    title = cleanTitle,
                                    artist = artist,
                                    album = "Web Downloads",
                                    duration = if (isVideo) 120000L else 180000L,
                                    url = directUrl,
                                    localUri = null,
                                    isDownloaded = false,
                                    isLocal = false,
                                    isVideo = isVideo,
                                    albumArtUrl = albumArt
                                )

                                songDao.insertSong(song)
                                Log.i("MusicRepository", "Successfully resolved media using Cobalt fallback: $cleanTitle")
                                return@withContext song
                            }
                        } catch (e: Exception) {
                            Log.w("MusicRepository", "Fallback Cobalt try failed on $targetUrl with payload $payload: ${e.message}")

                            val isNewConnectionError = e is java.net.UnknownHostException ||
                                                       e is java.net.ConnectException ||
                                                       e is java.net.SocketTimeoutException ||
                                                       e.message?.contains("HTML") == true ||
                                                       e.message?.contains("Cloudflare") == true

                            val isOldConnectionError = lastException is java.net.UnknownHostException ||
                                                       lastException is java.net.ConnectException ||
                                                       lastException is java.net.SocketTimeoutException

                            if (lastException == null || (isOldConnectionError && !isNewConnectionError) || !isNewConnectionError) {
                                lastException = e
                            }

                            if (isNewConnectionError) {
                                hostFailed = true
                                break
                            }
                        }
                    }
                }
            }
        }

        val finalEx = lastException
        if (finalEx != null) {
            if (finalEx is DefinitiveExtractionException) {
                throw finalEx
            }
            val msg = finalEx.message ?: ""
            val isYoutube = cleanUrl.contains("youtube.com", ignoreCase = true) || cleanUrl.contains("youtu.be", ignoreCase = true)
            val isInstagram = cleanUrl.contains("instagram.com", ignoreCase = true)
            val isTiktok = cleanUrl.contains("tiktok.com", ignoreCase = true)
            val isFacebook = cleanUrl.contains("facebook.com", ignoreCase = true) || cleanUrl.contains("fb.watch", ignoreCase = true)
            val isTwitter = cleanUrl.contains("twitter.com", ignoreCase = true) || cleanUrl.contains("x.com", ignoreCase = true)
            val isSoundCloud = cleanUrl.contains("soundcloud.com", ignoreCase = true)
            val isMinorPlatform = cleanUrl.contains("pinterest.com", ignoreCase = true) || cleanUrl.contains("reddit.com", ignoreCase = true) || cleanUrl.contains("vimeo.com", ignoreCase = true)

            val isMajorWebplatform = isYoutube || isInstagram || isTiktok || isFacebook || isTwitter || isSoundCloud || isMinorPlatform

            if (finalEx is org.json.JSONException || msg.contains("cannot be converted") || msg.contains("<DOCTYPE") || msg.contains("<html") || msg.contains("returned HTML")) {
                throw IOException("All public extraction services are currently overloaded or under Cloudflare protection. You can configure a custom, working Cobalt extractor URL in the Preferences & Settings tab, or try another link.")
            } else if (msg.contains("Blocked") || msg.contains("Extractor code 403")) {
                throw IOException("This link requires validation or is geoblocked. You can configure a custom, working Cobalt extractor URL in the Preferences & Settings tab, or try a direct stream URL.")
            } else if (msg.contains("Extractor code 400")) {
                if (isYoutube && (msg.contains("youtube") || msg.contains("api.error"))) {
                    throw IOException("Public Cobalt servers frequently have YouTube downloads disabled due to IP blocks. You can configure a custom, working Cobalt extractor URL in the Preferences & Settings tab, or try another video link.")
                } else if (isMajorWebplatform) {
                    throw IOException("The public extraction service was rate-limited or temporarily refused to resolve this link. You can configure a custom, working Cobalt extractor URL in the Preferences & Settings tab.")
                } else {
                    throw IOException("This website or link is not supported by the public video/audio resolver pool. You can configure a custom, working Cobalt extractor URL in the Preferences & Settings tab.")
                }
            } else {
                if (isMajorWebplatform && (msg.contains("timeout") || msg.contains("connect", ignoreCase = true) || msg.contains("route", ignoreCase = true))) {
                    throw IOException("Connection timed out waiting for the public download resolver. Please configure a custom Cobalt companion URL in Settings, or try again later.")
                }
                throw finalEx
            }
        }
        val isYoutube = cleanUrl.contains("youtube.com", ignoreCase = true) || cleanUrl.contains("youtu.be", ignoreCase = true)
        if (isYoutube) {
            throw IOException("Public Cobalt servers frequently have YouTube downloads disabled due to IP blocks. You can configure a custom, working Cobalt extractor URL in the Preferences & Settings tab, or try another link.")
        }
        throw IOException("Failed to resolve downloader API on all endpoints. You can configure a custom, working Cobalt extractor base URL in the Preferences & Settings tab.")
    }

    private fun extractYoutubeVideoId(url: String): String? {
        val patterns = listOf(
            "v=([^&/?\\s]+)",
            "shorts/([^&/?\\s]+)",
            "embed/([^&/?\\s]+)",
            "v/([^&/?\\s]+)",
            "youtu\\.be/([^&/?\\s]+)"
        )
        for (pattern in patterns) {
            val compiled = java.util.regex.Pattern.compile(pattern, java.util.regex.Pattern.CASE_INSENSITIVE)
            val matcher = compiled.matcher(url)
            if (matcher.find()) {
                val id = matcher.group(1)
                if (id != null && id.length == 11) {
                    return id
                }
            }
        }
        val fallbackPattern = "/([^&/?\\s]{11})(?:[?&]|$)"
        val comp = java.util.regex.Pattern.compile(fallbackPattern, java.util.regex.Pattern.CASE_INSENSITIVE)
        val m = comp.matcher(url)
        if (m.find()) {
            return m.group(1)
        }
        return null
    }
}
