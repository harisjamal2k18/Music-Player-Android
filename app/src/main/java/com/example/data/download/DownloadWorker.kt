package com.example.data.download

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.database.MusicDatabase
import com.example.data.model.DownloadJob
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class DownloadWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val songId = inputData.getString(KEY_SONG_ID) ?: return Result.failure()
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE) ?: "Track"

        val database = MusicDatabase.getDatabase(applicationContext)
        val songDao = database.songDao()

        val downloadJobId = url // Use the URL as the identifier of the job
        
        Log.d("DownloadWorker", "Starting download: $title ($url)")

        // Initialize or update download job in Room
        val initialJob = DownloadJob(
            id = downloadJobId,
            songId = songId,
            title = title,
            url = url,
            status = "DOWNLOADING",
            progress = 0f,
            bytesDownloaded = 0,
            totalBytes = 0,
            localUri = null
        )
        songDao.insertDownloadJob(initialJob)

        // Target output file
        val downloadsDir = File(applicationContext.filesDir, "downloads").apply { mkdirs() }
        val extension = if (url.contains(".mp4") || url.contains("video")) "mp4" else "mp3"
        val outputFile = File(downloadsDir, "${songId}_offline.$extension")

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
                .build()
        } catch (e: Exception) {
            OkHttpClient()
        }
        val request = Request.Builder().url(url).build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP error code: ${response.code}")
                }

                val body = response.body ?: throw IOException("Empty response body")
                val contentLength = body.contentLength()
                val inputStream = body.byteStream()
                
                FileOutputStream(outputFile).use { outputStream ->
                    val buffer = ByteArray(8192)
                    var bytesRead: Int
                    var totalBytesRead = 0L
                    var lastUpdateTimestamp = 0L

                    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                        if (isStopped) {
                            Log.d("DownloadWorker", "Download stopped by user: $title")
                            // Update job to PAUSED or FAILED depending on trigger
                            songDao.updateDownloadJobStatus(downloadJobId, "FAILED", null, "Cancelled")
                            outputFile.delete()
                            return Result.failure()
                        }

                        outputStream.write(buffer, 0, bytesRead)
                        totalBytesRead += bytesRead

                        val currentTimestamp = System.currentTimeMillis()
                        // Throttle database updates to avoid high-freq locking (max every 250ms)
                        if (currentTimestamp - lastUpdateTimestamp > 250 || totalBytesRead == contentLength) {
                            val progress = if (contentLength > 0) totalBytesRead.toFloat() / contentLength else 0f
                            songDao.updateDownloadJobProgress(downloadJobId, totalBytesRead, contentLength, progress)
                            setProgress(workDataOf(KEY_PROGRESS to progress))
                            lastUpdateTimestamp = currentTimestamp
                        }
                    }
                    outputStream.flush()
                }

                Log.d("DownloadWorker", "Download completed successfully: $title saving to ${outputFile.absolutePath}")

                // Update Download Job as COMPLETED
                songDao.updateDownloadJobStatus(
                    id = downloadJobId,
                    status = "COMPLETED",
                    localUri = outputFile.absolutePath,
                    error = null
                )

                // Query existing song to get its current artwork as default fallback
                val existingSong = songDao.getSongById(songId)
                var artUrlToSave = existingSong?.albumArtUrl

                // Extract embedded picture if present
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(outputFile.absolutePath)
                    val artBytes = retriever.embeddedPicture
                    if (artBytes != null) {
                        val artDir = File(applicationContext.cacheDir, "album_art").apply { mkdirs() }
                        val artFile = File(artDir, "art_download_${songId}.jpg")
                        FileOutputStream(artFile).use { out ->
                            out.write(artBytes)
                        }
                        artUrlToSave = "file://${artFile.absolutePath}"
                    }
                } catch (ex: Exception) {
                    Log.w("DownloadWorker", "Could not load embedded artwork for downloaded song: ${ex.message}")
                } finally {
                    try {
                        retriever.release()
                    } catch (ex: Exception) {
                        // ignored
                    }
                }

                // Update Song as downloaded and set local track URI
                songDao.updateSongDownloadStatus(
                    songId = songId,
                    localUri = outputFile.absolutePath,
                    isDownloaded = true,
                    albumArtUrl = artUrlToSave
                )

                return Result.success()
            }
        } catch (e: Exception) {
            Log.e("DownloadWorker", "Download failed: ${e.message}", e)
            if (outputFile.exists()) {
                outputFile.delete()
            }
            songDao.updateDownloadJobStatus(
                id = downloadJobId,
                status = "FAILED",
                localUri = null,
                error = e.message ?: "Unknown error"
            )
            return Result.failure()
        }
    }

    companion object {
        const val KEY_SONG_ID = "key_song_id"
        const val KEY_URL = "key_url"
        const val KEY_TITLE = "key_title"
        const val KEY_PROGRESS = "key_progress"
    }
}
