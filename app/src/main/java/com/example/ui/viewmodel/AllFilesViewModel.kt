package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.LocalFile
import com.example.data.repository.MediaRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Lifecycle-safe, asynchronous View Model to manage state for the "All Files" tab.
 */
class AllFilesViewModel(private val mediaRepository: MediaRepository) : ViewModel() {

    val localFiles: StateFlow<List<LocalFile>> = mediaRepository.localFiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val isScanning: StateFlow<Boolean> = mediaRepository.isScanning
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        refreshFiles()
    }

    fun refreshFiles() {
        viewModelScope.launch {
            mediaRepository.refreshMediaFiles()
        }
    }
}

/**
 * Factory class for creating AllFilesViewModel with appropriate dependencies.
 */
class AllFilesViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AllFilesViewModel::class.java)) {
            return AllFilesViewModel(MediaRepository(context.applicationContext)) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
