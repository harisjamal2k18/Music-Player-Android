package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import com.example.ui.components.LocalThumbnailLoader
import com.example.data.model.LocalFile
import com.example.data.model.Song
import com.example.ui.viewmodel.AllFilesViewModel
import com.example.ui.viewmodel.AllFilesViewModelFactory
import com.example.ui.viewmodel.MusicViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import java.text.DecimalFormat
import kotlin.math.log10
import kotlin.math.pow

@Composable
fun MediaThumbnail(
    file: LocalFile,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bitmap by remember(file.id) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(file.id) {
        bitmap = LocalThumbnailLoader.getThumbnail(context, file)
    }

    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "Thumbnail for ${file.title}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                imageVector = if (file.isVideo) Icons.Default.Movie else Icons.Default.MusicNote,
                contentDescription = "Media Icon",
                tint = if (file.isVideo) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun AllFilesScreen(
    musicViewModel: MusicViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val allFilesViewModel: AllFilesViewModel = viewModel(
        factory = AllFilesViewModelFactory(context)
    )

    val localFiles by allFilesViewModel.localFiles.collectAsState()
    val isScanning by allFilesViewModel.isScanning.collectAsState()

    var sortOrder by remember { mutableStateOf("Recent") }
    var manualFilesOrder by remember { mutableStateOf<List<String>>(emptyList()) }

    fun <T> List<T>.moveItem(index: Int, direction: Int): List<T> {
        val targetIndex = index + direction
        if (targetIndex !in indices) return this
        val list = this.toMutableList()
        val item = list.removeAt(index)
        list.add(targetIndex, item)
        return list
    }

    val sortedFiles = remember(localFiles, sortOrder, manualFilesOrder) {
        when (sortOrder) {
            "A-Z" -> localFiles.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            "Z-A" -> localFiles.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title })
            "Manual" -> {
                if (manualFilesOrder.isEmpty()) {
                    localFiles
                } else {
                    localFiles.sortedBy { file ->
                        val index = manualFilesOrder.indexOf(file.id)
                        if (index == -1) Int.MAX_VALUE else index
                    }
                }
            }
            else -> localFiles
        }
    }

    // 1. Storage Permissions checking based on Android Target SDK level
    val permissionsToRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        listOf(
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VIDEO
        )
    } else {
        listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    val permissionsState = rememberMultiplePermissionsState(permissions = permissionsToRequest)

    LaunchedEffect(permissionsState.allPermissionsGranted) {
        if (permissionsState.allPermissionsGranted) {
            allFilesViewModel.refreshFiles()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("all_files_screen_column")
    ) {
        // --- Tab Header ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Storage Files 📁",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Discovered audio & video files on device",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(
                onClick = {
                    if (permissionsState.allPermissionsGranted) {
                        allFilesViewModel.refreshFiles()
                    } else {
                        permissionsState.launchMultiplePermissionRequest()
                    }
                },
                modifier = Modifier.testTag("all_files_refresh_button")
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh Scanner",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // --- Permissions Guard UI ---
        if (!permissionsState.allPermissionsGranted) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                    )
                    Text(
                        text = "Permissions Required",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "To access and catalog audio or video from your local device storage, the application requires local file read permissions.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Button(
                        onClick = { permissionsState.launchMultiplePermissionRequest() },
                        modifier = Modifier.testTag("all_files_grant_permission_btn")
                    ) {
                        Text("Grant Storage Access")
                    }
                }
            }
        } else {
            // --- Scanned Media Files List ---
            if (localFiles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderZip,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        Text(
                            text = "No files found",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "We couldn't detect any compatible .mp3, .m4a, .wav, .ogg, .mp4, .mkv, .3gp, or .webm streams in standard folders.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Button(
                            onClick = { allFilesViewModel.refreshFiles() },
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            Text("Retry Scan")
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Sorting Options Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Sort Files",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Recent", "A-Z", "Z-A", "Manual").forEach { order ->
                                val isSelected = sortOrder == order
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                        )
                                        .clickable { sortOrder = order }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = when (order) {
                                                "Recent" -> Icons.Default.Schedule
                                                "A-Z" -> Icons.Default.ArrowUpward
                                                "Manual" -> Icons.Default.SwapVert
                                                else -> Icons.Default.ArrowDownward
                                            },
                                            contentDescription = null,
                                            tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = order,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 80.dp) // Offset for Mini Player
                    ) {
                        items(sortedFiles, key = { it.id }) { file ->
                            LocalFileItem(
                                file = file,
                                onPlayInAppClick = {
                                    val song = file.toSong()
                                    // Convert current discovered local files into a play queue context
                                    val queue = sortedFiles.map { it.toSong() }
                                    musicViewModel.playSong(song, queue)
                                    Toast.makeText(context, "Playing ${file.title}", Toast.LENGTH_SHORT).show()
                                },
                                onOpenExternalClick = {
                                    openInExternalSystemPlayer(context, file)
                                },
                                isManualSort = sortOrder == "Manual",
                                onMoveUp = {
                                    val curList = if (manualFilesOrder.isEmpty()) localFiles.map { it.id } else manualFilesOrder
                                    val idx = curList.indexOf(file.id)
                                    if (idx != -1) {
                                        manualFilesOrder = curList.moveItem(idx, -1)
                                    }
                                },
                                onMoveDown = {
                                    val curList = if (manualFilesOrder.isEmpty()) localFiles.map { it.id } else manualFilesOrder
                                    val idx = curList.indexOf(file.id)
                                    if (idx != -1) {
                                        manualFilesOrder = curList.moveItem(idx, 1)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LocalFileItem(
    file: LocalFile,
    onPlayInAppClick: () -> Unit,
    onOpenExternalClick: () -> Unit,
    isManualSort: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("file_item_${file.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onPlayInAppClick() }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Thumbnail / File Type Badge Icon container
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                MediaThumbnail(
                    file = file,
                    modifier = Modifier.fillMaxSize()
                )

                // Small format badge
                val extension = file.path.substringAfterLast(".", "").uppercase()
                if (extension.isNotEmpty() && extension.length <= 4) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .background(
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                shape = RoundedCornerShape(topStart = 4.dp)
                            )
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = extension,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.inverseSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // File Information Details
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = file.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Badge descriptor
                    Box(
                        modifier = Modifier
                            .background(
                                color = if (file.isVideo) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = if (file.isVideo) "Video" else "Audio",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (file.isVideo) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }

                    Text(
                        text = formatFileSize(file.size),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (file.duration > 0) {
                        Text(
                            text = "•",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatDuration(file.duration),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Debug File physical path representation
                Text(
                    text = file.path.substringAfter("content://"),
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            if (isManualSort) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { onMoveUp?.invoke() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = "Move Up",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { onMoveDown?.invoke() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Move Down",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // Overflow action button for extra options
            var expandedMenu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { expandedMenu = true }) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Media options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                DropdownMenu(
                    expanded = expandedMenu,
                    onDismissRequest = { expandedMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Play In-App") },
                        leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                        onClick = {
                            expandedMenu = false
                            onPlayInAppClick()
                        }
                    )
                    
                    DropdownMenuItem(
                        text = { Text("Open in Device Player") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                        onClick = {
                            expandedMenu = false
                            onOpenExternalClick()
                        }
                    )
                }
            }
        }
    }
}

/**
 * Fires a standard Android Intent to open files in third party or system viewers/players.
 */
private fun openInExternalSystemPlayer(context: Context, file: LocalFile) {
    try {
        val uri = Uri.parse(file.path)
        val type = if (file.isVideo) "video/*" else "audio/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, type)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Open media file with:"))
    } catch (e: Exception) {
        Toast.makeText(context, "No default app available to play this content.", Toast.LENGTH_SHORT).show()
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceAtMost(units.size - 1)
    return DecimalFormat("#,##0.#").format(bytes / 1024.0.pow(digitGroups.toDouble())) + " " + units[digitGroups]
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%d:%02d", minutes, seconds)
}

private fun formatDate(timestampMs: Long): String {
    if (timestampMs <= 0) return "No Date"
    return try {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
        sdf.format(java.util.Date(timestampMs))
    } catch (e: Exception) {
        "Invalid Date"
    }
}
