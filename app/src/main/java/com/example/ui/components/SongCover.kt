package com.example.ui.components

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Composable
fun SongCover(
    song: Song,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    var resolvedModel by remember(song.id, song.albumArtUrl, song.localUri) { mutableStateOf<Any?>(null) }
    var useFallback by remember(song.id) { mutableStateOf(false) }
    var isExtracting by remember(song.id) { mutableStateOf(song.isPlayableOffline) }

    // Start extraction on the fly if needed
    LaunchedEffect(song.id, song.albumArtUrl, song.localUri) {
        val playUri = song.playUri
        isExtracting = song.isPlayableOffline
        
        // 1. If it's a remote web image (http/https) or standard local file path, use it directly (skip content:// here to let it extract with high-fidelity below)
        val imageUrl = song.albumArtUrl
        if (!imageUrl.isNullOrEmpty()) {
            val isDefaultPlaceholder = imageUrl == "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=400" ||
                    imageUrl == "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400"

            if (!isDefaultPlaceholder && (imageUrl.startsWith("http") || imageUrl.startsWith("file"))) {
                resolvedModel = imageUrl
                useFallback = false
                isExtracting = false
                return@LaunchedEffect
            }
        }

        // 2. If it's a playable offline song (local or downloaded file), try extracting metadata or thumbnail
        if (song.isPlayableOffline) {
            val cachedFile = File(context.cacheDir, "extracted_art/art_on_fly_${song.id.hashCode()}.jpg")
            if (cachedFile.exists() && cachedFile.length() > 0) {
                resolvedModel = cachedFile
                useFallback = false
                isExtracting = false
                return@LaunchedEffect
            }

            // Extract asynchronously on background thread
            val extractedModel = withContext(Dispatchers.IO) {
                val artDir = File(context.cacheDir, "extracted_art").apply { mkdirs() }
                val artFile = File(artDir, "art_on_fly_${song.id.hashCode()}.jpg")

                // A. On Android Q (10) and above, try the high-performance loadThumbnail API
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Try the album URI first (since album art is stored at the album level)
                    val artUrl = song.albumArtUrl
                    if (!artUrl.isNullOrEmpty() && artUrl.startsWith("content://")) {
                        try {
                            val lastSegment = artUrl.substringAfterLast("/")
                            val albumId = lastSegment.toLongOrNull()
                            if (albumId != null && albumId >= 0) {
                                val albumUri = ContentUris.withAppendedId(
                                    android.provider.MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI,
                                    albumId
                                )
                                val bitmap = context.contentResolver.loadThumbnail(albumUri, Size(400, 400), null)
                                FileOutputStream(artFile).use { out ->
                                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                                }
                                return@withContext artFile
                            }
                        } catch (ex: Exception) {
                            Log.w("SongCover", "loadThumbnail failed for album uri of $artUrl: ${ex.message}")
                        }
                    }

                    // Try the song media URI as fallback
                    if (playUri.startsWith("content://")) {
                        try {
                            val uri = Uri.parse(playUri)
                            val bitmap = context.contentResolver.loadThumbnail(uri, Size(400, 400), null)
                            FileOutputStream(artFile).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                            }
                            return@withContext artFile
                        } catch (ex: Exception) {
                            Log.w("SongCover", "loadThumbnail failed for song uri $playUri: ${ex.message}")
                        }
                    }
                }

                // B. Fallback: Try decoding the albumArtUrl (content://media/external/audio/albumart/...) via openInputStream
                val artUrl = song.albumArtUrl
                if (!artUrl.isNullOrEmpty() && artUrl.startsWith("content://")) {
                    try {
                        context.contentResolver.openInputStream(Uri.parse(artUrl))?.use { stream ->
                            val bitmap = BitmapFactory.decodeStream(stream)
                            if (bitmap != null) {
                                FileOutputStream(artFile).use { out ->
                                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                                }
                                return@withContext artFile
                            }
                        }
                    } catch (ex: Exception) {
                        Log.w("SongCover", "openInputStream failed for $artUrl: ${ex.message}")
                    }
                }

                // C. Fallback: MediaMetadataRetriever (embedded artwork or video thumbnail frame)
                val retriever = MediaMetadataRetriever()
                try {
                    val uri = Uri.parse(playUri)
                    if (playUri.startsWith("content://")) {
                        retriever.setDataSource(context, uri)
                    } else if (playUri.startsWith("file://")) {
                        retriever.setDataSource(playUri.substring(7))
                    } else {
                        retriever.setDataSource(playUri)
                    }

                    val artBytes = retriever.embeddedPicture
                    if (artBytes != null) {
                        FileOutputStream(artFile).use { out ->
                            out.write(artBytes)
                        }
                        return@withContext artFile
                    } else if (song.isVideo || playUri.endsWith(".mp4", ignoreCase = true)) {
                        // Extract first frame
                        val bitmap = retriever.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: retriever.frameAtTime
                        if (bitmap != null) {
                            FileOutputStream(artFile).use { out ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
                            }
                            return@withContext artFile
                        }
                    }
                } catch (ex: Exception) {
                    Log.w("SongCover", "MediaMetadataRetriever failed for $playUri: ${ex.message}")
                } finally {
                    try {
                        retriever.release()
                    } catch (e: Exception) {}
                }

                // D. Fallback: Search iTunes API for the official album cover online
                val title = song.title
                val artist = song.artist
                if (title.isNotEmpty() && title != "Unknown Track" && artist != "Unknown Artist") {
                    try {
                        var cleanTitle = title
                            .replace(Regex("^\\d+\\s*[-_.]?\\s*"), "") // Strip leading track number
                            .replace(Regex("\\(.*?\\)"), "") // Strip parentheses
                            .replace(Regex("\\[.*?\\]"), "") // Strip brackets
                            .trim()
                        if (cleanTitle.isEmpty()) cleanTitle = title

                        var cleanArtist = artist
                            .replace(Regex("\\(.*?\\)"), "")
                            .replace(Regex("\\[.*?\\]"), "")
                            .split(",").first().trim() // Use the first artist if comma-separated
                        if (cleanArtist.isEmpty()) cleanArtist = artist

                        val query = java.net.URLEncoder.encode("$cleanArtist $cleanTitle", "UTF-8")
                        val url = java.net.URL("https://itunes.apple.com/search?term=$query&media=music&limit=1")
                        val connection = url.openConnection() as java.net.HttpURLConnection
                        connection.requestMethod = "GET"
                        connection.connectTimeout = 4000
                        connection.readTimeout = 4000
                        
                        val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                        val artworkUrlIndex = responseText.indexOf("\"artworkUrl100\":\"")
                        if (artworkUrlIndex != -1) {
                            val start = artworkUrlIndex + "\"artworkUrl100\":\"".length
                            val end = responseText.indexOf("\"", start)
                            if (end != -1) {
                                val url100 = responseText.substring(start, end).replace("\\/", "/")
                                val highResUrl = url100.replace("100x100", "500x500")
                                
                                val imgUrl = java.net.URL(highResUrl)
                                val imgConn = imgUrl.openConnection() as java.net.HttpURLConnection
                                imgConn.connectTimeout = 4000
                                imgConn.readTimeout = 4000
                                imgConn.inputStream.use { input ->
                                    FileOutputStream(artFile).use { output ->
                                        input.copyTo(output)
                                    }
                                }
                                if (artFile.exists() && artFile.length() > 0) {
                                    return@withContext artFile
                                }
                            }
                        }
                    } catch (ex: Exception) {
                        Log.w("SongCover", "Online artwork fetch failed for $artist - $title: ${ex.message}")
                    }
                }

                null
            }

            if (extractedModel != null) {
                resolvedModel = extractedModel
                useFallback = false
                isExtracting = false
                return@LaunchedEffect
            }
        }

        // 3. If any web image or content URI exists that's not a generic placeholder, use it
        val finalUrl = song.albumArtUrl
        if (!finalUrl.isNullOrEmpty()) {
            val isDefaultPlaceholder = finalUrl == "https://images.unsplash.com/photo-1514525253161-7a46d19cd819?w=400" ||
                    finalUrl == "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400"
            if (!isDefaultPlaceholder) {
                resolvedModel = finalUrl
                useFallback = false
            } else {
                useFallback = true
            }
        } else {
            useFallback = true
        }
        isExtracting = false
    }

    if (useFallback || (isExtracting && resolvedModel == null)) {
        // Procedurally generated gorgeous, unique gradient cover based on title/artist hash codes!
        val songName = song.title
        val artistName = song.artist
        
        val colors = remember(song.id) {
            val hash1 = songName.hashCode()
            val hash2 = artistName.hashCode()
            
            // Generate distinct vibrant colors
            val h1 = kotlin.math.abs(hash1) % 360
            val h2 = kotlin.math.abs(hash2) % 360
            val s = 0.65f
            val v = 0.85f
            
            val color1 = Color.hsv(h1.toFloat(), s, v)
            val color2 = Color.hsv(((h1 + 120) % 360).toFloat(), s, 0.45f)
            val color3 = Color.hsv(h2.toFloat(), 0.4f, v)
            
            listOf(color1, color2, color3)
        }

        val initial = remember(song.title) {
            val clean = song.title.trim()
            if (clean.isNotEmpty()) clean.take(1).uppercase() else "♪"
        }

        Box(
            modifier = modifier
                .background(Brush.linearGradient(colors)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(4.dp)
            ) {
                // Initial or beautiful icon
                Text(
                    text = initial,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(2.dp))
                
                Icon(
                    imageVector = if (song.isVideo) Icons.Default.Videocam else Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    } else {
        AsyncImage(
            model = resolvedModel ?: song.albumArtUrl,
            contentDescription = "Cover for ${song.title}",
            modifier = modifier,
            contentScale = contentScale,
            onError = {
                // If the dynamic load fails, fallback to procedure
                useFallback = true
            }
        )
    }
}
