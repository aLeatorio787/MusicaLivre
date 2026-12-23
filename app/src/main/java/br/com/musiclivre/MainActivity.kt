package br.com.musiclivre

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Song(val id: Long, val title: String, val artist: String, val uri: android.net.Uri)

class MainActivity : ComponentActivity() {
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val songs = mutableStateListOf<Song>()
    private var permissionGranted by mutableStateOf(false)
    private var loading by mutableStateOf(false)
    private var currentTitle by mutableStateOf("Nenhuma música selecionada")
    private var currentArtist by mutableStateOf("Escolha uma faixa da biblioteca")
    private var isPlaying by mutableStateOf(false)
    private var shuffle by mutableStateOf(false)
    private var playbackState by mutableIntStateOf(Player.STATE_IDLE)

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        if (granted) loadSongs()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        permissionGranted = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        if (permissionGranted) loadSongs()
        else permissionLauncher.launch(permission)
        connectPlaybackService()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFF9BC2FF), secondary = Color(0xFFB8C9E8),
                background = Color(0xFF101114), surface = Color(0xFF191B20),
                onBackground = Color(0xFFF1F1F4), onSurface = Color(0xFFF1F1F4)
            )) {
                PlayerScreen(
                    songs = songs, loading = loading, permissionGranted = permissionGranted,
                    title = currentTitle, artist = currentArtist, playing = isPlaying,
                    shuffle = shuffle, onRequestPermission = { permissionLauncher.launch(permission) },
                    onPlaySong = { playSong(it) }, onTogglePlay = { togglePlay() },
                    onNext = { controller?.seekToNextMediaItem() },
                    onPrevious = { controller?.seekToPreviousMediaItem() },
                    onStop = { controller?.stop() }, onShuffle = { toggleShuffle() }
                )
            }
        }
    }

    private fun connectPlaybackService() {
        val token = SessionToken(this, android.content.ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                controller = controllerFuture?.get()
                controller?.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(value: Boolean) { isPlaying = value }
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        currentTitle = mediaItem?.mediaMetadata?.title?.toString() ?: "Nenhuma música selecionada"
                        currentArtist = mediaItem?.mediaMetadata?.artist?.toString() ?: ""
                    }
                    override fun onPlaybackStateChanged(state: Int) { playbackState = state }
                })
            } catch (_: Exception) { }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun loadSongs() {
        if (loading) return
        loading = true
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                val result = mutableListOf<Song>()
                val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
                val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
                contentResolver.query(collection, projection, selection, null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Sem título"
                        val artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() } ?: "Artista desconhecido"
                        result += Song(id, title, artist, ContentUris.withAppendedId(collection, id))
                    }
                }
                result
            }
            songs.clear(); songs.addAll(found)
            loading = false
        }
    }

    private fun playSong(index: Int) {
        val c = controller ?: return
        val items = songs.map { song ->
            MediaItem.Builder().setMediaId(song.id.toString()).setUri(song.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).build()).build()
        }
        c.setMediaItems(items, index, 0L)
        c.prepare(); c.play()
    }

    private fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else if (c.mediaItemCount > 0 && c.playbackState != Player.STATE_IDLE) c.play() else if (songs.isNotEmpty()) playSong(0)
    }

    private fun toggleShuffle() {
        shuffle = !shuffle
        controller?.shuffleModeEnabled = shuffle
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onDestroy()
    }
}

@Composable
private fun PlayerScreen(
    songs: List<Song>, loading: Boolean, permissionGranted: Boolean,
    title: String, artist: String, playing: Boolean, shuffle: Boolean,
    onRequestPermission: () -> Unit, onPlaySong: (Int) -> Unit,
    onTogglePlay: () -> Unit, onNext: () -> Unit, onPrevious: () -> Unit,
    onStop: () -> Unit, onShuffle: () -> Unit
) {
    Column(Modifier.fillMaxSize().background(Color(0xFF101114)).padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.GraphicEq, null, tint = Color(0xFF9BC2FF), modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("MÚSICA LIVRE", fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text("Sua biblioteca, do seu jeito", color = Color(0xFF9A9DA7), fontSize = 12.sp)
            }
            IconButton(onClick = onShuffle) {
                Icon(Icons.Default.Shuffle, "Alternar aleatório", tint = if (shuffle) Color(0xFF9BC2FF) else Color(0xFF777B86))
            }
        }
        Surface(color = Color(0xFF1B1E25), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(17.dp)) {
                Text("TOCANDO AGORA", color = Color(0xFF9BC2FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Spacer(Modifier.height(9.dp))
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(artist, color = Color(0xFF9A9DA7), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(15.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, "Anterior", modifier = Modifier.size(34.dp)) }
                    FilledIconButton(onClick = onTogglePlay, modifier = Modifier.size(58.dp), shape = CircleShape) {
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pausar" else "Reproduzir", modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Próxima", modifier = Modifier.size(34.dp)) }
                    IconButton(onClick = onStop) { Icon(Icons.Default.Stop, "Parar", tint = Color(0xFFB9BBC2)) }
                }
                Text(if (shuffle) "Modo aleatório ativo · voltar segue o histórico" else "Modo alfabético", color = Color(0xFF9A9DA7), fontSize = 11.sp)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("MINHAS MÚSICAS", fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
            Text("${songs.size} faixas", color = Color(0xFF9296A0), fontSize = 12.sp)
        }
        when {
            !permissionGranted -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Button(onClick = onRequestPermission) { Text("Permitir acesso às músicas") }
            }
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            songs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhuma música encontrada no aparelho.", color = Color(0xFF9296A0))
            }
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                    Row(Modifier.fillMaxWidth().clickable { onPlaySong(index) }.padding(vertical = 9.dp, horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(39.dp).background(Color(0xFF252A34), RoundedCornerShape(11.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.MusicNote, null, tint = Color(0xFF9BC2FF), modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = Color(0xFF9296A0), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Default.PlayArrow, "Tocar", tint = Color(0xFF858A95), modifier = Modifier.size(21.dp))
                    }
                    HorizontalDivider(color = Color(0xFF24262C), thickness = 0.5.dp)
                }
            }
        }
    }
}
