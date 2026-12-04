package com.alonenitin.myplayer

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import android.media.MediaMetadataRetriever

private data class CloudTrack(val id: String, val title: String, val artist: String, val album: String, val audioUrl: String, val coverUrl: String) {
    fun mediaItem() = MediaItem.Builder().setMediaId("cloud:$id").setUri(audioUrl)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()).build()
}

private data class Track(val id: Long, val title: String, val artist: String, val album: String, val uri: Uri) {
    fun mediaItem() = MediaItem.Builder().setMediaId(id.toString()).setUri(uri)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).build()).build()
}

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
    val dark = Color(0xFF100D1D)
    val panel = Color(0xFF211B35)
    val purple = Color(0xFFB69CFF)
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var cloudTracks by remember { mutableStateOf<List<CloudTrack>>(emptyList()) }
    var cloudStatus by remember { mutableStateOf("Connecting to cloud library…") }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("Songs") }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var favorites by remember { mutableStateOf(context.getSharedPreferences("myplayer", 0).getStringSet("favorites", emptySet())?.toSet() ?: emptySet()) }
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var currentId by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffle by remember { mutableStateOf(false) }
    var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var message by remember { mutableStateOf("Your music library will appear here.") }

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM)
            val found = mutableListOf<Track>()
            context.contentResolver.query(collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} ASC")?.use { c ->
                val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                while (c.moveToNext()) {
                    val key = c.getLong(id)
                    found.add(Track(key, c.getString(title) ?: "Unknown title", c.getString(artist) ?: "Unknown artist",
                        c.getString(album) ?: "Unknown album", ContentUris.withAppendedId(collection, key)))
                }
            }
            tracks = found
            message = if (found.isEmpty()) "No songs found. Add music files to your phone and tap refresh." else ""
        } else message = "Allow music access to scan your phone."
    }

    DisposableEffect(Unit) {
        var registration: ListenerRegistration? = null
        var disposed = false
        fun listenToCloud() {
            if (disposed) return
            registration = FirebaseFirestore.getInstance().collection("songs")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        cloudStatus = "Cloud library unavailable: ${error.localizedMessage ?: "Try again later."}"
                    } else {
                        cloudTracks = snapshot?.documents.orEmpty().mapNotNull { doc ->
                            val audio = doc.getString("audioUrl")?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
                            CloudTrack(doc.id, doc.getString("title") ?: "Unknown title",
                                doc.getString("artist") ?: "Unknown artist", doc.getString("album") ?: "Single",
                                audio, doc.getString("coverUrl") ?: "")
                        }
                        cloudStatus = if (cloudTracks.isEmpty()) "No cloud songs yet. Upload one from the Upload tab." else ""
                    }
                }
        }
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser != null) listenToCloud()
        else auth.signInAnonymously()
            .addOnSuccessListener { listenToCloud() }
            .addOnFailureListener { cloudStatus = "Cloud sign-in failed. Check your internet connection." }
        onDispose {
            disposed = true
            registration?.remove()
        }
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(permission)
        } else permissionLauncher.launch(permission)
    }

    DisposableEffect(context) {
        val token = SessionToken(context, android.content.ComponentName(context, PlaybackService::class.java))
        val future: ListenableFuture<MediaController> = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                controller = c
                currentId = c.currentMediaItem?.mediaId
                isPlaying = c.isPlaying
                c.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { currentId = mediaItem?.mediaId }
                    override fun onShuffleModeEnabledChanged(enabled: Boolean) { shuffle = enabled }
                    override fun onRepeatModeChanged(repeatMode: Int) { repeat = repeatMode }
                })
            } catch (_: Exception) { message = "Player is starting. Please try again." }
        }, ContextCompat.getMainExecutor(context))
        onDispose { MediaController.releaseFuture(future); controller = null }
    }

    val albums = tracks.map { it.album }.distinct().sorted()
    val filtered = tracks.filter { (selectedAlbum == null || it.album == selectedAlbum) &&
        (tab != "Favorites" || favorites.contains(it.id.toString())) &&
        (it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)) }
    val now = tracks.firstOrNull { it.id.toString() == currentId }

    fun playFrom(list: List<Track>, track: Track) {
        val c = controller ?: return
        val index = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        c.setMediaItems(list.map { it.mediaItem() }, index, 0L)
        c.prepare()
        c.play()
    }
    fun toggleFavorite(track: Track) {
        val next = favorites.toMutableSet()
        if (!next.add(track.id.toString())) next.remove(track.id.toString())
        favorites = next
        context.getSharedPreferences("myplayer", 0).edit().putStringSet("favorites", next).apply()
    }

    MaterialTheme(colorScheme = darkColorScheme(background = dark, surface = panel, primary = purple, onBackground = Color.White, onSurface = Color.White)) {
        Scaffold(containerColor = dark, bottomBar = {
            Column {
                now?.let { track ->
                    Surface(color = panel, tonalElevation = 6.dp) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).background(Color(0xFF392D59), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Album, null, tint = purple)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(track.title, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(track.artist, color = Color.LightGray, fontSize = 12.sp, maxLines = 1)
                            }
                            IconButton(onClick = { controller?.seekToPreviousMediaItem() }) { Icon(Icons.Default.SkipPrevious, "Previous") }
                            IconButton(onClick = { if (controller?.isPlaying == true) controller?.pause() else controller?.play() }) {
                                Icon(if (isPlaying) Icons.Default.PauseCircleFilled else Icons.Default.PlayCircleFilled, "Play or pause", tint = purple, modifier = Modifier.size(34.dp))
                            }
                            IconButton(onClick = { controller?.seekToNextMediaItem() }) { Icon(Icons.Default.SkipNext, "Next") }
                        }
                    }
                }
                NavigationBar(containerColor = dark) {
                    listOf("Songs", "Albums", "Favorites", "Upload").forEach { item ->
                        NavigationBarItem(selected = tab == item, onClick = { tab = item; selectedAlbum = null },
                            icon = { Icon(when(item) { "Albums" -> Icons.Default.Album; "Favorites" -> Icons.Default.Favorite; "Upload" -> Icons.Default.CloudUpload; else -> Icons.Default.MusicNote }, null) },
                            label = { Text(item) })
                    }
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
                Spacer(Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).background(Color(0xFF392D59), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.GraphicEq, "MyPlayer logo", tint = purple, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("MYPLAYER", color = purple, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
                        Text("Music, without limits.", fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { permissionLauncher.launch(permission) }) { Icon(Icons.Default.Refresh, "Refresh music") }
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search songs, artists, albums") }, leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true, shape = RoundedCornerShape(16.dp))
                Spacer(Modifier.height(12.dp))
                if (tab == "Upload") {
                    CloudUploadScreen()
                } else if (tab == "Albums" && selectedAlbum == null) {
                    Text("YOUR ALBUMS · ${albums.size}", color = purple, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(albums) { album ->
                            Surface(color = panel, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().clickable { selectedAlbum = album; tab = "Songs" }) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Album, null, tint = purple, modifier = Modifier.size(34.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) { Text(album, fontWeight = FontWeight.Bold); Text("${tracks.count { it.album == album }} tracks", color = Color.LightGray, fontSize = 12.sp) }
                                    Icon(Icons.Default.ChevronRight, null, tint = Color.LightGray)
                                }
                            }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
                        Text(selectedAlbum ?: if (tab == "Favorites") "YOUR FAVORITES" else "YOUR LIBRARY", color = purple, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (selectedAlbum != null) TextButton(onClick = { selectedAlbum = null }) { Text("All songs") }
                        Text("${filtered.size} tracks", color = Color.LightGray, fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = shuffle, onClick = {
                            shuffle = !shuffle
                            controller?.shuffleModeEnabled = shuffle
                        }, label = { Text("Shuffle") }, leadingIcon = { Icon(Icons.Default.Shuffle, null) })
                        FilterChip(selected = repeat != Player.REPEAT_MODE_OFF, onClick = {
                            repeat = when (repeat) {
                                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                else -> Player.REPEAT_MODE_OFF
                            }
                            controller?.repeatMode = repeat
                        }, label = { Text(when (repeat) { Player.REPEAT_MODE_ALL -> "Repeat all"; Player.REPEAT_MODE_ONE -> "Repeat one"; else -> "Repeat off" }) },
                            leadingIcon = { Icon(Icons.Default.Repeat, null) })
                    }
                    if (message.isNotEmpty()) Text(message, color = Color.LightGray, modifier = Modifier.padding(12.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(filtered, key = { "local-${it.id}" }) { track ->
                            Row(Modifier.fillMaxWidth().background(if (currentId == track.id.toString()) Color(0xFF302847) else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable { playFrom(filtered, track) }.padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(42.dp).background(Color(0xFF302847), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.MusicNote, null, tint = purple)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text("${track.artist} · ${track.album}", color = Color.LightGray, fontSize = 12.sp, maxLines = 1)
                                }
                                IconButton(onClick = { toggleFavorite(track) }) {
                                    Icon(if (favorites.contains(track.id.toString())) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        "Favorite", tint = if (favorites.contains(track.id.toString())) purple else Color.LightGray)
                                }
                                Icon(if (currentId == track.id.toString() && isPlaying) Icons.Default.Equalizer else Icons.Default.PlayArrow,
                                    "Play", tint = purple)
                            }
                        }
                        if (tab == "Songs" && selectedAlbum == null) {
                            item {
                                Text("COMMUNITY CLOUD MUSIC", color = purple, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
                                if (cloudStatus.isNotEmpty()) Text(cloudStatus, color = Color.LightGray,
                                    fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                            }
                            items(cloudTracks.filter {
                                it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true)
                            }, key = { "cloud-${it.id}" }) { cloud ->
                                Row(Modifier.fillMaxWidth().clickable {
                                    val player = controller
                                    if (player != null) {
                                        player.setMediaItem(cloud.mediaItem())
                                        player.prepare()
                                        player.play()
                                    } else {
                                        message = "Player is starting. Please try again."
                                    }
                                }.padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (cloud.coverUrl.isNotBlank()) {
                                        AsyncImage(model = cloud.coverUrl, contentDescription = "Cover for ${cloud.title}",
                                            modifier = Modifier.size(46.dp).background(Color(0xFF302847), RoundedCornerShape(10.dp)),
                                            contentScale = ContentScale.Crop)
                                    } else {
                                        Box(Modifier.size(46.dp).background(Color(0xFF302847), RoundedCornerShape(10.dp)),
                                            contentAlignment = Alignment.Center) {
                                            Icon(Icons.Default.MusicNote, null, tint = purple)
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(cloud.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                        Text("${cloud.artist} · ${cloud.album}", color = Color.LightGray, fontSize = 12.sp, maxLines = 1)
                                    }
                                    Icon(Icons.Default.CloudDone, "Cloud song", tint = purple)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun CloudUploadScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = remember { FirebaseAuth.getInstance() }
    val firestore = remember { FirebaseFirestore.getInstance() }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var coverUri by remember { mutableStateOf<Uri?>(null) }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var authReady by remember { mutableStateOf(auth.currentUser != null) }
    var status by remember { mutableStateOf("Share your music with the MyPlayer community.") }

    LaunchedEffect(Unit) {
        if (auth.currentUser != null) authReady = true
        else auth.signInAnonymously()
            .addOnSuccessListener { authReady = true }
            .addOnFailureListener { status = "Firebase sign-in failed: ${it.localizedMessage ?: "Please try again."}" }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        pickedUri = uri
        if (uri != null) {
            try {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, uri)
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment ?: "Unknown title").substringAfterLast('/')
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() } ?: "Unknown artist"
                retriever.release()
                status = "Audio selected. Check the title and artist, then upload."
            } catch (_: Exception) {
                title = (uri.lastPathSegment ?: "Unknown title").substringAfterLast('/').substringBeforeLast('.')
                artist = "Unknown artist"
                status = "Audio selected. Enter the title and artist."
            }
        } else status = "No audio file selected."
    }
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        coverUri = uri
        if (uri != null) status = "Cover image selected."
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("MAKE IT YOURS", color = Color(0xFFB69CFF), fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp, fontSize = 12.sp)
            Text("Upload your music", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
            Text("Add tracks to your community library with artwork and artist details.",
                color = Color.LightGray, fontSize = 14.sp)
        }
        item {
            Surface(color = Color(0xFF211B35), shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(54.dp).background(Color(0xFF392D59), RoundedCornerShape(15.dp)),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.AudioFile, null, tint = Color(0xFFB69CFF),
                                modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Audio track", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(if (pickedUri == null) "Choose a song from your device"
                                else (pickedUri?.lastPathSegment ?: "Audio selected").substringAfterLast('/'),
                                color = Color.LightGray, fontSize = 12.sp, maxLines = 2)
                        }
                    }
                    OutlinedButton(onClick = { audioPicker.launch("audio/*") },
                        modifier = Modifier.fillMaxWidth(), enabled = !busy) {
                        Icon(Icons.Default.FolderOpen, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (pickedUri == null) "Choose audio file" else "Change audio file")
                    }
                    HorizontalDivider(color = Color(0xFF403653))
                    Text("TRACK DETAILS", color = Color(0xFFB69CFF), fontWeight = FontWeight.Bold,
                        fontSize = 12.sp, letterSpacing = 1.5.sp)
                    OutlinedTextField(value = title, onValueChange = { title = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Song title") }, singleLine = true)
                    OutlinedTextField(value = artist, onValueChange = { artist = it },
                        modifier = Modifier.fillMaxWidth(), label = { Text("Artist") }, singleLine = true)
                    Text("COVER ART", color = Color(0xFFB69CFF), fontWeight = FontWeight.Bold,
                        fontSize = 12.sp, letterSpacing = 1.5.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (coverUri != null) {
                            AsyncImage(model = coverUri, contentDescription = "Selected cover art",
                                modifier = Modifier.size(64.dp).background(Color(0xFF302847), RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Crop)
                            Spacer(Modifier.width(12.dp))
                        } else {
                            Box(Modifier.size(64.dp).background(Color(0xFF302847), RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Album, null, tint = Color(0xFFB69CFF),
                                    modifier = Modifier.size(30.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                        }
                        OutlinedButton(onClick = { coverPicker.launch("image/*") },
                            modifier = Modifier.weight(1f), enabled = !busy) {
                            Icon(Icons.Default.Image, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (coverUri == null) "Add cover image" else "Change cover")
                        }
                    }
                    Button(onClick = {
                        val audio = pickedUri ?: return@Button
                        if (title.isBlank() || artist.isBlank()) {
                            status = "Please enter the song title and artist."
                            return@Button
                        }
                        busy = true
                        status = "Uploading… please keep the app open."
                        scope.launch {
                            val audioResult = withContext(Dispatchers.IO) { uploadToCloudinary(context, audio) }
                            if (audioResult.second == null) {
                                status = audioResult.first
                                busy = false
                                return@launch
                            }
                            val coverResult = coverUri?.let { withContext(Dispatchers.IO) { uploadToCloudinary(context, it) } }
                            if (coverResult != null && coverResult.second == null) {
                                status = "Audio uploaded, but cover upload failed: ${coverResult.first}"
                                busy = false
                                return@launch
                            }
                            val userId = auth.currentUser?.uid
                            if (userId == null) {
                                status = "Audio uploaded, but Firebase sign-in is unavailable. Please reopen the app."
                                busy = false
                                return@launch
                            }
                            val song = hashMapOf(
                                "title" to title.trim(), "artist" to artist.trim(), "album" to "Single",
                                "audioUrl" to audioResult.second, "coverUrl" to (coverResult?.second ?: ""),
                                "uploadedBy" to userId, "createdAt" to FieldValue.serverTimestamp()
                            )
                            firestore.collection("songs").add(song)
                                .addOnSuccessListener {
                                    status = "Successfully uploaded"
                                    pickedUri = null
                                    coverUri = null
                                    title = ""
                                    artist = ""
                                    busy = false
                                }
                                .addOnFailureListener { error ->
                                    status = "Audio uploaded, but saving song details failed: ${error.localizedMessage ?: "Check Firestore rules."}"
                                    busy = false
                                }
                        }
                    }, modifier = Modifier.fillMaxWidth().height(52.dp),
                        enabled = pickedUri != null && !busy && authReady) {
                        if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.CloudUpload, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (busy) "Uploading…" else "Upload to MyPlayer",
                            fontWeight = FontWeight.Bold)
                    }
                    if (!authReady) Text("Connecting securely to Firebase…",
                        color = Color.LightGray, fontSize = 12.sp)
                }
            }
        }
        item {
            Text(status, color = if (status == "Successfully uploaded") Color(0xFF9BE7B0) else Color.LightGray,
                fontSize = 13.sp)
            Text("Only upload music you own or have permission to share.",
                color = Color.Gray, fontSize = 12.sp)
        }
    }
}

private fun uploadToCloudinary(context: android.content.Context, uri: Uri): Pair<String, String?> {
    val cloudName = "tzkdz2k2"
    val uploadPreset = "Myplayer"
    val boundary = "----MyPlayer" + System.currentTimeMillis()
    var connection: HttpURLConnection? = null
    return try {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "audio/mpeg"
        val fileName = (uri.lastPathSegment ?: "myplayer-audio").substringAfterLast('/')
        connection = (URL("https://api.cloudinary.com/v1_1/" + cloudName + "/auto/upload").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 30000
            readTimeout = 60000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary)
        }
        DataOutputStream(connection.outputStream).use { out ->
            fun field(name: String, value: String) {
                out.writeBytes("--" + boundary + "\r\n")
                out.writeBytes("Content-Disposition: form-data; name=" + 34.toChar() + name + 34.toChar() + "\r\n\r\n")
                out.write(value.toByteArray(Charsets.UTF_8))
                out.writeBytes("\r\n")
            }
            field("upload_preset", uploadPreset)
            out.writeBytes("--" + boundary + "\r\n")
            out.writeBytes("Content-Disposition: form-data; name=" + 34.toChar() + "file" + 34.toChar() + "; filename=" + 34.toChar() + fileName.replace(34.toChar().toString(), "") + 34.toChar() + "\r\n")
            out.writeBytes("Content-Type: " + mime + "\r\n\r\n")
            resolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    out.write(buffer, 0, count)
                }
            } ?: throw IllegalStateException("Cannot read the selected file.")
            out.writeBytes("\r\n--" + boundary + "--\r\n")
            out.flush()
        }
        val code = connection.responseCode
        val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code in 200..299) {
            val secureUrl = org.json.JSONObject(body).optString("secure_url").takeIf { it.isNotBlank() }
            "Audio uploaded to Cloudinary." to secureUrl
        } else {
            val detail = org.json.JSONObject(body).optString("message").takeIf { it.isNotBlank() }
            ("Upload failed (" + code + "): " + (detail ?: "Check that the Cloudinary preset is unsigned and allows audio uploads.")) to null
        }
    } catch (e: Exception) {
        ("Upload error: " + (e.message ?: "Please try again.")) to null
    } finally {
        connection?.disconnect()
    }
}
