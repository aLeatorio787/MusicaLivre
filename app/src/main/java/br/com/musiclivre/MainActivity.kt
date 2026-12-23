package br.com.musiclivre

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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

private data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val uri: android.net.Uri
)

private val AppBackground = Color(0xFF101114)
private val CardBackground = Color(0xFF1B1E25)
private val PrimaryText = Color(0xFFF4F5F8)
private val SecondaryText = Color(0xFFB8BBC5)
private val Accent = Color(0xFF9BC2FF)

class MainActivity : ComponentActivity() {
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null

    private val songs = mutableStateListOf<Song>()
    private var permissionGranted by mutableStateOf(false)
    private var loading by mutableStateOf(false)
    private var currentTitle by mutableStateOf("Nenhuma música selecionada")
    private var currentArtist by mutableStateOf("Escolha uma faixa da biblioteca")
    private var albumArt by mutableStateOf<Bitmap?>(null)
    private var isPlaying by mutableStateOf(false)
    private var shuffle by mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            permissionGranted = granted
            if (granted) loadSongs()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        permissionGranted = ContextCompat.checkSelfPermission(
            this, permission
        ) == PackageManager.PERMISSION_GRANTED

        if (permissionGranted) loadSongs()
        else permissionLauncher.launch(permission)

        connectPlaybackService()

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    secondary = Color(0xFFB8C9E8),
                    background = AppBackground,
                    surface = CardBackground,
                    onBackground = PrimaryText,
                    onSurface = PrimaryText
                )
            ) {
                PlayerScreen(
                    songs = songs,
                    loading = loading,
                    permissionGranted = permissionGranted,
                    title = currentTitle,
                    artist = currentArtist,
                    albumArt = albumArt,
                    playing = isPlaying,
                    shuffle = shuffle,
                    onRequestPermission = { permissionLauncher.launch(permission) },
                    onPlaySong = { playSong(it) },
                    onTogglePlay = { togglePlay() },
                    onNext = { controller?.seekToNextMediaItem() },
                    onPrevious = { controller?.seekToPreviousMediaItem() },
                    onStop = { controller?.stop() },
                    onShuffle = { toggleShuffle() }
                )
            }
        }
    }

    private fun connectPlaybackService() {
        val token = SessionToken(
            this,
            android.content.ComponentName(this, PlaybackService::class.java)
        )

        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try {
                controller = controllerFuture?.get()
                controller?.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(value: Boolean) {
                        isPlaying = value
                    }

                    override fun onMediaItemTransition(
                        mediaItem: MediaItem?,
                        reason: Int
                    ) {
                        currentTitle = mediaItem?.mediaMetadata?.title
                            ?.toString() ?: "Nenhuma música selecionada"
                        currentArtist = mediaItem?.mediaMetadata?.artist
                            ?.toString() ?: "Artista desconhecido"

                        val uri = mediaItem?.localConfiguration?.uri
                        if (uri != null) loadAlbumArt(uri)
                        else albumArt = null
                    }
                })
            } catch (_: Exception) {
                // O serviço pode ainda não estar disponível.
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun loadAlbumArt(uri: android.net.Uri) {
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(this@MainActivity, uri)
                    val bytes = retriever.embeddedPicture
                    if (bytes != null) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    } else {
                        null
                    }
                } catch (_: Exception) {
                    null
                } finally {
                    try {
                        retriever.release()
                    } catch (_: Exception) {
                    }
                }
            }
            albumArt = bitmap
        }
    }

    private fun loadSongs() {
        if (loading) return
        loading = true

        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                val result = mutableListOf<Song>()
                val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST
                )
                val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"

                contentResolver.query(
                    collection,
                    projection,
                    selection,
                    null,
                    "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val title = cursor.getString(titleCol)
                            ?.takeIf { it.isNotBlank() } ?: "Sem título"
                        val artist = cursor.getString(artistCol)
                            ?.takeIf { it.isNotBlank() } ?: "Artista desconhecido"

                        result += Song(
                            id = id,
                            title = title,
                            artist = artist,
                            uri = ContentUris.withAppendedId(collection, id)
                        )
                    }
                }
                result
            }

            songs.clear()
            songs.addAll(found)
            loading = false
        }
    }

    private fun playSong(index: Int) {
        val c = controller ?: return
        if (index !in songs.indices) return

        val items = songs.map { song ->
            MediaItem.Builder()
                .setMediaId(song.id.toString())
                .setUri(song.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(song.title)
                        .setArtist(song.artist)
                        .build()
                )
                .build()
        }

        albumArt = null
        currentTitle = songs[index].title
        currentArtist = songs[index].artist
        loadAlbumArt(songs[index].uri)

        c.setMediaItems(items, index, 0L)
        c.prepare()
        c.play()
    }

    private fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else if (c.mediaItemCount > 0 && c.playbackState != Player.STATE_IDLE) {
            c.play()
        } else if (songs.isNotEmpty()) {
            playSong(0)
        }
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
    songs: List<Song>,
    loading: Boolean,
    permissionGranted: Boolean,
    title: String,
    artist: String,
    albumArt: Bitmap?,
    playing: Boolean,
    shuffle: Boolean,
    onRequestPermission: () -> Unit,
    onPlaySong: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onStop: () -> Unit,
    onShuffle: () -> Unit
) {
    // Define explicit foreground colors so text never inherits black defaults.
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = AppBackground,
        contentColor = PrimaryText
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(AppBackground)
                .padding(horizontal = 18.dp)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 22.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = Accent,
                    modifier = Modifier.size(32.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "MÚSICA LIVRE",
                        color = PrimaryText,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(
                        "Sua biblioteca, do seu jeito",
                        color = SecondaryText,
                        fontSize = 14.sp
                    )
                }
                IconButton(onClick = onShuffle) {
                    Icon(
                        Icons.Default.Shuffle,
                        contentDescription = "Alternar reprodução aleatória",
                        tint = if (shuffle) Accent else SecondaryText,
                        modifier = Modifier.size(27.dp)
                    )
                }
            }

            Surface(
                color = CardBackground,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(17.dp)) {
                    Text(
                        "TOCANDO AGORA",
                        color = Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp
                    )

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (albumArt != null) {
                            Image(
                                bitmap = albumArt.asImageBitmap(),
                                contentDescription = "Capa do álbum",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(88.dp)
                                    .background(
                                        Color(0xFF252A34),
                                        RoundedCornerShape(13.dp)
                                    )
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(88.dp)
                                    .background(
                                        Color(0xFF252A34),
                                        RoundedCornerShape(13.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Album,
                                    contentDescription = "Sem capa do álbum",
                                    tint = Accent,
                                    modifier = Modifier.size(38.dp)
                                )
                            }
                        }

                        Spacer(Modifier.width(14.dp))

                        Column(Modifier.weight(1f)) {
                            Text(
                                title,
                                color = PrimaryText,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                artist,
                                color = SecondaryText,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onPrevious) {
                            Icon(
                                Icons.Default.SkipPrevious,
                                contentDescription = "Anterior",
                                tint = PrimaryText,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        FilledIconButton(
                            onClick = onTogglePlay,
                            modifier = Modifier.size(60.dp),
                            shape = CircleShape
                        ) {
                            Icon(
                                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playing) "Pausar" else "Reproduzir",
                                tint = Color(0xFF17213A),
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        IconButton(onClick = onNext) {
                            Icon(
                                Icons.Default.SkipNext,
                                contentDescription = "Próxima",
                                tint = PrimaryText,
                                modifier = Modifier.size(34.dp)
                            )
                        }

                        IconButton(onClick = onStop) {
                            Icon(
                                Icons.Default.Stop,
                                contentDescription = "Parar",
                                tint = SecondaryText,
                                modifier = Modifier.size(27.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(5.dp))
                    Text(
                        if (shuffle) {
                            "Modo aleatório ativo · voltar segue o histórico"
                        } else {
                            "Modo alfabético"
                        },
                        color = SecondaryText,
                        fontSize = 12.sp
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 22.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "MINHAS MÚSICAS",
                    color = PrimaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${songs.size} faixas",
                    color = SecondaryText,
                    fontSize = 14.sp
                )
            }

            when {
                !permissionGranted -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Button(onClick = onRequestPermission) {
                            Text("Permitir acesso às músicas")
                        }
                    }
                }

                loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Accent)
                    }
                }

                songs.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Nenhuma música encontrada no aparelho.",
                            color = SecondaryText,
                            fontSize = 14.sp
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onPlaySong(index) }
                                    .padding(vertical = 11.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .background(
                                            Color(0xFF252A34),
                                            RoundedCornerShape(12.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = Accent,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }

                                Spacer(Modifier.width(13.dp))

                                Column(Modifier.weight(1f)) {
                                    Text(
                                        song.title,
                                        color = PrimaryText,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        song.artist,
                                        color = SecondaryText,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Icon(
                                    Icons.Default.PlayArrow,
                                    contentDescription = "Tocar ${song.title}",
                                    tint = SecondaryText,
                                    modifier = Modifier.size(23.dp)
                                )
                            }

                            HorizontalDivider(
                                color = Color(0xFF2A2D35),
                                thickness = 0.7.dp
                            )
                        }
                    }
                }
            }
        }
    }
}
