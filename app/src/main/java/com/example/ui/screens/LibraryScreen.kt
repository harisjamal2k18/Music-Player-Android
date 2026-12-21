package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.os.Build
import android.widget.Toast
import android.view.LayoutInflater
import android.view.ViewGroup
import com.google.android.material.tabs.TabLayout
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FeaturedPlayList
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import coil.compose.AsyncImage
import com.example.ui.components.SongCover
import com.example.data.model.Playlist
import com.example.data.model.Song
import com.example.ui.viewmodel.MusicViewModel
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.google.accompanist.permissions.rememberMultiplePermissionsState

fun <T> List<T>.moveItem(index: Int, direction: Int): List<T> {
    val targetIndex = index + direction
    if (targetIndex !in indices) return this
    val list = this.toMutableList()
    val item = list.removeAt(index)
    list.add(targetIndex, item)
    return list
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun LibraryScreen(
    viewModel: MusicViewModel,
    isVideoTab: Boolean,
    onSelectSong: (Song) -> Unit,
    onLongPressSong: (Song) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val songs by viewModel.allSongs.collectAsState()
    val localSongs by viewModel.localSongs.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scannedCount by viewModel.scannedSongsCount.collectAsState()

    val context = LocalContext.current

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            viewModel.scanCustomFolder(it)
        }
    }

    var selectedTab by remember { mutableStateOf(0) }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var folderSortOrder by remember { mutableStateOf("A-Z") }
    var songSortOrder by remember { mutableStateOf("A-Z") }
    var tracksTabSortOrder by remember { mutableStateOf(viewModel.getSavedTracksTabSortOrder()) }
    var manualTracksOrder by remember { mutableStateOf(viewModel.getSavedManualTracksOrder()) }
    var manualTracksLocked by remember { mutableStateOf(viewModel.getSavedManualTracksLocked()) }

    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var newPlaylistDesc by remember { mutableStateOf("") }

    var selectedPlaylistForSongAdd by remember { mutableStateOf<Song?>(null) }

    // Multi-version Android permissions checker for both audio and video
    val permissionsToRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        listOf(
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VIDEO
        )
    } else {
        listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    val permissionsState = rememberMultiplePermissionsState(permissions = permissionsToRequest)

    // Automatically scan storage once permissions are granted or found already active on launch
    LaunchedEffect(permissionsState.allPermissionsGranted) {
        if (permissionsState.allPermissionsGranted) {
            viewModel.scanDeviceLibrary()
        }
    }

    // Notify user of scan completion
    LaunchedEffect(scannedCount) {
        scannedCount?.let {
            Toast.makeText(context, "Scanning complete! Imported $it local tracks.", Toast.LENGTH_LONG).show()
            viewModel.clearScannedSongsStatus()
        }
    }

    var selectedDetailPlaylist by remember { mutableStateOf<PlaylistDetailInfo?>(null) }

    if (selectedDetailPlaylist != null) {
        BackHandler(enabled = true) {
            selectedDetailPlaylist = null
        }
        PlaylistDetailView(
            detailInfo = selectedDetailPlaylist!!,
            songs = songs,
            playlists = playlists,
            isVideoTab = isVideoTab,
            viewModel = viewModel,
            onSelectSong = onSelectSong,
            onLongPressSong = onLongPressSong,
            onBack = { selectedDetailPlaylist = null }
        )
    } else {
        Column(
            modifier = modifier
                .fillMaxSize()
                .testTag("library_screen_column")
        ) {
        // --- Classic TabLayout Design integrated via AndroidView ---
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface),
            factory = { ctx ->
                // Inflate the custom TabLayout from layout XML, wrapping in Theme.MyApplication
                val themedCtx = android.view.ContextThemeWrapper(ctx, R.style.Theme_MyApplication)
                val view = LayoutInflater.from(themedCtx).inflate(R.layout.layout_library_tabs, null, false)
                val tabLayout = view.findViewById<TabLayout>(R.id.libraryTabLayout)
                
                // Set layout parameters to match parent width
                view.layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                
                // Clear any auto-generated tabs to avoid redundancy
                tabLayout.removeAllTabs()
                
                // Add text-only tabs spanning across the view ("Playlists", "Tracks", "Folders")
                tabLayout.addTab(tabLayout.newTab().setText("Playlists"))
                tabLayout.addTab(tabLayout.newTab().setText("Tracks"))
                tabLayout.addTab(tabLayout.newTab().setText("Folders"))
                
                // Apply current selection state
                tabLayout.getTabAt(selectedTab)?.select()
                
                // Bind TabLayout to local visibility visibility state instantly
                tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                    override fun onTabSelected(tab: TabLayout.Tab?) {
                        tab?.let {
                            selectedTab = it.position
                        }
                    }
                    override fun onTabUnselected(tab: TabLayout.Tab?) {}
                    override fun onTabReselected(tab: TabLayout.Tab?) {}
                })
                
                view
            },
            update = { view ->
                val tabLayout = view.findViewById<TabLayout>(R.id.libraryTabLayout)
                if (tabLayout.selectedTabPosition != selectedTab) {
                    tabLayout.getTabAt(selectedTab)?.select()
                }
            }
        )

        // --- Context-Relevant Actions Bar shown under the TabLayout for Folder Import & Scan ---
        if (selectedTab == 2) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Local Folders & Songs",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )

                FilledTonalButton(
                    onClick = { folderLauncher.launch(null) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import Folder", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                FilledTonalIconButton(
                    onClick = {
                        if (permissionsState.allPermissionsGranted) {
                            viewModel.scanDeviceLibrary()
                        } else {
                            permissionsState.launchMultiplePermissionRequest()
                        }
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Scan device storage",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        } else {
            // Elegant subtle top spacer for Playlists or Tracks content
            Spacer(modifier = Modifier.height(8.dp))
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (selectedTab) {
                0 -> {
                    PlaylistsTab(
                        playlists = playlists,
                        songs = songs,
                        isVideoTab = isVideoTab,
                        viewModel = viewModel,
                        onCreatePlaylistClick = { showCreatePlaylistDialog = true },
                        onSelectSong = onSelectSong,
                        onLongPressSong = onLongPressSong,
                        onPlaylistClick = { selectedDetailPlaylist = it }
                    )
                }
                1 -> {
                    val filteredSongs = remember(songs, isVideoTab) {
                        songs.filter { it.isVideo == isVideoTab }
                    }

                    val allSongsOrderedIds = remember(filteredSongs, manualTracksOrder) {
                        val orderSet = manualTracksOrder.intersect(filteredSongs.map { it.id }.toSet())
                        val orderedList = manualTracksOrder.filter { orderSet.contains(it) }.toMutableList()
                        // Append any missing song IDs
                        filteredSongs.forEach { song ->
                            if (!orderedList.contains(song.id)) {
                                orderedList.add(song.id)
                            }
                        }
                        orderedList
                    }

                    val sortedSongs = remember(filteredSongs, tracksTabSortOrder, allSongsOrderedIds) {
                        when (tracksTabSortOrder) {
                            "A-Z" -> filteredSongs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
                            "Z-A" -> filteredSongs.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title })
                            "Manual" -> {
                                filteredSongs.sortedBy { song ->
                                    val index = allSongsOrderedIds.indexOf(song.id)
                                    if (index == -1) Int.MAX_VALUE else index
                                }
                            }
                            else -> filteredSongs
                        }
                    }

                    Column(modifier = Modifier.fillMaxSize()) {
                        // Interactive sorting options for tracks
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Sort Tracks",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (tracksTabSortOrder == "Manual") {
                                    IconButton(
                                        onClick = {
                                            manualTracksLocked = !manualTracksLocked
                                            viewModel.saveManualTracksLocked(manualTracksLocked)
                                            val msg = if (manualTracksLocked) "Selection locked permanently" else "Manual reorder enabled"
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (manualTracksLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                            contentDescription = "Toggle sort lock",
                                            tint = if (manualTracksLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                listOf("A-Z", "Z-A", "Manual").forEach { order ->
                                    val isSelected = tracksTabSortOrder == order
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                            )
                                            .clickable {
                                                tracksTabSortOrder = order
                                                viewModel.saveTracksTabSortOrder(order)
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = when (order) {
                                                    "A-Z" -> Icons.Default.ArrowUpward
                                                    "Z-A" -> Icons.Default.ArrowDownward
                                                    else -> Icons.Default.SwapVert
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

                        SongsTab(
                            songs = sortedSongs,
                            onSongClick = { song ->
                                viewModel.playSong(song, sortedSongs)
                                onSelectSong(song)
                            },
                            onLongSongClick = onLongPressSong,
                            onDownloadClick = { song ->
                                viewModel.startDownload(song)
                                Toast.makeText(context, "Downloading starting...", Toast.LENGTH_SHORT).show()
                            },
                            onAddToPlaylistClick = { song ->
                                selectedPlaylistForSongAdd = song
                            },
                            onToggleFavorite = { song ->
                                viewModel.toggleFavorite(song)
                                val msg = if (song.isFavorite) "Removed from Favorites" else "Marked as Favorite"
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            },
                            onDeleteSong = { song ->
                                viewModel.deleteTrack(song)
                                Toast.makeText(context, "Removed track.", Toast.LENGTH_SHORT).show()
                            },
                            onImportFolderClick = { folderLauncher.launch(null) },
                            isManualSort = tracksTabSortOrder == "Manual" && !manualTracksLocked,
                            onMoveUp = { song ->
                                val curList = allSongsOrderedIds.toMutableList()
                                val idx = curList.indexOf(song.id)
                                if (idx != -1) {
                                    val newList = curList.moveItem(idx, -1)
                                    manualTracksOrder = newList
                                    viewModel.saveManualTracksOrder(newList)
                                }
                            },
                            onMoveDown = { song ->
                                val curList = allSongsOrderedIds.toMutableList()
                                val idx = curList.indexOf(song.id)
                                if (idx != -1) {
                                    val newList = curList.moveItem(idx, 1)
                                    manualTracksOrder = newList
                                    viewModel.saveManualTracksOrder(newList)
                                }
                            }
                        )
                    }
                }
                2 -> {
                    val filteredLocalSongs = remember(localSongs, isVideoTab) {
                        localSongs.filter { it.isVideo == isVideoTab }
                    }
                    if (filteredLocalSongs.isEmpty()) {
                        LibraryEmptyState(
                            icon = Icons.Default.FolderCopy,
                            message = "No local or folder tracks imported yet.\nTap 'Import Folder' or 'Scan' above to select and scan folders."
                        )
                    } else {
                        val songsByFolder = remember(filteredLocalSongs) {
                            filteredLocalSongs.groupBy { getSongFolderName(it) }
                        }

                        val currentFolder = selectedFolder
                        if (currentFolder != null && songsByFolder.containsKey(currentFolder)) {
                            BackHandler(enabled = true) {
                                selectedFolder = null
                            }
                            // Showing songs from selected folder
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { selectedFolder = null }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = "Back to Folders",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = currentFolder,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "(${songsByFolder[currentFolder]?.size ?: 0} tracks)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                // Interactive sorting options for folder tracks
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Sort Tracks",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("A-Z", "Z-A").forEach { order ->
                                            val isSelected = songSortOrder == order
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                                    )
                                                    .clickable { songSortOrder = order }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = if (order == "A-Z") Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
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

                                val folderSongs = remember(songsByFolder[currentFolder], songSortOrder) {
                                    val originalList = songsByFolder[currentFolder] ?: emptyList()
                                    if (songSortOrder == "A-Z") {
                                        originalList.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
                                    } else {
                                        originalList.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title })
                                    }
                                }

                                SongsTab(
                                    songs = folderSongs,
                                    onSongClick = { song ->
                                        viewModel.playSong(song, folderSongs)
                                        onSelectSong(song)
                                    },
                                    onLongSongClick = onLongPressSong,
                                    onDownloadClick = { song ->
                                        viewModel.startDownload(song)
                                        Toast.makeText(context, "Downloading starting...", Toast.LENGTH_SHORT).show()
                                    },
                                    onAddToPlaylistClick = { song ->
                                        selectedPlaylistForSongAdd = song
                                    },
                                    onToggleFavorite = { song ->
                                        viewModel.toggleFavorite(song)
                                        val msg = if (song.isFavorite) "Removed from Favorites" else "Marked as Favorite"
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    },
                                    onDeleteSong = { song ->
                                        viewModel.deleteTrack(song)
                                        Toast.makeText(context, "Removed track.", Toast.LENGTH_SHORT).show()
                                    },
                                    onImportFolderClick = { folderLauncher.launch(null) }
                                )
                            }
                        } else {
                            val sortedFolderNames = remember(songsByFolder, folderSortOrder) {
                                val keys = songsByFolder.keys.toList()
                                if (folderSortOrder == "A-Z") {
                                    keys.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
                                } else {
                                    keys.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it })
                                }
                            }

                            Column {
                                // Interactive sorting options for folder list
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Sort Folders",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("A-Z", "Z-A").forEach { order ->
                                            val isSelected = folderSortOrder == order
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                                    )
                                                    .clickable { folderSortOrder = order }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        imageVector = if (order == "A-Z") Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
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

                                // Showing the list of Folders
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(sortedFolderNames) { folderName ->
                                        val count = songsByFolder[folderName]?.size ?: 0
                                        Card(
                                            onClick = { selectedFolder = folderName },
                                            colors = CardDefaults.cardColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Folder,
                                                    contentDescription = "Folder",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(36.dp)
                                                )
                                                Spacer(modifier = Modifier.width(16.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = folderName,
                                                        fontWeight = FontWeight.Bold,
                                                        style = MaterialTheme.typography.bodyLarge,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(
                                                        text = "$count tracks",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                    contentDescription = "Open folder",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }

    // --- Playlist Creation Dialog ---
    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = {
                showCreatePlaylistDialog = false
                newPlaylistName = ""
                newPlaylistDesc = ""
            },
            title = { Text("Create Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        label = { Text("Playlist Name") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPlaylistDesc,
                        onValueChange = { newPlaylistDesc = it },
                        label = { Text("Description (Optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            viewModel.createPlaylist(newPlaylistName, newPlaylistDesc)
                            showCreatePlaylistDialog = false
                            newPlaylistName = ""
                            newPlaylistDesc = ""
                        }
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showCreatePlaylistDialog = false
                        newPlaylistName = ""
                        newPlaylistDesc = ""
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // --- Add track to playlist picker ---
    if (selectedPlaylistForSongAdd != null) {
        val songToAdd = selectedPlaylistForSongAdd!!
        AlertDialog(
            onDismissRequest = { selectedPlaylistForSongAdd = null },
            title = { Text("Add to Playlist") },
            text = {
                if (playlists.isEmpty()) {
                    Text(
                        "No playlists found. Create one first from the Playlists tab.",
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(playlists) { playlist ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.addSongToPlaylist(playlist.id, songToAdd.id)
                                        Toast.makeText(context, "Added to playlist ${playlist.name}", Toast.LENGTH_SHORT).show()
                                        selectedPlaylistForSongAdd = null
                                    },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.FeaturedPlayList, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(playlist.name, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { selectedPlaylistForSongAdd = null }) {
                    Text("Close")
                }
            }
        )
    }
}

// --- Inner tab display containers ---

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongsTab(
    songs: List<Song>,
    onSongClick: (Song) -> Unit,
    onLongSongClick: (Song) -> Unit = {},
    onDownloadClick: (Song) -> Unit,
    onAddToPlaylistClick: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit = {},
    onDeleteSong: (Song) -> Unit,
    onImportFolderClick: () -> Unit,
    isManualSort: Boolean = false,
    onMoveUp: ((Song) -> Unit)? = null,
    onMoveDown: ((Song) -> Unit)? = null
) {
    var activeDragId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val thresholdPx = remember { with(density) { 68.dp.toPx() } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp)
    ) {
        if (songs.isEmpty()) {
            item {
                LibraryEmptyState(
                    icon = Icons.Default.MusicNote,
                    message = "No tracks available yet.\nTap Locate above to import local files, or search to stream."
                )
            }
        } else {
            items(songs, key = { it.id }) { song ->
                @OptIn(ExperimentalFoundationApi::class)
                val isDragging = activeDragId == song.id
                val translationY = if (isDragging) dragOffsetY else 0f

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .offset { IntOffset(0, translationY.roundToInt()) }
                        .background(
                            if (isDragging) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                            else Color.Transparent,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .combinedClickable(
                            onClick = { onSongClick(song) },
                            onLongClick = { onLongSongClick(song) }
                        )
                        .padding(vertical = 8.dp, horizontal = if (isDragging) 8.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SongCover(
                        song = song,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = ContentScale.Crop
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${song.artist} • ${song.album}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    if (isManualSort) {
                        // Drag handle
                        Icon(
                            imageVector = Icons.Default.DragHandle,
                            contentDescription = "Drag to reorder",
                            tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(40.dp)
                                .padding(8.dp)
                                .pointerInput(song.id) {
                                    detectDragGestures(
                                        onDragStart = {
                                            activeDragId = song.id
                                            dragOffsetY = 0f
                                        },
                                        onDragEnd = {
                                            activeDragId = null
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            activeDragId = null
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            if (activeDragId == song.id) {
                                                dragOffsetY += dragAmount.y
                                                val itemIndex = songs.indexOfFirst { it.id == song.id }
                                                if (itemIndex != -1) {
                                                    if (dragOffsetY > thresholdPx && itemIndex < songs.lastIndex) {
                                                        onMoveDown?.invoke(song)
                                                        dragOffsetY -= thresholdPx
                                                    } else if (dragOffsetY < -thresholdPx && itemIndex > 0) {
                                                        onMoveUp?.invoke(song)
                                                        dragOffsetY += thresholdPx
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = { onMoveUp?.invoke(song) },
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
                                onClick = { onMoveDown?.invoke(song) },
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

                    if (!song.isPlayableOffline && !song.isLocal) {
                        IconButton(onClick = { onDownloadClick(song) }) {
                            Icon(Icons.Default.Download, contentDescription = "Download offline", tint = MaterialTheme.colorScheme.secondary)
                        }
                    }

                    IconButton(onClick = { onToggleFavorite(song) }) {
                        Icon(
                            imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = "Toggle favorite",
                            tint = if (song.isFavorite) Color.Red else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(onClick = { onAddToPlaylistClick(song) }) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = "Add to playlist")
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumsTab(
    songs: List<Song>,
    onSongClick: (Song) -> Unit
) {
    val albums = remember(songs) {
        songs.groupBy { it.album }
    }

    if (albums.isEmpty()) {
        LibraryEmptyState(Icons.Default.Album, "No albums compiled yet.")
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(albums.keys.toList()) { albumTitle ->
            val albumSongs = albums[albumTitle] ?: emptyList()
            val firstSong = albumSongs.firstOrNull()
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.clickable { firstSong?.let { onSongClick(it) } }
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    if (firstSong != null) {
                        SongCover(
                            song = firstSong,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(albumTitle, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${albumSongs.size} tracks", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun ArtistsTab(
    songs: List<Song>,
    onSongClick: (Song) -> Unit
) {
    val artists = remember(songs) {
        songs.groupBy { it.artist }
    }

    if (artists.isEmpty()) {
        LibraryEmptyState(Icons.Default.Person, "No artists discovered yet.")
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(artists.keys.toList()) { artistName ->
            val artistSongs = artists[artistName] ?: emptyList()
            val firstSong = artistSongs.firstOrNull()
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.clickable { firstSong?.let { onSongClick(it) } }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(25.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(artistName, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("${artistSongs.size} songs", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

data class PlaylistDetailInfo(
    val name: String,
    val type: String, // "recently_added", "favorites", or "custom"
    val customPlaylistId: Long? = null
)

@Composable
fun PlaylistDetailView(
    detailInfo: PlaylistDetailInfo,
    songs: List<Song>,
    playlists: List<Playlist>,
    isVideoTab: Boolean,
    viewModel: MusicViewModel,
    onSelectSong: (Song) -> Unit,
    onLongPressSong: (Song) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isScanning by viewModel.isScanning.collectAsState()
    var sortOrder by remember(detailInfo) { mutableStateOf(viewModel.getSavedPlaylistSortOrder(detailInfo.type, detailInfo.customPlaylistId)) }
    var manualSongsOrder by remember(detailInfo) { mutableStateOf(viewModel.getSavedPlaylistManualOrder(detailInfo.type, detailInfo.customPlaylistId)) }
    var manualSongsLocked by remember(detailInfo) { mutableStateOf(viewModel.getSavedPlaylistManualLocked(detailInfo.type, detailInfo.customPlaylistId)) }
    var activeDragId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val thresholdPx = remember { with(density) { 68.dp.toPx() } }

    // Retrieve active songs list depending on type
    val playlistSongs = when (detailInfo.type) {
        "recently_added" -> {
            songs.filter { it.isVideo == isVideoTab && it.isPlayableOffline }
                .sortedByDescending { it.dateAdded }
        }
        "favorites" -> {
            songs.filter { it.isVideo == isVideoTab && it.isFavorite }
        }
        "custom" -> {
            // Fetch live list of custom playlist songs
            val playlistSongsState = viewModel.getSongsForPlaylist(detailInfo.customPlaylistId ?: 0L).collectAsState(emptyList())
            playlistSongsState.value
        }
        else -> emptyList()
    }

    // Create current ordered IDs list that intersects manual songs order with current playlist songs and appends new ones
    val currentOrderedIds = remember(playlistSongs, manualSongsOrder) {
        val orderSet = manualSongsOrder.intersect(playlistSongs.map { it.id }.toSet())
        val orderedList = manualSongsOrder.filter { orderSet.contains(it) }.toMutableList()
        playlistSongs.forEach { song ->
            if (!orderedList.contains(song.id)) {
                orderedList.add(song.id)
            }
        }
        orderedList
    }

    // Apply sorting
    val sortedSongs = remember(playlistSongs, sortOrder, currentOrderedIds) {
        when (sortOrder) {
            "A-Z" -> playlistSongs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            "Z-A" -> playlistSongs.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.title })
            "Manual" -> {
                playlistSongs.sortedBy { song ->
                    val index = currentOrderedIds.indexOf(song.id)
                    if (index == -1) Int.MAX_VALUE else index
                }
            }
            else -> playlistSongs
        }
    }

    // Create a state to show dialog to "Add songs to playlist"
    var showAddSongsDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // TOP BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = detailInfo.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Refresh Button
                IconButton(
                    onClick = {
                        if (!isScanning) {
                            viewModel.scanDeviceLibrary()
                            Toast.makeText(context, "Refreshing list...", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !isScanning
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh list",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (sortOrder == "Manual") {
                    IconButton(
                        onClick = {
                            manualSongsLocked = !manualSongsLocked
                            viewModel.savePlaylistManualLocked(detailInfo.type, detailInfo.customPlaylistId, manualSongsLocked)
                            val msg = if (manualSongsLocked) "Playlist sorting locked" else "Playlist reorder enabled"
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(
                            imageVector = if (manualSongsLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Toggle sort lock",
                            tint = if (manualSongsLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }
                }

                // Soft Sort Icon (⇅ Toggle)
                IconButton(
                    onClick = {
                        val nextOrder = when (sortOrder) {
                            "Default" -> "A-Z"
                            "A-Z" -> "Z-A"
                            "Z-A" -> "Manual"
                            else -> "Default"
                        }
                        sortOrder = nextOrder
                        viewModel.savePlaylistSortOrder(detailInfo.type, detailInfo.customPlaylistId, nextOrder)
                        Toast.makeText(context, "Sorting order: $nextOrder", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapVert,
                        contentDescription = "Sort playlist tracks",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                // Add Song Icon (available for custom and favorites playlists)
                IconButton(
                    onClick = {
                        if (detailInfo.type == "recently_added") {
                            Toast.makeText(context, "Recently Added is managed automatically", Toast.LENGTH_SHORT).show()
                        } else {
                            showAddSongsDialog = true
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add tracks",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // LISTEN TO ALL BUTTON ROW
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (sortedSongs.isNotEmpty()) {
                        viewModel.playSong(sortedSongs[0], sortedSongs)
                        onSelectSong(sortedSongs[0])
                    } else {
                        Toast.makeText(context, "Playlist is empty", Toast.LENGTH_SHORT).show()
                    }
                }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFFFF5722)), // Brand orange
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "Listen to All (${sortedSongs.size})",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        // SCROLLABLE SONGS LIST IN PLAYLIST
        if (sortedSongs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (isVideoTab) Icons.Default.Movie else Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "This playlist is empty.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 80.dp)
            ) {
                items(sortedSongs, key = { it.id }) { song ->
                    var isMenuExpanded by remember { mutableStateOf(false) }
                    val isDragging = activeDragId == song.id
                    val translationY = if (isDragging) dragOffsetY else 0f

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .offset { IntOffset(0, translationY.roundToInt()) }
                            .background(
                                if (isDragging) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                else Color.Transparent,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                viewModel.playSong(song, sortedSongs)
                                onSelectSong(song)
                            }
                            .padding(vertical = 8.dp, horizontal = if (isDragging) 24.dp else 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SongCover(
                            song = song,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentScale = ContentScale.Crop
                        )

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = null,
                                    tint = if (song.isFavorite) Color.Red else Color.LightGray,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = song.artist,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (sortOrder == "Manual" && !manualSongsLocked) {
                            // Drag Handle Icon
                            Icon(
                                imageVector = Icons.Default.DragHandle,
                                contentDescription = "Drag to reorder",
                                tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(40.dp)
                                    .padding(8.dp)
                                    .pointerInput(song.id) {
                                        detectDragGestures(
                                            onDragStart = {
                                                activeDragId = song.id
                                                dragOffsetY = 0f
                                            },
                                            onDragEnd = {
                                                activeDragId = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                activeDragId = null
                                                dragOffsetY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                if (activeDragId == song.id) {
                                                    dragOffsetY += dragAmount.y
                                                    val itemIndex = sortedSongs.indexOfFirst { it.id == song.id }
                                                    if (itemIndex != -1) {
                                                        if (dragOffsetY > thresholdPx && itemIndex < sortedSongs.lastIndex) {
                                                            val curOrder = currentOrderedIds.toMutableList()
                                                            val curIdx = curOrder.indexOf(song.id)
                                                            if (curIdx != -1 && curIdx < curOrder.lastIndex) {
                                                                val newList = curOrder.moveItem(curIdx, 1)
                                                                manualSongsOrder = newList
                                                                viewModel.savePlaylistManualOrder(detailInfo.type, detailInfo.customPlaylistId, newList)
                                                                dragOffsetY -= thresholdPx
                                                            }
                                                        } else if (dragOffsetY < -thresholdPx && itemIndex > 0) {
                                                            val curOrder = currentOrderedIds.toMutableList()
                                                            val curIdx = curOrder.indexOf(song.id)
                                                            if (curIdx != -1 && curIdx > 0) {
                                                                val newList = curOrder.moveItem(curIdx, -1)
                                                                manualSongsOrder = newList
                                                                viewModel.savePlaylistManualOrder(detailInfo.type, detailInfo.customPlaylistId, newList)
                                                                dragOffsetY += thresholdPx
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        )
                                    }
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                IconButton(
                                    modifier = Modifier.size(28.dp),
                                    onClick = {
                                        val curOrder = currentOrderedIds.toMutableList()
                                        val itemIndex = curOrder.indexOf(song.id)
                                        if (itemIndex != -1) {
                                            val newList = curOrder.moveItem(itemIndex, -1)
                                            manualSongsOrder = newList
                                            viewModel.savePlaylistManualOrder(detailInfo.type, detailInfo.customPlaylistId, newList)
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowUp,
                                        contentDescription = "Move Up",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    modifier = Modifier.size(28.dp),
                                    onClick = {
                                        val curOrder = currentOrderedIds.toMutableList()
                                        val itemIndex = curOrder.indexOf(song.id)
                                        if (itemIndex != -1) {
                                            val newList = curOrder.moveItem(itemIndex, 1)
                                            manualSongsOrder = newList
                                            viewModel.savePlaylistManualOrder(detailInfo.type, detailInfo.customPlaylistId, newList)
                                        }
                                    }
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

                        // Options Menu Trigger Icon on the Right
                        Box {
                            IconButton(onClick = { isMenuExpanded = true }) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = "Song options",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            DropdownMenu(
                                expanded = isMenuExpanded,
                                onDismissRequest = { isMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Play Now") },
                                    leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                                    onClick = {
                                        isMenuExpanded = false
                                        viewModel.playSong(song, sortedSongs)
                                        onSelectSong(song)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { 
                                        Text(
                                            if (song.isFavorite) "Unlike" else "Like"
                                        ) 
                                    },
                                    leadingIcon = { 
                                        Icon(
                                            if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, 
                                            contentDescription = null,
                                            tint = if (song.isFavorite) Color.Red else Color.Unspecified
                                        ) 
                                    },
                                    onClick = {
                                        isMenuExpanded = false
                                        viewModel.toggleFavorite(song)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to Top") },
                                    leadingIcon = { Icon(Icons.Default.ArrowUpward, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                    onClick = {
                                        isMenuExpanded = false
                                        if (manualSongsLocked) {
                                            Toast.makeText(context, "Playlist sorting is locked", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val curOrder = currentOrderedIds.toMutableList()
                                            val idx = curOrder.indexOf(song.id)
                                            if (idx != -1) {
                                                curOrder.removeAt(idx)
                                                curOrder.add(0, song.id)
                                                manualSongsOrder = curOrder
                                                viewModel.savePlaylistManualOrder(detailInfo.type, detailInfo.customPlaylistId, curOrder)
                                                if (sortOrder != "Manual") {
                                                    sortOrder = "Manual"
                                                    viewModel.savePlaylistSortOrder(detailInfo.type, detailInfo.customPlaylistId, "Manual")
                                                }
                                                Toast.makeText(context, "Moved to top", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to Bottom") },
                                    leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                    onClick = {
                                        isMenuExpanded = false
                                        if (manualSongsLocked) {
                                            Toast.makeText(context, "Playlist sorting is locked", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val curOrder = currentOrderedIds.toMutableList()
                                            val idx = curOrder.indexOf(song.id)
                                            if (idx != -1) {
                                                curOrder.removeAt(idx)
                                                curOrder.add(song.id)
                                                manualSongsOrder = curOrder
                                                viewModel.savePlaylistManualOrder(detailInfo.type, detailInfo.customPlaylistId, curOrder)
                                                if (sortOrder != "Manual") {
                                                    sortOrder = "Manual"
                                                    viewModel.savePlaylistSortOrder(detailInfo.type, detailInfo.customPlaylistId, "Manual")
                                                }
                                                Toast.makeText(context, "Moved to bottom", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                )
                                if (detailInfo.type == "custom") {
                                    DropdownMenuItem(
                                        text = { Text("Remove from Playlist") },
                                        leadingIcon = { Icon(Icons.Default.RemoveCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            isMenuExpanded = false
                                            viewModel.removeSongFromPlaylist(detailInfo.customPlaylistId ?: 0L, song.id)
                                            Toast.makeText(context, "Removed from playlist", Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // --- ADD SONGS DIALOG ---
    if (showAddSongsDialog) {
        val allSongsState by viewModel.allSongs.collectAsState()
        val availableSongs = allSongsState.filter { s ->
            s.isVideo == isVideoTab
        }.filter { s ->
            playlistSongs.none { it.id == s.id }
        }

        AlertDialog(
            onDismissRequest = { showAddSongsDialog = false },
            title = { Text("Add Songs") },
            text = {
                if (availableSongs.isEmpty()) {
                    Text("No more tracks available to add.")
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 400.dp)
                    ) {
                        items(availableSongs) { song ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (detailInfo.type == "favorites") {
                                            viewModel.toggleFavorite(song)
                                        } else if (detailInfo.type == "custom") {
                                            viewModel.addSongToPlaylist(detailInfo.customPlaylistId ?: 0L, song.id)
                                        }
                                        Toast.makeText(context, "Added track successfully!", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SongCover(
                                    song = song,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(song.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                    Text(song.artist, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(
                                    imageVector = Icons.Default.AddCircle,
                                    contentDescription = "Add track",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddSongsDialog = false }) {
                    Text("Done")
                }
            }
        )
    }
}

@Composable
fun PlaylistsTab(
    playlists: List<Playlist>,
    songs: List<Song>,
    isVideoTab: Boolean,
    viewModel: MusicViewModel,
    onCreatePlaylistClick: () -> Unit,
    onSelectSong: (Song) -> Unit,
    onLongPressSong: (Song) -> Unit = {},
    onPlaylistClick: (PlaylistDetailInfo) -> Unit
) {
    val context = LocalContext.current

    val recentlyAddedSongs = remember(songs, isVideoTab) {
        songs.filter { it.isVideo == isVideoTab && it.isPlayableOffline }
            .sortedByDescending { it.dateAdded }
    }

    val favoriteSongs = remember(songs, isVideoTab) {
        songs.filter { it.isVideo == isVideoTab && it.isFavorite }
    }

    Column(modifier = Modifier.fillMaxSize()) {
            Button(
                onClick = onCreatePlaylistClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Create Custom Playlist")
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)
            ) {
                // 1. Recently Added Playlist Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .clickable {
                                onPlaylistClick(PlaylistDetailInfo(
                                    name = "Recently Added",
                                    type = "recently_added"
                                ))
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.tertiaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Schedule,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text("Recently Added", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        Text("${recentlyAddedSongs.size} tracks", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }

                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Open playlist",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // 2. Favorites Playlist Card
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .clickable {
                                onPlaylistClick(PlaylistDetailInfo(
                                    name = "Favorite",
                                    type = "favorites"
                                ))
                            },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Default.Favorite,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Favorites", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        }
                                        Text("${favoriteSongs.size} tracks", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }

                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Open playlist",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Section Header: Custom Playlists
                if (playlists.isNotEmpty()) {
                    item {
                        Text(
                            text = "Custom Playlists",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp)
                        )
                    }

                    items(playlists) { playlist ->
                        val playlistSongsState = viewModel.getSongsForPlaylist(playlist.id).collectAsState(emptyList())
                        val playlistSongs = playlistSongsState.value

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .clickable {
                                    onPlaylistClick(PlaylistDetailInfo(
                                        name = playlist.name,
                                        type = "custom",
                                        customPlaylistId = playlist.id
                                    ))
                                },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.FeaturedPlayList, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(playlist.name, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                            Text("${playlistSongs.size} tracks", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { viewModel.deletePlaylist(playlist) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                                        }
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = "Open playlist",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    item {
                        Spacer(modifier = Modifier.height(16.dp))
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Created By: Haris Jamal",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }
        }
}

@Composable
fun LibraryEmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = message,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

private fun getSongFolderName(song: com.example.data.model.Song): String {
    if (!song.isLocal) return "Online / Streams"
    
    val uriStr = song.localUri ?: song.url
    try {
        val uri = android.net.Uri.parse(uriStr)
        if (uri.scheme == "content" && uri.authority?.contains("documents") == true) {
            val docId = android.provider.DocumentsContract.getDocumentId(uri)
            val pathParts = docId.split("/")
            if (pathParts.size > 1) {
                val folder = pathParts[pathParts.size - 2]
                if (folder.contains(":")) {
                    return folder.substringAfterLast(":")
                }
                return folder
            } else {
                val lastPart = docId.substringBeforeLast(":")
                if (lastPart.contains("/")) {
                    return lastPart.substringAfterLast("/")
                }
                return if (lastPart.isNotBlank()) lastPart else "Imported Folder"
            }
        } else if (uri.scheme == "file" || uriStr.startsWith("/")) {
            val path = uri.path ?: uriStr
            val file = java.io.File(path)
            val parentName = file.parentFile?.name
            if (!parentName.isNullOrBlank()) {
                return parentName
            }
        }
    } catch (e: Exception) {
        // ignores Exception
    }
    
    try {
        val decoded = java.net.URLDecoder.decode(uriStr, "UTF-8")
        if (decoded.contains("/")) {
            val parts = decoded.split("/")
            if (parts.size >= 2) {
                val parentSegment = parts[parts.size - 2]
                if (parentSegment.contains(":")) {
                    return parentSegment.substringAfterLast(":")
                }
                return parentSegment
            }
        }
    } catch (e: Exception) {
        // ignores Exception
    }
    
    return "Imported Folder"
}
