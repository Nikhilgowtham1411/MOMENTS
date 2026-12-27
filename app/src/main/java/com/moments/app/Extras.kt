package com.moments.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.File

private val instagram = Regex("instagram\\.com/(?:[A-Za-z0-9_.]+/)?(p|reel|reels|tv)/([A-Za-z0-9_-]+)")
private val anyLink = Regex("https://\\S+")

private fun open(ctx: Context, url: String) {
    if (url.startsWith("https://")) runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** An Instagram post or reel plays inside the app through Instagram's own embed, so nothing is downloaded. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LinkCard(link: String) {
    val ctx = LocalContext.current
    val m = instagram.find(link)
    var play by remember(link) { mutableStateOf(false) }
    Box(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x33000000))) {
        if (m != null && play) {
            val url = "https://www.instagram.com/${if (m.groupValues[1] == "p") "p" else "reel"}/${m.groupValues[2]}/embed"
            AndroidView(modifier = Modifier.fillMaxWidth().height(480.dp), factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                    }
                    loadUrl(url)
                }
            }, onRelease = { it.destroy() })
        } else Column(Modifier.fillMaxWidth().clickable { if (m != null) play = true else open(ctx, link) }.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.PlayCircle, null, Modifier.size(52.dp), tint = Pop)
            Text(if (m != null) "Instagram • tap to play" else "Open link", color = Color.White)
        }
        Text("Moments ✦", Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0x99120717), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp), color = Pop, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

/** Things other apps send to Moments: a shared link or photo, or an event link. */
object Inbox {
    var link by mutableStateOf("")
    var photo by mutableStateOf("")
    var event by mutableStateOf<Event?>(null)

    fun read(ctx: Context, intent: Intent?, store: Store) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_VIEW) event = parseEvent(intent.dataString.orEmpty())
        if (intent.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        @Suppress("DEPRECATION") val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        val e = parseEvent(text)
        if (e != null) event = e
        else if (stream != null && stream.scheme == "content") photo = store.keep(stream, "post")
        else link = anyLink.find(text)?.value.orEmpty()
    }

    fun eventLink(e: Event) = "moments://event?d=" + Base64.encodeToString(
        JSONObject().put("id", e.id).put("n", e.title).put("w", e.where).put("tm", e.time).put("h", e.host).toString().toByteArray(),
        Base64.URL_SAFE or Base64.NO_WRAP)

    fun parseEvent(text: String): Event? = runCatching {
        val data = Regex("moments://event\\?d=([A-Za-z0-9_=-]{1,2000})").find(text)!!.groupValues[1]
        val o = JSONObject(String(Base64.decode(data, Base64.URL_SAFE)))
        Event(o.getString("id").take(20), o.getString("n").take(60), true, o.optString("w").take(200), o.optString("tm").take(40), o.optString("h").take(24))
    }.getOrNull()
}

/** Asks what to do with whatever was just shared into the app. */
@Composable
fun SharedIn(store: Store, go: (String) -> Unit) {
    val link = Inbox.link
    val photo = Inbox.photo
    if (link.isNotEmpty() || photo.isNotEmpty()) {
        var text by remember(link, photo) { mutableStateOf("") }
        fun close() { Inbox.link = ""; Inbox.photo = "" }
        AlertDialog(onDismissRequest = ::close, containerColor = Sheet, title = { Text("Post to Moments") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(text, { text = it.take(280) }, Modifier.fillMaxWidth(), placeholder = { Text("Say something") })
                    if (link.isNotEmpty()) Text(link, color = Dim, fontSize = 12.sp, maxLines = 2)
                    rememberPhoto(photo)?.let { Image(it, null, Modifier.padding(top = 8.dp).size(160.dp), contentScale = ContentScale.Crop) }
                }
            },
            confirmButton = {
                TextButton({
                    val post = Post(System.currentTimeMillis(), store.card.name, text.trim(), photo, mine = true, link = link)
                    store.posts.add(0, post); store.savePosts(); Link.share(post); close(); go("home")
                }) { Text("Post", color = Pop) }
            },
            dismissButton = { TextButton(::close) { Text("Cancel", color = Dim) } })
    }
    Inbox.event?.let { e ->
        AlertDialog(onDismissRequest = { Inbox.event = null }, containerColor = Sheet, title = { Text("Event invite") },
            text = { Text("${e.title}\n${e.time}\nHosted by ${e.host}") },
            confirmButton = { TextButton({ store.addEvent(e); Inbox.event = null; go("events") }) { Text("Save", color = Pop) } },
            dismissButton = { TextButton({ Inbox.event = null }) { Text("Ignore", color = Dim) } })
    }
}

@Composable
fun Events(store: Store, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var creating by remember { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopBar("Events", onBack) { IconButton({ creating = true }) { Icon(Icons.Default.Add, "New event", tint = Pop) } }
        TextButton({ pasting = true }) { Text("Paste an event link", color = Pop) }
        if (store.events.isEmpty()) Text("No events yet. Tap + to create one.", color = Dim)
        store.events.forEach { e ->
            Column(Modifier.fillMaxWidth().glass(22).padding(16.dp)) {
                Text(if (e.online) "🌐 Online" else "📍 Offline", color = Pop, fontSize = 12.sp)
                Text(e.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("${e.time} • ${if (e.mine) "You" else e.host}", color = Dim, fontSize = 13.sp)
                if (e.where.isNotEmpty()) Text(e.where, color = Color.White, fontSize = 13.sp)
                Row {
                    if (e.online && e.where.startsWith("https://")) TextButton({ open(ctx, e.where) }) { Text("Join", color = Pop) }
                    if (e.online) TextButton({ sharePlan(ctx, "Join \"${e.title}\" (${e.time}) on Moments.\n${e.where}\n\nCopy this whole message and use Events > Paste an event link:\n${Inbox.eventLink(e)}") }) { Text("Send link", color = Pop) }
                    Spacer(Modifier.weight(1f))
                    TextButton({ store.removeEvent(e) }) { Text("Remove", color = Dim) }
                }
            }
        }
        Text("Offline events: meet only in public places and tell a friend where you are going.", color = Dim, fontSize = 12.sp)
    }
    if (creating) {
        var online by remember { mutableStateOf(true) }
        var title by remember { mutableStateOf("") }
        var where by remember { mutableStateOf("") }
        var time by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { creating = false }, containerColor = Sheet, title = { Text("New event") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Choices(listOf("Online", "Offline"), if (online) 0 else 1) { online = it == 0 }
                    Field(title, "Event name") { title = it.take(60) }
                    Field(where, if (online) "Meeting link (https://…)" else "Public place") { where = it.take(200) }
                    Field(time, "Date and time") { time = it.take(40) }
                }
            },
            confirmButton = {
                TextButton({
                    if (title.isNotBlank() && time.isNotBlank()) {
                        val e = Event("${store.uid}${System.currentTimeMillis() % 100_000_000}", title.trim(), online, where.trim(), time.trim(), store.card.name, true)
                        store.addEvent(e); Link.shareEvent(e); creating = false
                    }
                }) { Text("Create", color = Pop) }
            },
            dismissButton = { TextButton({ creating = false }) { Text("Cancel", color = Dim) } })
    }
    if (pasting) {
        var raw by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pasting = false }, containerColor = Sheet, title = { Text("Paste event link") },
            text = { OutlinedTextField(raw, { raw = it.take(3000) }, Modifier.fillMaxWidth(), maxLines = 5) },
            confirmButton = { TextButton({ Inbox.parseEvent(raw)?.let { store.addEvent(it); pasting = false } }) { Text("Add", color = Pop) } })
    }
}

@Composable
fun StoryRow(store: Store) {
    var viewing by remember { mutableStateOf<Story?>(null) }
    var adding by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        @Composable
        fun ring(label: String, photo: String, onClick: () -> Unit) {
            Column(Modifier.width(76.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(70.dp).border(2.dp, Pop, CircleShape).padding(4.dp).clip(CircleShape).background(Panel), contentAlignment = Alignment.Center) {
                    val img = rememberPhoto(photo)
                    if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Default.Add, "Add story", tint = Pop)
                }
                Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1)
            }
        }
        ring("Add story", "") { adding = true }
        store.stories.filter { it.authorId !in store.blocked }.forEach { s ->
            key(s.authorId, s.id) { ring(if (s.mine) "You" else s.author, s.photo) { viewing = s } }
        }
    }
    viewing?.let { StoryView(store, it) { viewing = null } }
    if (adding) NewStory(store) { adding = false }
}

/** Full screen 9:21 story with its song. */
@Composable
private fun StoryView(store: Store, story: Story, close: () -> Unit) {
    DisposableEffect(story) {
        val player = if (story.song.isEmpty()) null else runCatching {
            MediaPlayer().apply { setDataSource(story.song); isLooping = true; prepare(); start() }
        }.getOrNull()
        onDispose { player?.release() }
    }
    LaunchedEffect(story) { delay(12_000); close() }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = close), contentAlignment = Alignment.Center) {
            rememberPhoto(story.photo)?.let { Image(it, "Story", Modifier.aspectRatio(9f / 21f), contentScale = ContentScale.Crop) }
            Text(story.author + if (story.song.isNotEmpty()) "  ♪" else "", Modifier.align(Alignment.TopStart).padding(20.dp), color = Color.White, fontWeight = FontWeight.Bold)
            if (story.mine) TextButton({ store.removeStory(story); close() }, Modifier.align(Alignment.BottomCenter)) { Text("Delete story", color = Rose) }
        }
    }
}

@Composable
private fun NewStory(store: Store, close: () -> Unit) {
    var photo by remember { mutableStateOf("") }
    var song by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) photo = store.keep(u, "story") }
    val pickSong = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) {
            song = store.keep(u, "song")
            note = if (File(song).length() > 4_000_000) "Song is over 4 MB: it plays on your phone only." else ""
        }
    }
    AlertDialog(onDismissRequest = close, containerColor = Sheet, title = { Text("New story") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                rememberPhoto(photo)?.let { Image(it, null, Modifier.height(220.dp).aspectRatio(9f / 21f).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop) }
                TextButton({ pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(if (photo.isEmpty()) "Choose photo" else "Change photo", color = Pop) }
                TextButton({ pickSong.launch("audio/*") }) { Text(if (song.isEmpty()) "Add song" else "Song added ✓", color = Pop) }
                if (note.isNotEmpty()) Text(note, color = Dim, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton({
                if (photo.isNotEmpty()) {
                    val s = Story(System.currentTimeMillis(), store.uid, store.card.name, photo, song, true)
                    store.addStory(s); Link.shareStory(s); close()
                }
            }) { Text("Share", color = Pop) }
        },
        dismissButton = { TextButton(close) { Text("Cancel", color = Dim) } })
}

/** Sends a post into one of the accepted chats. */
@Composable
fun SendToChat(store: Store, post: Post, close: () -> Unit) {
    val ids = store.accepted.filter { it in Link.online }
    AlertDialog(onDismissRequest = close, containerColor = Sheet, title = { Text("Send to") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (ids.isEmpty()) Text("Nobody from your chats is in range right now.", color = Dim)
                ids.forEach { id ->
                    TextButton({ Link.chat(id, "Post by ${if (post.mine) store.card.name else post.author}: ${post.text}", post.photo, post.link); close() }) { Text(store.nameOf(id), color = Pop) }
                }
            }
        },
        confirmButton = { TextButton(close) { Text("Close", color = Dim) } })
}
