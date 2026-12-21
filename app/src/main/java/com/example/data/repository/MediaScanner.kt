package com.example.data.repository

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.example.data.model.LocalFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * High-performance MediaScanner utilizing Android's MediaStore API
 * to retrieve audio and video files from the device storage asynchronously.
 */
class MediaScanner(private val context: Context) {

    private val tag = "MediaScanner"

    /**
     * Scans device storage using MediaStore and returns a list of matching LocalFile items.
     * Consolidates all Audio and Video resources into a unified list sorted strictly
     * by recency (newest first) to avoid implicit grouping by media type.
     */
    suspend fun scanLocalMediaFiles(): List<LocalFile> = withContext(Dispatchers.IO) {
        val filesList = mutableListOf<LocalFile>()
        
        // 1. Scan Audio Files
        filesList.addAll(scanAudioFiles(0L))
        
        // 2. Scan Video Files
        filesList.addAll(scanVideoFiles(0L))
        
        // Sort files strictly by recency (newest first). Use lowercase title as a tie-breaker 
        // to interleave audio and video gracefully if timestamps are identical.
        filesList.sortWith(compareByDescending<LocalFile> { it.dateAdded }.thenBy { it.title.lowercase() })
        
        Log.i(tag, "Scanned and verified ${filesList.size} media files from MediaStore.")
        filesList
    }

    /**
     * Resolves the most accurate recency epoch timestamp based on MediaStore metadata
     * and direct physical file parameters in case MediaStore attributes are unpopulated.
     */
    private fun getBestTimestamp(dateAddedSec: Long, dateModifiedSec: Long, rawPath: String, fallbackTime: Long): Long {
        val maxSec = maxOf(dateAddedSec, dateModifiedSec)
        if (maxSec > 0L) {
            // Guard against timestamps already encoded in milliseconds under custom environments
            return if (maxSec > 20_000_000_000L) maxSec else maxSec * 1000L
        }
        if (rawPath.isNotBlank()) {
            try {
                val file = File(rawPath)
                if (file.exists()) {
                    return file.lastModified()
                }
            } catch (e: Exception) {
                // Ignore fallback exception
            }
        }
        return fallbackTime
    }

    private fun scanAudioFiles(fallbackTime: Long): List<LocalFile> {
        val audioList = mutableListOf<LocalFile>()
        val contentResolver: ContentResolver = context.contentResolver
        val uri: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED
        )

        try {
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                val dateModifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: "Unknown Track"
                    val artist = cursor.getString(artistCol).takeIf { it != MediaStore.UNKNOWN_STRING } ?: "Unknown Artist"
                    val album = cursor.getString(albumCol).takeIf { it != MediaStore.UNKNOWN_STRING } ?: "Unknown Album"
                    val albumId = cursor.getLong(albumIdCol)
                    val duration = cursor.getLong(durationCol)
                    val size = cursor.getLong(sizeCol)
                    val path = cursor.getString(dataCol) ?: ""
                    
                    val dateAddedSec = cursor.getLong(dateAddedCol)
                    val dateModifiedSec = cursor.getLong(dateModifiedCol)
                    val bestTimestampTime = getBestTimestamp(dateAddedSec, dateModifiedSec, path, fallbackTime)

                    // Validate extension constraints (mp3, m4a, wav, ogg)
                    val ext = path.substringAfterLast(".", "").lowercase()
                    if (ext == "mp3" || ext == "m4a" || ext == "wav" || ext == "ogg" || path.isBlank()) {
                        val fileUri = ContentUris.withAppendedId(uri, id).toString()
                        
                        // Construct local art URI
                        val artPath = if (albumId >= 0) {
                            "content://media/external/audio/albumart/$albumId"
                        } else null

                        audioList.add(
                            LocalFile(
                                id = "local_audio_$id",
                                title = title,
                                artist = artist,
                                album = album,
                                path = fileUri, // MediaStore Uri for perfect ExoPlayer playback
                                size = size,
                                duration = duration,
                                isVideo = false,
                                albumArtUrl = artPath,
                                dateAdded = bestTimestampTime
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Error loading audio via MediaStore", e)
        }
        return audioList
    }

    private fun scanVideoFiles(fallbackTime: Long): List<LocalFile> {
        val videoList = mutableListOf<LocalFile>()
        val contentResolver: ContentResolver = context.contentResolver
        val uri: Uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.DATE_MODIFIED
        )

        try {
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val dateModifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: "Unknown Video"
                    val duration = cursor.getLong(durationCol)
                    val size = cursor.getLong(sizeCol)
                    val path = cursor.getString(dataCol) ?: ""
                    
                    val dateAddedSec = cursor.getLong(dateAddedCol)
                    val dateModifiedSec = cursor.getLong(dateModifiedCol)
                    val bestTimestampTime = getBestTimestamp(dateAddedSec, dateModifiedSec, path, fallbackTime)

                    // Validate extension constraints (mp4, mkv, 3gp, webm)
                    val ext = path.substringAfterLast(".", "").lowercase()
                    if (ext == "mp4" || ext == "mkv" || ext == "3gp" || ext == "webm" || path.isBlank()) {
                        val fileUri = ContentUris.withAppendedId(uri, id).toString()
                        
                        // Set thumbnail or fallback image
                        val albumArtUrl = "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400"

                        videoList.add(
                            LocalFile(
                                id = "local_video_$id",
                                title = title,
                                artist = "Local Video",
                                album = "Device Videos",
                                path = fileUri,
                                size = size,
                                duration = duration,
                                isVideo = true,
                                albumArtUrl = albumArtUrl,
                                dateAdded = bestTimestampTime
                            )
                        )
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Error loading video via MediaStore", e)
        }
        return videoList
    }
}
