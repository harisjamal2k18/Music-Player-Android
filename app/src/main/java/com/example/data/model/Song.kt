package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.io.Serializable

@Entity(tableName = "songs")
data class Song(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Long, // in milliseconds
    val url: String, // Online streaming/download source URL
    val localUri: String? = null, // Path to file on disk if downloaded or local scanned
    val isDownloaded: Boolean = false,
    val isLocal: Boolean = false, // Media scanned on device
    val isVideo: Boolean = false, // Video play mode
    val isFavorite: Boolean = false,
    val albumArtUrl: String? = null, // Coil image source URL
    val dateAdded: Long = System.currentTimeMillis()
) : Serializable {
    val isPlayableOffline: Boolean
        get() = isLocal || (isDownloaded && localUri != null)

    val playUri: String
        get() = if (isPlayableOffline && localUri != null) localUri else url
}
