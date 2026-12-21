package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.components.SongCover
import com.example.data.model.Song
import com.example.ui.viewmodel.MusicViewModel

@Composable
fun SearchScreen(
    viewModel: MusicViewModel,
    onSelectSong: (Song) -> Unit,
    onLongPressSong: (Song) -> Unit = {},
    isVideoSearch: Boolean? = null,
    modifier: Modifier = Modifier
) {
    val songs by viewModel.allSongs.collectAsState()
    val context = LocalContext.current

    var searchQuery by remember { mutableStateOf("") }
    val filteredSongs = remember(searchQuery, songs, isVideoSearch) {
        val typeFiltered = if (isVideoSearch != null) {
            songs.filter { it.isVideo == isVideoSearch }
        } else {
            songs
        }
        if (searchQuery.isBlank()) {
            typeFiltered
        } else {
            typeFiltered.filter {
                it.title.contains(searchQuery, ignoreCase = true) ||
                it.artist.contains(searchQuery, ignoreCase = true) ||
                it.album.contains(searchQuery, ignoreCase = true)
            }
        }
    }



    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("search_screen_column")
    ) {
        // --- Search bar textfield ---
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search Icon") },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear Search")
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(24.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            ),
            singleLine = true
        )



        // --- Search list results ---
        if (filteredSongs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.SearchOff,
                        contentDescription = "No results",
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No songs found for \"$searchQuery\"",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp)
            ) {
                items(filteredSongs, key = { it.id }) { song ->
                    var isMenuExpanded by remember { mutableStateOf(false) }
                    @OptIn(ExperimentalFoundationApi::class)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    viewModel.playSong(song, filteredSongs)
                                    onSelectSong(song)
                                },
                                onLongClick = {
                                    onLongPressSong(song)
                                }
                            )
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SongCover(
                            song = song,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop
                        )

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${song.artist} • ${song.album}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Options Menu Trigger Icon on the Right
                        Box {
                            IconButton(onClick = { isMenuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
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
                                        viewModel.playSong(song, filteredSongs)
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
                                        // Move in Favorites list if favorite
                                        if (song.isFavorite) {
                                            val playlistSongs = songs.filter { it.isVideo == song.isVideo && it.isFavorite }
                                            val manualSongsOrder = viewModel.getSavedPlaylistManualOrder("favorites", null)
                                            val orderSet = manualSongsOrder.intersect(playlistSongs.map { it.id }.toSet())
                                            val curOrder = manualSongsOrder.filter { orderSet.contains(it) }.toMutableList()
                                            playlistSongs.forEach { playlistSong ->
                                                if (!curOrder.contains(playlistSong.id)) {
                                                    curOrder.add(playlistSong.id)
                                                }
                                            }
                                            val curIdx = curOrder.indexOf(song.id)
                                            if (curIdx != -1) {
                                                curOrder.removeAt(curIdx)
                                                curOrder.add(0, song.id)
                                                viewModel.savePlaylistManualOrder("favorites", null, curOrder)
                                                viewModel.savePlaylistSortOrder("favorites", null, "Manual")
                                            }
                                        }
                                        
                                        // Also move in Tracks list (for the song's audio/video type)
                                        val allTracks = songs.filter { it.isVideo == song.isVideo }
                                        val rawTracks = viewModel.getSavedManualTracksOrder()
                                        val trkOrderSet = rawTracks.intersect(allTracks.map { it.id }.toSet())
                                        val tracksOrderList = rawTracks.filter { trkOrderSet.contains(it) }.toMutableList()
                                        allTracks.forEach { s ->
                                            if (!tracksOrderList.contains(s.id)) {
                                                tracksOrderList.add(s.id)
                                            }
                                        }
                                        val trackIdx = tracksOrderList.indexOf(song.id)
                                        if (trackIdx != -1) {
                                            tracksOrderList.removeAt(trackIdx)
                                            tracksOrderList.add(0, song.id)
                                            viewModel.saveManualTracksOrder(tracksOrderList)
                                            viewModel.saveTracksTabSortOrder("Manual")
                                        }
                                        
                                        Toast.makeText(context, "Moved to top", Toast.LENGTH_SHORT).show()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to Bottom") },
                                    leadingIcon = { Icon(Icons.Default.ArrowDownward, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                    onClick = {
                                        isMenuExpanded = false
                                        // Move in Favorites list if favorite
                                        if (song.isFavorite) {
                                            val playlistSongs = songs.filter { it.isVideo == song.isVideo && it.isFavorite }
                                            val manualSongsOrder = viewModel.getSavedPlaylistManualOrder("favorites", null)
                                            val orderSet = manualSongsOrder.intersect(playlistSongs.map { it.id }.toSet())
                                            val curOrder = manualSongsOrder.filter { orderSet.contains(it) }.toMutableList()
                                            playlistSongs.forEach { playlistSong ->
                                                if (!curOrder.contains(playlistSong.id)) {
                                                    curOrder.add(playlistSong.id)
                                                }
                                            }
                                            val curIdx = curOrder.indexOf(song.id)
                                            if (curIdx != -1) {
                                                curOrder.removeAt(curIdx)
                                                curOrder.add(song.id)
                                                viewModel.savePlaylistManualOrder("favorites", null, curOrder)
                                                viewModel.savePlaylistSortOrder("favorites", null, "Manual")
                                            }
                                        }
                                        
                                        // Also move in Tracks list (for the song's audio/video type)
                                        val allTracks = songs.filter { it.isVideo == song.isVideo }
                                        val rawTracks = viewModel.getSavedManualTracksOrder()
                                        val trkOrderSet = rawTracks.intersect(allTracks.map { it.id }.toSet())
                                        val tracksOrderList = rawTracks.filter { trkOrderSet.contains(it) }.toMutableList()
                                        allTracks.forEach { s ->
                                            if (!tracksOrderList.contains(s.id)) {
                                                tracksOrderList.add(s.id)
                                            }
                                        }
                                        val trackIdx = tracksOrderList.indexOf(song.id)
                                        if (trackIdx != -1) {
                                            tracksOrderList.removeAt(trackIdx)
                                            tracksOrderList.add(song.id)
                                            viewModel.saveManualTracksOrder(tracksOrderList)
                                            viewModel.saveTracksTabSortOrder("Manual")
                                        }
                                        
                                        Toast.makeText(context, "Moved to bottom", Toast.LENGTH_SHORT).show()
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
