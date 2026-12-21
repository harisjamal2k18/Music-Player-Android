package com.example.data.model

import java.io.Serializable

/**
 * Data representation of a local file retrieved via MediaStore.
 */
data class LocalFile(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val path: String,
    val size: Long,
    val duration: Long,
    val isVideo: Boolean,
    val albumArtUrl: String?,
    val dateAdded: Long
) : Serializable {

    /**
     * Converts LocalFile to standard Song model so it plays perfectly in the existing in-app players.
     */
    fun toSong(): Song {
        return Song(
            id = id,
            title = title,
            artist = artist,
            album = album,
            duration = duration,
            url = path,
            localUri = path,
            isDownloaded = false,
            isLocal = true,
            isVideo = isVideo,
            albumArtUrl = albumArtUrl,
            dateAdded = dateAdded
        )
    }
}
