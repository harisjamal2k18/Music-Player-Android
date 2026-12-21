package com.example.ui.screens

import android.os.Build
import android.app.Activity
import android.content.pm.ActivityInfo
import android.util.Log
import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.util.LruCache
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import coil.compose.AsyncImage
import com.example.ui.components.SongCover
import com.example.data.model.Song
import com.example.data.player.RepeatState
import com.example.ui.viewmodel.MusicViewModel
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    viewModel: MusicViewModel,
    onMinimizeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentSong by viewModel.currentSong.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val currentPosition by viewModel.currentPosition.collectAsState()
    val duration by viewModel.duration.collectAsState()
    val isShuffleEnabled by viewModel.isShuffleEnabled.collectAsState()
    val repeatState by viewModel.repeatState.collectAsState()
    val sleepTimeRemaining by viewModel.sleepTimeRemaining.collectAsState()

    // EQ bindings
    val eqEnabled by viewModel.eqEnabled.collectAsState()
    val eqBandsValues by viewModel.eqBandsValues.collectAsState()
    val eqBandsNames by viewModel.eqBandsNames.collectAsState()
    val eqMinMaxRange by viewModel.eqMinMaxRange.collectAsState()

    val playQueue by viewModel.playQueue.collectAsState()
    val allSongs by viewModel.allSongs.collectAsState()

    var showEqSettings by remember { mutableStateOf(false) }
    var showSleepTimerSettings by remember { mutableStateOf(false) }
    var showSongDetails by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    if (currentSong == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Select a track to start playing",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val song = currentSong!!

    val upcomingVideos = remember(song, playQueue, allSongs) {
        val qVideos = playQueue.filter { it.isVideo }
        if (qVideos.isNotEmpty()) {
            qVideos
        } else {
            allSongs.filter { it.isVideo }
        }
    }

    DisposableEffect(song.id, song.isVideo) {
        val activity = context as? Activity
        if (activity != null && song.isVideo) {
            val originalOrientation = activity.requestedOrientation
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            onDispose {
                activity.requestedOrientation = originalOrientation
            }
        } else {
            onDispose {}
        }
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    DisposableEffect(song.id, song.isVideo, isLandscape) {
        val activity = context as? Activity
        if (activity != null && song.isVideo && isLandscape) {
            val window = activity.window
            val windowInsetsController = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            
            // Configure to hide both status bars and navigation bars (immersive full screen)
            windowInsetsController.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            windowInsetsController.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            
            onDispose {
                // Restore system bars
                windowInsetsController.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        } else {
            onDispose {}
        }
    }

    // Video player custom controls states
    var resizeMode by remember { mutableStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var isLocked by remember { mutableStateOf(false) }
    var showCc by remember { mutableStateOf(true) }

    if (song.isVideo && isLandscape) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = com.example.data.player.PlayerManager.getInstance(ctx).getExoPlayer()
                        useController = false
                    }
                },
                update = { view ->
                    view.resizeMode = resizeMode
                },
                modifier = Modifier.fillMaxSize()
            )
            VideoControlsOverlay(
                viewModel = viewModel,
                song = song,
                onMinimizeClick = onMinimizeClick,
                showBackButton = true,
                resizeMode = resizeMode,
                onResizeModeChange = { resizeMode = it },
                onShowEqClick = { showEqSettings = true },
                onShowSleepTimerClick = { showSleepTimerSettings = true },
                onShowDetailsClick = { showSongDetails = true },
                onDeleteClick = { showDeleteConfirmation = true },
                isLocked = isLocked,
                onLockedChange = { isLocked = it },
                showCc = showCc,
                onCcChange = { showCc = it },
                upcomingVideos = upcomingVideos,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else if (song.isVideo && !isLandscape) {
        val isMuted by viewModel.isMuted.collectAsState()
        val playbackSpeed by viewModel.playbackSpeed.collectAsState()

        val portraitListState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(song.id, upcomingVideos) {
            val index = upcomingVideos.indexOfFirst { it.id == song.id }
            if (index >= 0) {
                portraitListState.scrollToItem(index)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Top Row: Back, Title, CC button, Options (⋮)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onMinimizeClick) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Minimize player",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text(
                            text = song.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artist,
                            color = Color.White.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(onClick = { showCc = !showCc }) {
                        Icon(
                            imageVector = if (showCc) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionDisabled,
                            contentDescription = "Toggle Subtitles",
                            tint = if (showCc) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    var expandedMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { expandedMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More Options",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = expandedMenu,
                            onDismissRequest = { expandedMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("File Details / Info") },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                onClick = {
                                    expandedMenu = false
                                    showSongDetails = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    expandedMenu = false
                                    showDeleteConfirmation = true
                                }
                            )
                        }
                    }
                }

                // Video Rendering Area (Widescreen, not bounded, allows ZOOM resizing!)
                Box(
                    modifier = Modifier
                        .weight(1.5f)
                        .fillMaxWidth()
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = com.example.data.player.PlayerManager.getInstance(ctx).getExoPlayer()
                                useController = false
                            }
                        },
                        update = { view ->
                            view.resizeMode = resizeMode
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    VideoControlsOverlay(
                        viewModel = viewModel,
                        song = song,
                        onMinimizeClick = onMinimizeClick,
                        showBackButton = false,
                        resizeMode = resizeMode,
                        onResizeModeChange = { resizeMode = it },
                        onShowEqClick = { showEqSettings = true },
                        isLocked = isLocked,
                        onLockedChange = { isLocked = it },
                        showCc = showCc,
                        onCcChange = { showCc = it },
                        upcomingVideos = upcomingVideos,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Horizontal list of the 7 features
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Feature 1: Lock Controls
                    IconButton(
                        onClick = { isLocked = !isLocked },
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.White.copy(alpha = 0.1f), CircleShape)
                    ) {
                        Icon(
                            imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "Lock controls",
                            tint = if (isLocked) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Feature 2: Mute
                    IconButton(
                        onClick = { viewModel.toggleMute() },
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.White.copy(alpha = 0.1f), CircleShape)
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = "Mute",
                            tint = if (isMuted) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Feature 3: Picture-in-Picture
                    IconButton(
                        onClick = {
                            val activity = context as? Activity
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
                                try {
                                    val params = android.app.PictureInPictureParams.Builder().build()
                                    activity.enterPictureInPictureMode(params)
                                } catch (e: Exception) {
                                    Log.e("PlayerScreen", "Error entering PiP mode", e)
                                }
                            }
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.White.copy(alpha = 0.1f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureInPicture,
                            contentDescription = "Picture-in-Picture",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Feature 4: Aspect Ratio / Resize mode toggle
                    IconButton(
                        onClick = {
                            resizeMode = when (resizeMode) {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.White.copy(alpha = 0.1f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AspectRatio,
                            contentDescription = "Fit Mode",
                            tint = if (resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Feature 5: Playback Speed (1X Badge)
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.1f))
                            .clickable {
                                val nextSpeed = when (playbackSpeed) {
                                    0.5f -> 1.0f
                                    1.0f -> 1.25f
                                    1.25f -> 1.5f
                                    1.5f -> 2.0f
                                    else -> 0.5f
                                }
                                viewModel.setPlaybackSpeed(nextSpeed)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${if (playbackSpeed == 1.0f) "1" else playbackSpeed}X",
                            color = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        )
                    }

                    // Feature 6: Headphones / Sound Equalizer
                    IconButton(
                        onClick = { showEqSettings = true },
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.White.copy(alpha = 0.1f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = "Equalizer",
                            tint = if (eqEnabled) MaterialTheme.colorScheme.primary else Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Feature 7: Rotation lock / Screen orientation switch
                    IconButton(
                        onClick = {
                            val activity = context as? Activity
                            if (activity != null) {
                                if (isLandscape) {
                                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                } else {
                                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                }
                            }
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.White.copy(alpha = 0.1f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ScreenRotation,
                            contentDescription = "Rotate Screen",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // SeekBar & Timeline block
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 6.dp)
                ) {
                    val progressFraction = if (duration > 0) currentPosition.toFloat() / duration else 0f
                    var sliderPosition by remember { mutableStateOf(0f) }
                    var isUserDragging by remember { mutableStateOf(false) }

                    Slider(
                        value = if (isUserDragging) sliderPosition else progressFraction,
                        onValueChange = {
                            isUserDragging = true
                            sliderPosition = it
                        },
                        onValueChangeFinished = {
                            viewModel.seekToFraction(sliderPosition)
                            isUserDragging = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatTimestamp(currentPosition),
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = formatTimestamp(duration),
                            color = Color.White.copy(alpha = 0.8f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                // Filmstrip preview cards of UPCOMING VIDEOS
                if (upcomingVideos.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    ) {
                        Text(
                            text = "UPCOMING VIDEOS",
                            color = Color.White.copy(alpha = 0.5f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 24.dp, bottom = 8.dp)
                        )

                        androidx.compose.foundation.lazy.LazyRow(
                            state = portraitListState,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(upcomingVideos) { upcomingSong ->
                                val isCurrent = upcomingSong.id == song.id
                                Box(
                                     modifier = Modifier
                                        .width(110.dp)
                                        .height(65.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.05f))
                                        .border(
                                             width = if (isCurrent) 2.dp else 1.dp,
                                             color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f),
                                             shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable {
                                            viewModel.playSong(upcomingSong, playQueue)
                                        }
                                ) {
                                    VideoSongThumbnail(
                                        song = upcomingSong,
                                        modifier = Modifier.fillMaxSize()
                                    )

                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        Color.Transparent,
                                                        Color.Black.copy(alpha = 0.7f)
                                                    )
                                                )
                                            )
                                    ) {
                                        Text(
                                            text = upcomingSong.title,
                                            color = Color.White,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .padding(start = 6.dp, bottom = 4.dp, end = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("player_screen_root")
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // --- Top bar controls ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onMinimizeClick) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Minimize player",
                        modifier = Modifier.size(32.dp)
                    )
                }

                Text(
                    text = if (song.isVideo) "VIDEO STREAM" else "NOW PLAYING",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showSleepTimerSettings = true }) {
                        Icon(
                            imageVector = Icons.Default.Snooze,
                            contentDescription = "Sleep timer settings",
                            tint = if (sleepTimeRemaining > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    var expandedAudioMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { expandedAudioMenu = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "More Options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        DropdownMenu(
                            expanded = expandedAudioMenu,
                            onDismissRequest = { expandedAudioMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("File Details / Info") },
                                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                onClick = {
                                    expandedAudioMenu = false
                                    showSongDetails = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    expandedAudioMenu = false
                                    showDeleteConfirmation = true
                                }
                            )
                        }
                    }
                }
            }

            // --- Primary viewport (Album Art vs Live Video player) ---
            Box(
                modifier = Modifier
                    .weight(1.3f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (song.isVideo) {
                    // Video Viewport using Media3 PlayerView bindings
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(12.dp)),
                        colors = CardDefaults.cardColors(containerColor = Color.Black)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        // Retrieve player from singleton PlayerManager
                                        player = com.example.data.player.PlayerManager.getInstance(ctx).getExoPlayer()
                                        useController = false
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                            VideoControlsOverlay(
                                viewModel = viewModel,
                                song = song,
                                onMinimizeClick = {},
                                showBackButton = false,
                                upcomingVideos = upcomingVideos,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                } else {
                    // Audio Album Art
                    Card(
                        elevation = CardDefaults.cardElevation(defaultElevation = 16.dp),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .fillMaxHeight(0.85f)
                            .aspectRatio(1f)
                    ) {
                        SongCover(
                            song = song,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
            }

            // --- Metadata block (Title, Artist, Album, Actions) ---
            Column(
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${song.artist} • ${song.album}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Heart favorite toggler
                        IconButton(onClick = { viewModel.toggleFavorite(song) }) {
                            Icon(
                                imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = if (song.isFavorite) "Remove from Favorites" else "Add to Favorites",
                                tint = if (song.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        // Additional action widgets (Equalizer launcher)
                        IconButton(onClick = { showEqSettings = true }) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Equalizer",
                                tint = if (eqEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    // Sleep active notification countdown
                    if (sleepTimeRemaining > 0) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = String.format(
                                Locale.ROOT,
                                "Sleep timer active: %02d:%02d left",
                                TimeUnit.MILLISECONDS.toMinutes(sleepTimeRemaining),
                                TimeUnit.MILLISECONDS.toSeconds(sleepTimeRemaining) % 60
                            ),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // --- Slider progress controls ---
                Column(modifier = Modifier.fillMaxWidth()) {
                    val progressFraction = if (duration > 0) currentPosition.toFloat() / duration else 0f
                    var sliderPosition by remember { mutableStateOf(0f) }
                    var isUserDragging by remember { mutableStateOf(false) }

                    Slider(
                        value = if (isUserDragging) sliderPosition else progressFraction,
                        onValueChange = {
                            isUserDragging = true
                            sliderPosition = it
                        },
                        onValueChangeFinished = {
                            viewModel.seekToFraction(sliderPosition)
                            isUserDragging = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatTimestamp(currentPosition),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatTimestamp(duration),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // --- Action buttons (Shuffle, Prev, Rewind 10s, Play/Pause, Forward 10s, Next, Repeat) ---
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.toggleShuffle()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "Shuffle",
                            tint = if (isShuffleEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.playPrevious()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous Track",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    // Backward 10s Button
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.seekBackward()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastRewind,
                            contentDescription = "Rewind 10 Seconds",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.togglePlayPause()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    // Forward 10s Button
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.seekForward()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FastForward,
                            contentDescription = "Forward 10 Seconds",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.playNext()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next Track",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.cycleRepeatState()
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        val color = if (repeatState != RepeatState.OFF) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        val icon = when (repeatState) {
                            RepeatState.ONE -> Icons.Default.RepeatOne
                            else -> Icons.Default.Repeat
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = "Repeat",
                            tint = color,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

    // --- Equalizer Tuning panel (BottomSheet/Dialog hybrid) ---
    if (showEqSettings) {
        AlertDialog(
            onDismissRequest = { showEqSettings = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Equalizer Settings", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    }
                    Switch(
                        checked = eqEnabled,
                        onCheckedChange = { viewModel.toggleEqualizer(it) }
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (eqBandsNames.isEmpty()) {
                        Text(
                            text = "Hardware equalizer not available on this stream audio configuration.",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        AnimatedVisibility(visible = eqEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                eqBandsNames.forEachIndexed { index, centerFrequency ->
                                    val dbLevel = eqBandsValues[index] ?: 0
                                    val (minLevel, maxLevel) = eqMinMaxRange

                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = if (centerFrequency >= 1000) "${centerFrequency / 1000f} kHz" else "$centerFrequency Hz",
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp
                                            )
                                            Text(
                                                text = "${dbLevel / 100} dB",
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Slider(
                                            value = dbLevel.toFloat(),
                                            onValueChange = {
                                                viewModel.setEqualizerBandValue(index, it.toInt().toShort())
                                            },
                                            valueRange = minLevel.toFloat()..maxLevel.toFloat(),
                                            colors = SliderDefaults.colors(
                                                thumbColor = MaterialTheme.colorScheme.primary,
                                                activeTrackColor = MaterialTheme.colorScheme.primary
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(visible = !eqEnabled) {
                            Text(
                                text = "Switch the header control to ON to fine tune acoustic bands (Bass, Treble, Vocal filters).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showEqSettings = false }) {
                    Text("Done")
                }
            }
        )
    }

    // --- Sleep Timer Settings dropdown list ---
    if (showSleepTimerSettings) {
        val timerOptions = listOf(
            Pair("Off", 0),
            Pair("5 Minutes", 5),
            Pair("15 Minutes", 15),
            Pair("30 Minutes", 30),
            Pair("60 Minutes", 60)
        )

        AlertDialog(
            onDismissRequest = { showSleepTimerSettings = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Snooze, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("Sleep Timer", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "App will automatically pause audio streaming when the timer expires.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )

                    timerOptions.forEach { pair ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setSleepTimer(pair.second)
                                    showSleepTimerSettings = false
                                },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(pair.first, fontWeight = FontWeight.SemiBold)
                                if (sleepTimeRemaining > 0 && pair.second > 0) {
                                    // Highlight if matches roughly
                                    val approxMin = (sleepTimeRemaining / 60000L).toInt()
                                    if (approxMin <= pair.second && approxMin > pair.second - 5) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = "Active", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    // --- File Details / Info Dialog ---
    if (showSongDetails) {
        AlertDialog(
            onDismissRequest = { showSongDetails = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("File Details / Info", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val durationMin = TimeUnit.MILLISECONDS.toMinutes(song.duration)
                    val durationSec = TimeUnit.MILLISECONDS.toSeconds(song.duration) - TimeUnit.MINUTES.toSeconds(durationMin)
                    val durationFormatted = String.format(Locale.getDefault(), "%02d:%02d", durationMin, durationSec)

                    val localFile = song.localUri?.let { File(it) }
                    val fileExists = localFile?.exists() == true
                    val fileSizeFormatted = if (fileExists) {
                        val bytes = localFile.length()
                        when {
                            bytes >= 1024 * 1024 * 1024 -> String.format(Locale.getDefault(), "%.2f GB", bytes / (1024.0 * 1024 * 1024))
                            bytes >= 1024 * 1024 -> String.format(Locale.getDefault(), "%.2f MB", bytes / (1024.0 * 1024))
                            bytes >= 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
                            else -> "$bytes B"
                        }
                    } else null

                    val fileExtension = localFile?.extension?.uppercase()?.ifEmpty { null }
                        ?: (if (song.isVideo) "MP4" else "MP3")

                    val formattedDate = remember(song.dateAdded) {
                        try {
                            val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
                            sdf.format(Date(if (fileExists) localFile!!.lastModified() else song.dateAdded))
                        } catch (e: Exception) {
                            null
                        }
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(text = "Title", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(text = song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = "Artist", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(text = song.artist.ifEmpty { "Unknown Artist" }, style = MaterialTheme.typography.bodyMedium)

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = "Album", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(text = song.album.ifEmpty { "Unknown Album" }, style = MaterialTheme.typography.bodyMedium)

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = "Duration", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(text = durationFormatted, style = MaterialTheme.typography.bodyMedium)

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = "Format / Media Type", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(text = "${if (song.isVideo) "Video" else "Audio"} ($fileExtension)", style = MaterialTheme.typography.bodyMedium)

                            if (fileSizeFormatted != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(text = "File Size", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(text = fileSizeFormatted, style = MaterialTheme.typography.bodyMedium)
                            }

                            if (formattedDate != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(text = "Date", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(text = formattedDate, style = MaterialTheme.typography.bodyMedium)
                            }

                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = "Source", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = when {
                                    song.isLocal -> "Local Device Storage"
                                    song.isDownloaded -> "Downloaded Media"
                                    else -> "Online Stream"
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )

                            if (song.localUri != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(text = "File Path", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(text = song.localUri, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSongDetails = false }) {
                    Text("Close")
                }
            }
        )
    }

    // --- Delete File Confirmation Dialog ---
    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            icon = {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text("Delete File?", fontWeight = FontWeight.Bold)
            },
            text = {
                Text("Are you sure you want to permanently delete \"${song.title}\"? This action cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirmation = false
                        val currentQueue = playQueue
                        val wasCurrent = currentSong?.id == song.id
                        val remainingInQueue = currentQueue.filter { it.id != song.id }
                        if (wasCurrent) {
                            if (remainingInQueue.isNotEmpty()) {
                                viewModel.playNext()
                            } else {
                                viewModel.pause()
                                onMinimizeClick()
                            }
                        }
                        viewModel.deleteTrack(song)
                        android.widget.Toast.makeText(context, "Deleted \"${song.title}\"", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.onError)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun VideoControlsOverlay(
    viewModel: MusicViewModel,
    song: Song,
    onMinimizeClick: () -> Unit,
    showBackButton: Boolean,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    onResizeModeChange: (Int) -> Unit = {},
    onShowEqClick: () -> Unit = {},
    onShowSleepTimerClick: () -> Unit = {},
    onShowDetailsClick: () -> Unit = {},
    onDeleteClick: () -> Unit = {},
    isLocked: Boolean = false,
    onLockedChange: (Boolean) -> Unit = {},
    showCc: Boolean = true,
    onCcChange: (Boolean) -> Unit = {},
    upcomingVideos: List<Song> = emptyList(),
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    val isPlaying by viewModel.isPlaying.collectAsState()
    val currentPosition by viewModel.currentPosition.collectAsState()
    val duration by viewModel.duration.collectAsState()
    val isMuted by viewModel.isMuted.collectAsState()
    val playbackSpeed by viewModel.playbackSpeed.collectAsState()
    val eqEnabled by viewModel.eqEnabled.collectAsState()

    val playQueue by viewModel.playQueue.collectAsState()
    val allSongs by viewModel.allSongs.collectAsState()

    val displayUpcoming = remember(song, playQueue, allSongs, upcomingVideos) {
        if (upcomingVideos.isNotEmpty()) {
            upcomingVideos
        } else {
            val currentId = song.id
            val qVideos = playQueue.filter { it.isVideo }
            val indexInQueue = qVideos.indexOfFirst { it.id == currentId }
            val restOfQueue = if (indexInQueue != -1) {
                qVideos.subList(indexInQueue + 1, qVideos.size)
            } else {
                emptyList()
            }

            if (restOfQueue.isNotEmpty()) {
                restOfQueue
            } else {
                val folderVideos = allSongs.filter { it.isVideo }
                val indexInFolder = folderVideos.indexOfFirst { it.id == currentId }
                if (indexInFolder != -1 && indexInFolder + 1 < folderVideos.size) {
                    folderVideos.subList(indexInFolder + 1, folderVideos.size)
                } else {
                    folderVideos.filter { it.id != currentId }
                }
            }
        }
    }

    val landscapeListState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(song.id, displayUpcoming) {
        val index = displayUpcoming.indexOfFirst { it.id == song.id }
        if (index >= 0) {
            landscapeListState.scrollToItem(index)
        }
    }

    var showControls by remember { mutableStateOf(true) }
    var showFilmstripInLandscape by remember { mutableStateOf(false) }
    var isFilmstripSwipe by remember { mutableStateOf(false) }
    var isDragIgnored by remember { mutableStateOf(false) }

    // Auto-hide controls timer (Disabled as per user request to only disappear on screen tap)
    LaunchedEffect(showControls, isPlaying, isLocked) {
        // Disabled: do not auto-hide controls/thumbnails automatically anymore
    }

    // Lock Screen Overlay takes precedence
    if (isLocked) {
        var showLockedHint by remember { mutableStateOf(true) }
        LaunchedEffect(showLockedHint) {
            if (showLockedHint) {
                kotlinx.coroutines.delay(3000)
                showLockedHint = false
            }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .clickable { showLockedHint = !showLockedHint },
            contentAlignment = Alignment.Center
        ) {
            AnimatedVisibility(
                visible = showLockedHint,
                enter = androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.4f)),
                    contentAlignment = Alignment.Center
                ) {
                    Button(
                        onClick = { onLockedChange(false) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Unlock screen",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unlock Controls", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        return
    }

    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) }

    var hudType by remember { mutableStateOf<String?>(null) }
    var hudMessage by remember { mutableStateOf<String?>(null) }
    var hudIcon by remember { mutableStateOf<androidx.compose.ui.graphics.vector.ImageVector?>(null) }
    var hudValue by remember { mutableStateOf<Float?>(null) }
    var isLeftDrag by remember { mutableStateOf(false) }
    var startValue by remember { mutableStateOf(0f) }

    // Auto-hide HUD timer
    LaunchedEffect(hudMessage, hudValue) {
        if (hudMessage != null) {
            kotlinx.coroutines.delay(1500)
            hudMessage = null
            hudIcon = null
            hudValue = null
            hudType = null
        }
    }

    Box(
        modifier = modifier.fillMaxSize()
    ) {
        // Transparent gesture overlay box
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            val isLeft = offset.x < size.width / 2
                            if (isLeft) {
                                viewModel.seekBackward()
                                hudType = "seek_left"
                                hudIcon = Icons.Default.FastRewind
                                hudMessage = "-10s"
                                hudValue = null
                            } else {
                                viewModel.seekForward()
                                hudType = "seek_right"
                                hudIcon = Icons.Default.FastForward
                                hudMessage = "+10s"
                                hudValue = null
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            val isBottom = offset.y > size.height * 0.65f
                            if (isBottom && isLandscape) {
                                if (showFilmstripInLandscape) {
                                    isDragIgnored = true
                                    isFilmstripSwipe = false
                                } else {
                                    isDragIgnored = false
                                    isFilmstripSwipe = true
                                }
                            } else {
                                isDragIgnored = false
                                isFilmstripSwipe = false
                                val isLeft = offset.x < size.width / 2
                                isLeftDrag = isLeft
                                if (isLeft) {
                                    val activity = context as? Activity
                                    val attrs = activity?.window?.attributes
                                    val curB = attrs?.screenBrightness ?: -1f
                                    startValue = if (curB < 0f) 0.5f else curB
                                    
                                    hudType = "brightness"
                                    hudIcon = Icons.Default.LightMode
                                    hudMessage = "Brightness: ${(startValue * 100).toInt()}%"
                                    hudValue = startValue
                                } else {
                                    val currentVolume = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                                    startValue = if (maxVolume > 0) currentVolume.toFloat() / maxVolume else 0f
                                    
                                    hudType = "volume"
                                    hudIcon = if (startValue == 0f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp
                                    hudMessage = "Volume: ${(startValue * 100).toInt()}%"
                                    hudValue = startValue
                                }
                            }
                        },
                        onVerticalDrag = { change, dragAmount ->
                            if (!isDragIgnored) {
                                change.consume()
                                if (isFilmstripSwipe) {
                                    if (dragAmount < -8f) { // Swipe up
                                        showFilmstripInLandscape = true
                                    } else if (dragAmount > 8f) { // Swipe down
                                        showFilmstripInLandscape = false
                                    }
                                } else {
                                    val height = size.height
                                    if (height > 0) {
                                        val delta = -dragAmount / height
                                        val newValue = (startValue + delta).coerceIn(0f, 1f)
                                        startValue = newValue
                                        
                                        if (isLeftDrag) {
                                            val activity = context as? Activity
                                            activity?.window?.let { window ->
                                                val lp = window.attributes
                                                lp.screenBrightness = newValue
                                                window.attributes = lp
                                            }
                                            hudType = "brightness"
                                            hudIcon = Icons.Default.LightMode
                                            hudMessage = "Brightness: ${(newValue * 100).toInt()}%"
                                            hudValue = newValue
                                        } else {
                                            val targetVolume = (newValue * maxVolume).toInt().coerceIn(0, maxVolume)
                                            audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, targetVolume, 0)
                                            
                                            hudType = "volume"
                                            hudIcon = if (newValue == 0f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp
                                            hudMessage = "Volume: ${(newValue * 100).toInt()}%"
                                            hudValue = newValue
                                        }
                                    }
                                }
                            }
                        }
                    )
                }
        )

        AnimatedVisibility(
            visible = showControls,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut()
        ) {
            if (isLandscape) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {
                            showControls = !showControls
                        }
                ) {
                    // Top Row: Minimize and Title
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showBackButton) {
                            IconButton(onClick = onMinimizeClick) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.size(48.dp))
                        }

                        Column(
                            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = song.title,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = song.artist,
                                color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(onClick = { onCcChange(!showCc) }) {
                            Icon(
                                imageVector = if (showCc) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionDisabled,
                                contentDescription = "Toggle Subtitles",
                                tint = if (showCc) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        var expandedLandscapeMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { expandedLandscapeMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More Options",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }

                            DropdownMenu(
                                expanded = expandedLandscapeMenu,
                                onDismissRequest = { expandedLandscapeMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("File Details / Info") },
                                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                    onClick = {
                                        expandedLandscapeMenu = false
                                        onShowDetailsClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        expandedLandscapeMenu = false
                                        onDeleteClick()
                                    }
                                )
                            }
                        }
                    }

                    // Center Row: Spaced Box to play controls
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Previous Track Button
                            IconButton(
                                onClick = { viewModel.playPrevious() },
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = "Previous Track",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }

                            // Seek Backward 10s Button
                            IconButton(
                                onClick = { viewModel.seekBackward() },
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FastRewind,
                                    contentDescription = "Rewind 10 Seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            // Play/Pause Circle Button
                            Box(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable { viewModel.togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.Black,
                                    modifier = Modifier.size(32.dp)
                                )
                            }

                            // Seek Forward 10s Button
                            IconButton(
                                onClick = { viewModel.seekForward() },
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FastForward,
                                    contentDescription = "Forward 10 Seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            // Skip Next Track Button
                            IconButton(
                                onClick = { viewModel.playNext() },
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = "Next Track",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }

                    // Bottom Segment: Mini Feature controls and Seek progress timeline
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { onLockedChange(true) }) {
                                Icon(Icons.Default.LockOpen, contentDescription = "Lock", tint = Color.White, modifier = Modifier.size(20.dp))
                            }

                            IconButton(onClick = { viewModel.toggleMute() }) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Mute",
                                    tint = if (isMuted) MaterialTheme.colorScheme.primary else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            IconButton(onClick = {
                                val nextMode = when (resizeMode) {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                                onResizeModeChange(nextMode)
                            }) {
                                Icon(
                                    imageVector = Icons.Default.AspectRatio,
                                    contentDescription = "Aspect Ratio",
                                    tint = if (resizeMode != AspectRatioFrameLayout.RESIZE_MODE_FIT) MaterialTheme.colorScheme.primary else Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.15f))
                                    .clickable {
                                        val nextSpeed = when (playbackSpeed) {
                                            0.5f -> 1.0f
                                            1.0f -> 1.25f
                                            1.25f -> 1.5f
                                            1.5f -> 2.0f
                                            else -> 0.5f
                                        }
                                        viewModel.setPlaybackSpeed(nextSpeed)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${if (playbackSpeed == 1.0f) "1" else playbackSpeed}X",
                                    color = if (playbackSpeed != 1.0f) MaterialTheme.colorScheme.primary else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                )
                            }

                            IconButton(onClick = {
                                val activity = context as? Activity
                                if (activity != null) {
                                    if (isLandscape) {
                                        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                    } else {
                                        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                    }
                                }
                            }) {
                                Icon(Icons.Default.ScreenRotation, contentDescription = "Rotate", tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = formatTimestamp(currentPosition),
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = formatTimestamp(duration),
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        val progressFraction = if (duration > 0) currentPosition.toFloat() / duration else 0f
                        var sliderPosition by remember { mutableStateOf(0f) }
                        var isUserDragging by remember { mutableStateOf(false) }

                        Slider(
                            value = if (isUserDragging) sliderPosition else progressFraction,
                            onValueChange = {
                                isUserDragging = true
                                sliderPosition = it
                            },
                            onValueChangeFinished = {
                                viewModel.seekToFraction(sliderPosition)
                                isUserDragging = false
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Landscape Filmstrip Preview list of UPCOMING VIDEOS
                        AnimatedVisibility(
                            visible = showFilmstripInLandscape && displayUpcoming.isNotEmpty(),
                            enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(),
                            exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "UPCOMING VIDEOS",
                                        color = Color.White.copy(alpha = 0.6f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Hide preview",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable { showFilmstripInLandscape = false }
                                    )
                                }
                                
                                Spacer(modifier = Modifier.height(4.dp))

                                androidx.compose.foundation.lazy.LazyRow(
                                    state = landscapeListState,
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(displayUpcoming) { upcomingSong ->
                                        val isCurrent = upcomingSong.id == song.id
                                        Box(
                                            modifier = Modifier
                                                .width(100.dp)
                                                .height(55.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color.White.copy(alpha = 0.05f))
                                                .border(
                                                    width = if (isCurrent) 2.dp else 1.dp,
                                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f),
                                                    shape = RoundedCornerShape(6.dp)
                                                )
                                                .clickable {
                                                    viewModel.playSong(upcomingSong, playQueue)
                                                }
                                        ) {
                                            VideoSongThumbnail(
                                                song = upcomingSong,
                                                modifier = Modifier.fillMaxSize()
                                            )

                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(
                                                        Brush.verticalGradient(
                                                            colors = listOf(
                                                                Color.Transparent,
                                                                Color.Black.copy(alpha = 0.7f)
                                                            )
                                                        )
                                                    )
                                            ) {
                                                Text(
                                                    text = upcomingSong.title,
                                                    color = Color.White,
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .align(Alignment.BottomStart)
                                                        .padding(start = 4.dp, bottom = 2.dp, end = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!showFilmstripInLandscape) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp)
                                    .clickable { showFilmstripInLandscape = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowUp,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.6f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "SWIPE UP OR TAP FOR UPCOMING VIDEOS",
                                        color = Color.White.copy(alpha = 0.6f),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.5f))
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null
                        ) {
                            showControls = !showControls
                        }
                ) {
                    // Center Row: Control buttons (Previous, Rewind, Play/Pause, Forward, Next)
                    Row(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Previous Track Button
                        IconButton(
                            onClick = { viewModel.playPrevious() },
                            modifier = Modifier
                                .size(48.dp)
                                .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = "Previous Track",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }

                        // Seek Backward 10s Button
                        IconButton(
                            onClick = { viewModel.seekBackward() },
                            modifier = Modifier
                                .size(44.dp)
                                .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FastRewind,
                                contentDescription = "Rewind 10 Seconds",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        // Play/Pause Circle Button
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .clickable { viewModel.togglePlayPause() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.Black,
                                modifier = Modifier.size(32.dp)
                            )
                        }

                        // Seek Forward 10s Button
                        IconButton(
                            onClick = { viewModel.seekForward() },
                            modifier = Modifier
                                .size(44.dp)
                                .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FastForward,
                                contentDescription = "Forward 10 Seconds",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        // Skip Next Track Button
                        IconButton(
                            onClick = { viewModel.playNext() },
                            modifier = Modifier
                                .size(48.dp)
                                .background(Color.Black.copy(alpha = 0.3f), CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "Next Track",
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
            }
        }

        // Beautiful on-screen gestures feedback HUD
        hudMessage?.let { msg ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.75f))
                        .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    hudIcon?.let { icon ->
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = msg,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        hudValue?.let { valPct ->
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { valPct },
                                modifier = Modifier
                                    .width(100.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = Color.White.copy(alpha = 0.2f)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimestamp(millis: Long): String {
    if (millis <= 0) return "00:00"
    val minutes = TimeUnit.MILLISECONDS.toMinutes(millis)
    val seconds = TimeUnit.MILLISECONDS.toSeconds(millis) % 60
    return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
}

// Memory-efficient cache to hold extracted video frame bitmaps
private val videoFrameCache = LruCache<String, Bitmap>(50)

@Composable
fun VideoFrameThumbnail(
    videoUrl: String,
    timeMs: Long,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val bitmapState = produceState<Bitmap?>(initialValue = null, videoUrl, timeMs) {
        val cacheKey = "$videoUrl-$timeMs"
        val cached = videoFrameCache.get(cacheKey)
        if (cached != null) {
            value = cached
            return@produceState
        }

        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                if (videoUrl.startsWith("http://") || videoUrl.startsWith("https://")) {
                    retriever.setDataSource(videoUrl, HashMap())
                } else {
                    retriever.setDataSource(context, Uri.parse(videoUrl))
                }
                // MediaMetadataRetriever takes time in microseconds
                val rawBitmap = retriever.getFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (rawBitmap != null) {
                    val scaled = Bitmap.createScaledBitmap(rawBitmap, 160, 90, true)
                    if (scaled != rawBitmap) {
                        rawBitmap.recycle()
                    }
                    videoFrameCache.put(cacheKey, scaled)
                    value = scaled
                }
            } catch (e: Exception) {
                Log.e("VideoFrameThumbnail", "Failed to get frame at $timeMs ms: ${e.message}")
            } finally {
                try {
                    retriever.release()
                } catch (e: Exception) {
                    // Ignore
                }
            }
        }
    }

    val bitmap = bitmapState.value
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Video preview frame at ${formatTimestamp(timeMs)}",
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.3f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun VideoSongThumbnail(
    song: Song,
    modifier: Modifier = Modifier
) {
    val isPlaceholder = song.albumArtUrl.isNullOrBlank() || 
            song.albumArtUrl == "https://images.unsplash.com/photo-1485846234645-a62644f84728?w=400"

    if (song.isVideo && isPlaceholder) {
        VideoFrameThumbnail(
            videoUrl = song.playUri,
            timeMs = 1000L,
            modifier = modifier
        )
    } else if (!song.albumArtUrl.isNullOrBlank()) {
        AsyncImage(
            model = song.albumArtUrl,
            contentDescription = "Thumbnail for ${song.title}",
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        VideoFrameThumbnail(
            videoUrl = song.playUri,
            timeMs = 1000L,
            modifier = modifier
        )
    }
}
