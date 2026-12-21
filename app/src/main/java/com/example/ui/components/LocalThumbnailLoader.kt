package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import com.example.data.model.LocalFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Universal high-performance thumbnail extractor with memory caching.
 * Loads physical thumbnails asynchronously for both Video and Audio files on any Android API Level.
 */
object LocalThumbnailLoader {
    private const val TAG = "LocalThumbnailLoader"

    // LRU caching to avoid repeatedly querying ContentProvider on list scroll layouts
    private val memoryCache: LruCache<String, Bitmap> by lazy {
        val maxMemory = (Runtime.getRuntime().maxMemory() / 1024).toInt()
        val cacheSize = maxMemory / 12 // Restrict cache to 1/12th of total available VM heap
        object : LruCache<String, Bitmap>(cacheSize) {
            override fun sizeOf(key: String, bitmap: Bitmap): Int {
                return bitmap.byteCount / 1024 // Size expressed in kilobytes
            }
        }
    }

    /**
     * Retrieves video thumbnail or audio album cover. Looks up LruCache first.
     */
    suspend fun getThumbnail(context: Context, file: LocalFile): Bitmap? = withContext(Dispatchers.IO) {
        val cached = memoryCache.get(file.id)
        if (cached != null) {
            return@withContext cached
        }

        val bitmap = loadThumbnailFromSystem(context, file)
        if (bitmap != null) {
            memoryCache.put(file.id, bitmap)
        }
        bitmap
    }

    private fun loadThumbnailFromSystem(context: Context, file: LocalFile): Bitmap? {
        val resolver = context.contentResolver

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                if (file.isVideo) {
                    val uri = Uri.parse(file.path)
                    resolver.loadThumbnail(uri, Size(180, 180), null)
                } else {
                    // It's an audio file! Load album art thumbnail using high-performance album URI
                    val artUrl = file.albumArtUrl
                    if (!artUrl.isNullOrEmpty() && artUrl.startsWith("content://")) {
                        try {
                            val lastSegment = artUrl.substringAfterLast("/")
                            val albumId = lastSegment.toLongOrNull()
                            if (albumId != null && albumId >= 0) {
                                val albumUri = android.content.ContentUris.withAppendedId(
                                    android.provider.MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI,
                                    albumId
                                )
                                resolver.loadThumbnail(albumUri, Size(180, 180), null)
                            } else {
                                null
                            }
                        } catch (ex: Exception) {
                            Log.w(TAG, "loadThumbnail failed for album uri of $artUrl: ${ex.message}")
                            null
                        }
                    } else {
                        // Fallback: try loading thumbnail on audio uri itself
                        val uri = Uri.parse(file.path)
                        resolver.loadThumbnail(uri, Size(180, 180), null)
                    }
                }
            } else {
                // Legacy system levels fallback
                val idLong = file.id.substringAfterLast("_").toLongOrNull() ?: return null
                if (file.isVideo) {
                    @Suppress("DEPRECATION")
                    MediaStore.Video.Thumbnails.getThumbnail(
                        resolver,
                        idLong,
                        MediaStore.Video.Thumbnails.MINI_KIND,
                        null
                    )
                } else {
                    // Audio album cover source loading via explicit stream
                    val artUriStr = file.albumArtUrl ?: return null
                    val artUri = Uri.parse(artUriStr)
                    context.contentResolver.openInputStream(artUri)?.use { stream ->
                        android.graphics.BitmapFactory.decodeStream(stream)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not map thumbnail for: ${file.title}. Message: ${e.message}")
            null
        }
    }
}
