package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "download_jobs")
data class DownloadJob(
    @PrimaryKey val id: String, // Typically the direct URL or system task ID
    val songId: String,
    val title: String,
    val url: String,
    val status: String, // PENDING, DOWNLOADING, PAUSED, COMPLETED, FAILED
    val progress: Float = 0f, // 0.0 to 1.0f
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val localUri: String? = null,
    val error: String? = null,
    val dateUpdated: Long = System.currentTimeMillis()
) {
    val isCompleted: Boolean get() = status == "COMPLETED"
    val isFailed: Boolean get() = status == "FAILED"
    val isDownloading: Boolean get() = status == "DOWNLOADING"
}
