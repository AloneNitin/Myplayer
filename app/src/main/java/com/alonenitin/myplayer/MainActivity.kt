package com.alonenitin.myplayer

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private data class Track(val id: Long, val title: String, val artist: String, val album: String, val uri: Uri)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MyPlayerApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MyPlayerApp() {
    val context = LocalContext.current
    val dark = Color(0xFF171329)
    val purple = Color(0xFFB69CFF)
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var selectedTab by remember { mutableStateOf("Songs") }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var current by remember { mutableStateOf<Track?>(null) }
    var playing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Allow audio access to find music on your phone.") }
    val player = remember { MediaPlayer() }

    fun loadTracks() {
        val list = mutableListOf<Track>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM)
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        context.contentResolver.query(collection, projection, selection, null,
            "${MediaStore.Audio.Media.TITLE} ASC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                list.add(Track(id, cursor.getString(titleCol) ?: "Unknown title",
                    cursor.getString(artistCol) ?: "Unknown artist",
                    cursor.getString(albumCol) ?: "Unknown album",
                    ContentUris.withAppendedId(collection, id)))
            }
        }
        tracks = list
        message = if (list.isEmpty()) "No music found. Add audio files to your phone and refresh." else ""
    }

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) loadTracks() else message = "Audio permission is needed to show your music."
    }
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) loadTracks()
        else launcher.launch(permission)
    }
    DisposableEffect(Unit) { onDispose { try { player.release() } catch (_: Exception) { } } }

    fun play(track: Track) {
        try {
            player.reset()
            player.setDataSource(context, track.uri)
            player.prepare()
            player.start()
            current = track
            playing = true
        } catch (_: Exception) {
            playing = false
            message = "Couldn't play this audio file."
        }
    }

    val albums = tracks.map { it.album }.distinct().sorted()
    val visibleTracks = tracks.filter {
        (selectedAlbum == null || it.album == selectedAlbum) &&
            (it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true))
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = dark, surface = Color(0xFF252039), primary = purple,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Scaffold(containerColor = dark, bottomBar = {
            current?.let { track ->
                Surface(color = Color(0xFF302847), tonalElevation = 8.dp) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.MusicNote, null, tint = purple, modifier = Modifier.size(34.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(track.artist, color = Color.LightGray, fontSize = 12.sp, maxLines = 1)
                        }
                        IconButton(onClick = {
                            if (player.isPlaying) { player.pause(); playing = false }
                            else { try { player.start(); playing = true } catch (_: Exception) { } }
                        }) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", tint = purple) }
                    }
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
                Spacer(Modifier.height(24.dp))
                Text("MYPLAYER", color = purple, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                Text("Your music. Your vibe.", fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(18.dp))
                OutlinedTextField(value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search songs, artists, albums") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
                    shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = purple, unfocusedBorderColor = Color(0xFF514966)))
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Songs", "Albums").forEach { tab ->
                        FilterChip(selected = selectedTab == tab, onClick = {
                            selectedTab = tab
                            selectedAlbum = null
                        }, label = { Text(tab) })
                    }
                }
                if (selectedTab == "Albums" && selectedAlbum == null) {
                    Text("ALBUMS  •  ${albums.size}", color = purple, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 12.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(albums) { album ->
                            Surface(color = Color(0xFF252039), shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().clickable { selectedAlbum = album }) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Album, null, tint = purple, modifier = Modifier.size(34.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(album, fontWeight = FontWeight.Bold)
                                        Text("${tracks.count { it.album == album }} tracks", color = Color.LightGray, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
                        Text(selectedAlbum ?: "YOUR LIBRARY",
                            color = purple, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (selectedAlbum != null) TextButton(onClick = { selectedAlbum = null }) { Text("All albums") }
                        Text("${visibleTracks.size} tracks", color = Color.LightGray, fontSize = 12.sp)
                    }
                    if (message.isNotEmpty()) Text(message, color = Color.LightGray, modifier = Modifier.padding(12.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(visibleTracks, key = { it.id }) { track ->
                            Row(Modifier.fillMaxWidth().clickable { play(track) }
                                .background(if (current?.id == track.id) Color(0xFF302847) else Color.Transparent,
                                    RoundedCornerShape(12.dp)).padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.MusicNote, null, tint = purple, modifier = Modifier.size(30.dp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text("${track.artist}  •  ${track.album}", color = Color.LightGray,
                                        fontSize = 12.sp, maxLines = 1)
                                }
                                if (current?.id == track.id && playing) Icon(Icons.Default.Pause, "Playing", tint = purple)
                                else Icon(Icons.Default.PlayArrow, "Play", tint = Color.LightGray)
                            }
                        }
                    }
                }
            }
        }
    }
}
