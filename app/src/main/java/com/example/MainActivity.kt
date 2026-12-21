package com.example

import android.os.Bundle
import android.os.Build
import android.Manifest
import androidx.core.app.ActivityCompat
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FeaturedPlayList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.Song
import com.example.ui.components.MiniPlayer
import com.example.ui.components.SongCover
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.MusicViewModel
import com.example.ui.viewmodel.MusicViewModelFactory

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class SheetScreen {
    MAIN_MENU,
    SELECT_PLAYLIST,
    CREATE_PLAYLIST
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }

        setContent {
            val context = LocalContext.current
            val musicViewModel: MusicViewModel = viewModel(
                factory = MusicViewModelFactory(context.applicationContext)
            )

            val themeMode by musicViewModel.themeMode.collectAsState()
            val useDarkTheme = when (themeMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }

            MyApplicationTheme(darkTheme = useDarkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainContent(viewModel = musicViewModel)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainContent(viewModel: MusicViewModel) {
    val currentSong by viewModel.currentSong.collectAsState()
    var selectedMainTab by remember { mutableIntStateOf(0) }
    var isPlayerMaximized by remember { mutableStateOf(false) }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var longPressedSongForMenu by remember { mutableStateOf<Song?>(null) }
    var sheetScreen by remember { mutableStateOf(SheetScreen.MAIN_MENU) }
    var newPlaylistName by remember { mutableStateOf("") }
    var newPlaylistDesc by remember { mutableStateOf("") }
    var showDuplicateConfirmDialog by remember { mutableStateOf(false) }
    var pendingPlaylistForAdd by remember { mutableStateOf<com.example.data.model.Playlist?>(null) }

    var showSearchSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }

    val navBarTabs = listOf(
        Pair("Audio", Icons.Default.MusicNote),
        Pair("Video", Icons.Default.Movie),
        Pair("All Files", Icons.Default.Folder)
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                if (!isLandscape) {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = when (selectedMainTab) {
                                    0 -> "Music"
                                    1 -> "Video"
                                    else -> "All Files"
                                },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp,
                                letterSpacing = 0.5.sp
                            )
                        },
                        actions = {
                            IconButton(onClick = { showSearchSheet = true }) {
                                Icon(Icons.Default.Search, contentDescription = "Search", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { showSettingsSheet = true }) {
                                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            titleContentColor = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            },
            bottomBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Floating Mini Player (if a track is loaded/playing)
                    if (currentSong != null) {
                        MiniPlayer(
                            viewModel = viewModel,
                            onMaximizeClick = { isPlayerMaximized = true }
                        )
                    }

                    // Standard Material 3 Navigation Bar styled with Cute Crimson & Noir theme
                    // Only show bottom navigation buttons if not in landscape mode
                    if (!isLandscape) {
                        NavigationBar(
                            windowInsets = WindowInsets.navigationBars,
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 8.dp,
                            modifier = Modifier
                                .testTag("main_navigation_bar")
                                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                        ) {
                            navBarTabs.forEachIndexed { index, pair ->
                                NavigationBarItem(
                                    selected = selectedMainTab == index,
                                    onClick = { selectedMainTab = index },
                                    icon = { Icon(pair.second, contentDescription = pair.first) },
                                    label = { 
                                        Text(
                                            text = pair.first,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.5.sp
                                            )
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                    ),
                                    modifier = Modifier.testTag("nav_item_${pair.first.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (selectedMainTab) {
                    0 -> LibraryScreen(
                        viewModel = viewModel,
                        isVideoTab = false,
                        onSelectSong = { isPlayerMaximized = true },
                        onLongPressSong = { song ->
                            sheetScreen = SheetScreen.MAIN_MENU
                            longPressedSongForMenu = song
                        }
                    )
                    1 -> LibraryScreen(
                        viewModel = viewModel,
                        isVideoTab = true,
                        onSelectSong = { isPlayerMaximized = true },
                        onLongPressSong = { song ->
                            sheetScreen = SheetScreen.MAIN_MENU
                            longPressedSongForMenu = song
                        }
                    )
                    2 -> AllFilesScreen(
                        musicViewModel = viewModel
                    )
                }
            }
        }

        if (isPlayerMaximized && currentSong != null) {
            BackHandler(enabled = true) {
                isPlayerMaximized = false
            }
            // Render Full Player fullscreen overlay
            PlayerScreen(
                viewModel = viewModel,
                onMinimizeClick = { isPlayerMaximized = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    // --- Modern Fullscreen Overlays for Search and Settings ---
    if (showSearchSheet) {
        BackHandler(enabled = true) {
            showSearchSheet = false
        }
        Dialog(
            onDismissRequest = { showSearchSheet = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showSearchSheet = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Text("Search Hub", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    val isVideoSearch = when (selectedMainTab) {
                        0 -> false
                        1 -> true
                        else -> null
                    }
                    SearchScreen(
                        viewModel = viewModel,
                        onSelectSong = { isPlayerMaximized = true },
                        onLongPressSong = { song ->
                            sheetScreen = SheetScreen.MAIN_MENU
                            longPressedSongForMenu = song
                        },
                        isVideoSearch = isVideoSearch,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (showSettingsSheet) {
        BackHandler(enabled = true) {
            showSettingsSheet = false
        }
        Dialog(
            onDismissRequest = { showSettingsSheet = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showSettingsSheet = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Text("Preferences", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    SettingsScreen(
                        viewModel = viewModel,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    // --- Song contextual actions Bottom Sheet ---
    if (longPressedSongForMenu != null) {
        val songForMenu = longPressedSongForMenu!!
        ModalBottomSheet(
            onDismissRequest = {
                longPressedSongForMenu = null
                sheetScreen = SheetScreen.MAIN_MENU
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp,
            dragHandle = { BottomSheetDefaults.DragHandle() }
        ) {
            AnimatedContent(
                targetState = sheetScreen,
                transitionSpec = {
                    fadeIn().togetherWith(fadeOut())
                },
                label = "context_menu_screen_switching"
            ) { screen ->
                when (screen) {
                    SheetScreen.MAIN_MENU -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .navigationBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Song Header Card
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SongCover(
                                        song = songForMenu,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.secondaryContainer),
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                    )
                                    Spacer(modifier = Modifier.width(16.dp))
                                    Column {
                                        Text(
                                            text = songForMenu.title,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${songForMenu.artist} • ${songForMenu.album}",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f))

                            // Interactive Options
                            ListItem(
                                headlineContent = { 
                                    Text(
                                        text = if (songForMenu.isFavorite) "Remove from Favorites" else "Mark as Favorite",
                                        fontWeight = FontWeight.Medium
                                    ) 
                                },
                                leadingContent = { 
                                    Icon(
                                        imageVector = if (songForMenu.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        contentDescription = "Favorite action icon",
                                        tint = if (songForMenu.isFavorite) Color.Red else MaterialTheme.colorScheme.primary
                                    ) 
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.toggleFavorite(songForMenu)
                                        Toast.makeText(
                                            context, 
                                            if (songForMenu.isFavorite) "Removed from Favorites" else "Marked as Favorite", 
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        longPressedSongForMenu = null
                                    }
                            )

                            ListItem(
                                headlineContent = { Text("Delete Track", fontWeight = FontWeight.Medium) },
                                leadingContent = { 
                                    Icon(
                                        imageVector = Icons.Default.Delete, 
                                        contentDescription = "Delete track icon",
                                        tint = MaterialTheme.colorScheme.error
                                    ) 
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.deleteTrack(songForMenu)
                                        Toast.makeText(context, "Track deleted successfully", Toast.LENGTH_SHORT).show()
                                        longPressedSongForMenu = null
                                    }
                            )
                        }
                    }

                    SheetScreen.SELECT_PLAYLIST -> {
                        val playlists by viewModel.playlists.collectAsState()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .navigationBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { sheetScreen = SheetScreen.MAIN_MENU }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                }
                                Text(
                                    text = "Add to Playlist",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f))

                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 280.dp)
                            ) {
                                // Create New Playlist item
                                item {
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                newPlaylistName = ""
                                                newPlaylistDesc = ""
                                                sheetScreen = SheetScreen.CREATE_PLAYLIST
                                            },
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Add,
                                                contentDescription = "Plus icon",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = "Create New Playlist",
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }

                                if (playlists.isEmpty()) {
                                    item {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(24.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "Created By: Haris Jamal",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                } else {
                                    items(playlists) { playlist ->
                                        Card(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    coroutineScope.launch {
                                                        val songsInPlaylist = viewModel.getSongsForPlaylist(playlist.id).first()
                                                        val alreadyExists = songsInPlaylist.any { it.id == songForMenu.id }
                                                        if (alreadyExists) {
                                                            pendingPlaylistForAdd = playlist
                                                            showDuplicateConfirmDialog = true
                                                        } else {
                                                            viewModel.addSongToPlaylist(playlist.id, songForMenu.id)
                                                            Toast.makeText(context, "Added to playlist ${playlist.name}", Toast.LENGTH_SHORT).show()
                                                            longPressedSongForMenu = null
                                                        }
                                                    }
                                                },
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(14.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.FeaturedPlayList,
                                                    contentDescription = "Playlist representation",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Text(
                                                    text = playlist.name,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SheetScreen.CREATE_PLAYLIST -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .navigationBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { sheetScreen = SheetScreen.SELECT_PLAYLIST }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                }
                                Text(
                                    text = "Create Playlist",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.1f))

                            OutlinedTextField(
                                value = newPlaylistName,
                                onValueChange = { newPlaylistName = it },
                                label = { Text("Playlist Name") },
                                placeholder = { Text("e.g. My Favorites / Rain Beats") },
                                prefix = { Box(modifier = Modifier.padding(end = 4.dp)) { Icon(Icons.Default.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(16.dp)) } },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )

                            OutlinedTextField(
                                value = newPlaylistDesc,
                                onValueChange = { newPlaylistDesc = it },
                                label = { Text("Description (Optional)") },
                                placeholder = { Text("Brief playlist details...") },
                                prefix = { Box(modifier = Modifier.padding(end = 4.dp)) { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp)) } },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )

                            Button(
                                onClick = {
                                    if (newPlaylistName.isNotBlank()) {
                                        viewModel.createPlaylistAndAddSong(
                                            newPlaylistName.trim(),
                                            if (newPlaylistDesc.isNotBlank()) newPlaylistDesc.trim() else null,
                                            songForMenu.id
                                        )
                                        Toast.makeText(context, "Playlist created & song added!", Toast.LENGTH_SHORT).show()
                                        longPressedSongForMenu = null
                                    } else {
                                        Toast.makeText(context, "Name cannot be empty!", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Create & Add Song")
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Duplicate prevention override dialog ---
    if (showDuplicateConfirmDialog && pendingPlaylistForAdd != null) {
        val p = pendingPlaylistForAdd!!
        val songForMenu = longPressedSongForMenu!!
        AlertDialog(
            onDismissRequest = {
                showDuplicateConfirmDialog = false
                pendingPlaylistForAdd = null
            },
            title = { Text("Song already exists") },
            text = { Text("The song \"${songForMenu.title}\" is already present inside playlist \"${p.name}\". Do you want to add it again?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.addSongToPlaylist(p.id, songForMenu.id)
                        Toast.makeText(context, "Added anyway to ${p.name}", Toast.LENGTH_SHORT).show()
                        showDuplicateConfirmDialog = false
                        pendingPlaylistForAdd = null
                        longPressedSongForMenu = null
                    }
                ) {
                    Text("Add anyway")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDuplicateConfirmDialog = false
                        pendingPlaylistForAdd = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}
