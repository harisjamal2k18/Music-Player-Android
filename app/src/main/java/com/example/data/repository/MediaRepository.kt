package com.example.data.repository

import android.content.Context
import com.example.data.model.LocalFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Repository to manage scanning and state caching of all media files on device storage.
 */
class MediaRepository(context: Context) {

    private val mediaScanner = MediaScanner(context.applicationContext)
    
    private val _localFiles = MutableStateFlow<List<LocalFile>>(emptyList())
    val localFiles: Flow<List<LocalFile>> = _localFiles.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: Flow<Boolean> = _isScanning.asStateFlow()

    /**
     * Triggers asynchronous MediaStore scanning, updating the cached files list.
     */
    suspend fun refreshMediaFiles() {
        if (_isScanning.value) return
        _isScanning.value = true
        try {
            val files = mediaScanner.scanLocalMediaFiles()
            _localFiles.value = files
        } finally {
            _isScanning.value = false
        }
    }
}
