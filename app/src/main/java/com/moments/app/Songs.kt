package com.moments.app

import android.media.MediaPlayer
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Track(val title: String, val artist: String, val url: String)

/** Online songs come from Apple's free iTunes search, which gives a 30 second preview of each. */
private suspend fun findSongs(word: String): List<Track> = withContext(Dispatchers.IO) {
    runCatching {
        val c = URL("https://itunes.apple.com/search?media=music&limit=25&country=IN&term=" + URLEncoder.encode(word, "UTF-8")).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        val a = JSONObject(c.inputStream.use { it.readBytes().decodeToString() }).getJSONArray("results")
        List(a.length()) { a.getJSONObject(it) }.mapNotNull {
            val url = it.optString("previewUrl")
            if (url.startsWith("https://")) Track(it.optString("trackName"), it.optString("artistName"), url) else null
        }
    }.getOrDefault(emptyList())
}

/** Plays a song from a file or an https address while this is on screen. */
@Composable
fun PlaySong(source: String, loop: Boolean = true) {
    DisposableEffect(source) {
        val player = if (source.isEmpty()) null else runCatching {
            MediaPlayer().apply {
                setDataSource(source); isLooping = loop
                setOnPreparedListener { it.start() }
                prepareAsync()
            }
        }.getOrNull()
        onDispose { player?.release() }
    }
}

@Composable
fun SongSearch(onPick: (Track) -> Unit, close: () -> Unit) {
    var word by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(listOf<Track>()) }
    var trying by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    PlaySong(trying)
    AlertDialog(onDismissRequest = close, containerColor = Sheet, title = { Text("Online songs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(word, "Song or singer") { word = it.take(60) }
                BigButton("Search") {
                    if (word.isNotBlank()) scope.launch {
                        note = "Searching…"; found = findSongs(word.trim()); note = if (found.isEmpty()) "Nothing found." else "30 second previews from Apple Music"
                    }
                }
                Text(note, color = Dim, fontSize = 12.sp)
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    found.forEach { t ->
                        Row(Modifier.fillMaxWidth().clickable { onPick(t) }, verticalAlignment = Alignment.CenterVertically) {
                            IconButton({ trying = if (trying == t.url) "" else t.url }) { Icon(if (trying == t.url) Icons.Default.Stop else Icons.Default.PlayArrow, "Listen", tint = Pop) }
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                Text(t.title, color = Color.White, maxLines = 1)
                                Text(t.artist, color = Dim, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Close", color = Dim) } })
}

/** The song on an ID card: a small button floating over it. [who] null means my own card. */
@Composable
fun BoxScope.CardSong(who: String?) {
    var song by remember(who) { mutableStateOf("" to "") }
    var playing by remember(who) { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(who) { if (Cloud.on && (who == null || Cloud.isCloud(who))) runCatching { song = Cloud.cardSong(who.orEmpty()) } }
    if (playing) PlaySong(song.first)
    if (!Cloud.on || who != null && song.first.isEmpty()) return
    Row(Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 58.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(30.dp))
        .background(Color(0xD9200A1C)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (song.first.isNotEmpty()) IconButton({ playing = !playing }, Modifier.size(34.dp)) { Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow, "Play card song", tint = Pop) }
        else Icon(Icons.Default.MusicNote, null, Modifier.padding(6.dp).size(18.dp), tint = Pop)
        Text(if (song.first.isEmpty()) "Add song" else song.second, Modifier.widthIn(max = 150.dp).clickable(enabled = who == null) { picking = true }.padding(vertical = 8.dp).padding(end = 10.dp),
            color = Color.White, fontSize = 12.sp, maxLines = 1)
    }
    if (picking) SongSearch({ t ->
        picking = false; playing = false
        scope.launch { runCatching { Cloud.setCardSong(t.url, t.title); song = t.url to t.title } }
    }) { picking = false }
}
