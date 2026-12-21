package com.example.data.database

import androidx.room.*
import com.example.data.model.Song
import com.example.data.model.Playlist
import com.example.data.model.PlaylistSongCrossRef
import com.example.data.model.DownloadJob
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    // --- Songs Queries ---
    @Query("SELECT * FROM songs ORDER BY dateAdded DESC")
    fun getAllSongs(): Flow<List<Song>>

    @Query("SELECT * FROM songs WHERE isLocal = 1 ORDER BY title ASC")
    fun getLocalSongs(): Flow<List<Song>>

    @Query("SELECT * FROM songs WHERE isDownloaded = 1 ORDER BY dateAdded DESC")
    fun getDownloadedSongs(): Flow<List<Song>>

    @Query("SELECT * FROM songs WHERE isFavorite = 1 ORDER BY dateAdded DESC")
    fun getFavoriteSongs(): Flow<List<Song>>

    @Query("UPDATE songs SET isFavorite = :isFavorite WHERE id = :songId")
    suspend fun updateSongFavoriteStatus(songId: String, isFavorite: Boolean)

    @Query("SELECT * FROM songs WHERE id = :songId")
    suspend fun getSongById(songId: String): Song?

    @Query("SELECT * FROM songs WHERE id = :songId")
    fun getSongByIdFlow(songId: String): Flow<Song?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSong(song: Song)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSongs(songs: List<Song>)

    @Update
    suspend fun updateSong(song: Song)

    @Delete
    suspend fun deleteSong(song: Song)

    @Query("UPDATE songs SET localUri = :localUri, isDownloaded = :isDownloaded, albumArtUrl = :albumArtUrl WHERE id = :songId")
    suspend fun updateSongDownloadStatus(songId: String, localUri: String?, isDownloaded: Boolean, albumArtUrl: String?)


    // --- Playlists Queries ---
    @Query("SELECT * FROM playlists ORDER BY name ASC")
    fun getAllPlaylists(): Flow<List<Playlist>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: Playlist): Long

    @Update
    suspend fun updatePlaylist(playlist: Playlist)

    @Delete
    suspend fun deletePlaylist(playlist: Playlist)

    @Query("DELETE FROM playlist_song_cross_ref WHERE playlistId = :playlistId")
    suspend fun deletePlaylistSongs(playlistId: Long)


    // --- Playlist & Songs Relationships ---
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistSongCrossRef(crossRef: PlaylistSongCrossRef)

    @Delete
    suspend fun deletePlaylistSongCrossRef(crossRef: PlaylistSongCrossRef)

    @Query("""
        SELECT s.* FROM songs s 
        INNER JOIN playlist_song_cross_ref r ON s.id = r.songId 
        WHERE r.playlistId = :playlistId 
        ORDER BY s.title ASC
    """)
    fun getSongsForPlaylist(playlistId: Long): Flow<List<Song>>

    @Query("SELECT COUNT(*) FROM playlist_song_cross_ref WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun isSongInPlaylist(playlistId: Long, songId: String): Int


    // --- Download Jobs Queries ---
    @Query("SELECT * FROM download_jobs ORDER BY dateUpdated DESC")
    fun getAllDownloadJobs(): Flow<List<DownloadJob>>

    @Query("SELECT * FROM download_jobs WHERE id = :id")
    suspend fun getDownloadJob(id: String): DownloadJob?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownloadJob(job: DownloadJob)

    @Query("UPDATE download_jobs SET bytesDownloaded = :bytesDownloaded, totalBytes = :totalBytes, progress = :progress, dateUpdated = :dateUpdated WHERE id = :id")
    suspend fun updateDownloadJobProgress(id: String, bytesDownloaded: Long, totalBytes: Long, progress: Float, dateUpdated: Long = System.currentTimeMillis())

    @Query("UPDATE download_jobs SET status = :status, localUri = :localUri, error = :error, dateUpdated = :dateUpdated WHERE id = :id")
    suspend fun updateDownloadJobStatus(id: String, status: String, localUri: String?, error: String?, dateUpdated: Long = System.currentTimeMillis())

    @Query("DELETE FROM download_jobs WHERE id = :id")
    suspend fun deleteDownloadJob(id: String)
}
