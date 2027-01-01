package com.moments.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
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

internal val instagram = Regex("instagram\\.com/(?:[A-Za-z0-9_.]+/)?(p|reel|reels|tv)/([A-Za-z0-9_-]+)")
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
    var play by remember(link) { mutableStateOf(true) }
    Box(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x33000000))) {
        if (m != null && play) {
            val kind = if (m.groupValues[1] == "p") "p" else "reel"
            val screen = LocalView.current
            var onScreen by remember(link) { mutableStateOf(false) }
            // Plays by itself while the card is in the middle of the screen, like any video in a feed.
            Box(Modifier.onGloballyPositioned { val y = it.positionInWindow().y + it.size.height / 2f; onScreen = y > screen.height * 0.15f && y < screen.height * 0.85f }) {
                if (onScreen) Player("https://www.instagram.com/$kind/${m.groupValues[2]}/", link)
                else Box(Modifier.fillMaxWidth().height(480.dp).background(Color.Black), contentAlignment = Alignment.Center) {
                    rememberPhoto(rememberCover(link))?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Icon(Icons.Default.PlayCircle, null, Modifier.size(52.dp), tint = Pop)
                }
            }
        } else Column(Modifier.fillMaxWidth().clickable { if (m != null) play = true else open(ctx, link) }.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.PlayCircle, null, Modifier.size(52.dp), tint = Pop)
            Text(if (m != null) "Instagram • tap to play" else "Open link", color = Color.White)
        }
        Text("Moments ✦", Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0x99120717), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp), color = Pop, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

private fun WebSettings.likeBrowser() {
    javaScriptEnabled = true
    domStorageEnabled = true
    mediaPlaybackRequiresUserGesture = false
    // Instagram gives in-app web views less than it gives the browser.
    userAgentString = userAgentString.replace("; wv", "").replace(Regex("Version/\\S+ "), "")
}

/** Keeps only the video, filling the card. When there is none yet, presses the page's own play button. Nothing is saved. */
private const val ONLY_VIDEO = """(function(){var v=document.querySelector('video');
if(!v){var b=document.querySelector('[aria-label="Play"],.PlayButtonSprite,.EmbeddedMediaImage');if(b)(b.closest('[role=button],button,div')||b).click();return 'none'}
if(!v.dataset.m){v.dataset.m='1';var s=document.createElement('style');
s.textContent='body *{visibility:hidden!important}video{visibility:visible!important;position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;object-fit:contain!important;background:#000!important;z-index:2147483647!important}*{transform:none!important;filter:none!important}';
document.head.appendChild(s);v.loop=true;v.muted=false;v.play().catch(function(){v.muted=true;v.play()});
v.addEventListener('click',function(){if(v.muted){v.muted=false}else if(v.paused){v.play()}else{v.pause()}})}
return 'ok'})()"""

/** Tries Instagram's embed first, then the reel's own page; if neither gives a video, shows the cover. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Player(url: String, link: String) {
    val ctx = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var state by remember(url) { mutableStateOf("loading") }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        // No sound carries on after leaving the app.
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) web?.onPause() else if (e == Lifecycle.Event.ON_RESUME) web?.onResume() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    LaunchedEffect(url) {
        var tries = 0
        while (state != "refused") {
            delay(500)
            web?.evaluateJavascript(ONLY_VIDEO) { if (it == "\"ok\"") state = "playing" }
            tries++
            if (state == "loading" && tries == 12) web?.loadUrl(url)
            if (state == "loading" && tries == 26) state = "refused"
        }
    }
    Box(Modifier.fillMaxWidth().height(480.dp).background(Color.Black), contentAlignment = Alignment.Center) {
        if (state != "refused") {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                WebView(c).apply {
                    settings.likeBrowser()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                            request.url.scheme != "https" || request.url.host?.endsWith("instagram.com") != true
                    }
                    loadUrl(url + "embed/")
                    web = this
                }
            }, onRelease = { web = null; it.destroy() })
            if (state == "loading") Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Pop) }
        } else {
            Preview(url + "embed/")
            Box(Modifier.matchParentSize().clickable { open(ctx, link) }, contentAlignment = Alignment.BottomCenter) {
                Text("Instagram keeps this one in its app ↗", Modifier.padding(10.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xE6120717))
                    .padding(horizontal = 16.dp, vertical = 8.dp), color = Pop, fontSize = 12.sp)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun Preview(url: String) {
    AndroidView(modifier = Modifier.fillMaxWidth().height(480.dp), factory = { c ->
        WebView(c).apply {
            settings.likeBrowser()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            }
            loadUrl(url)
        }
    }, onRelease = { it.destroy() })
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
        JSONObject().put("id", e.id).put("n", e.title).put("w", e.where).put("h", e.host).put("on", e.online).put("v", e.video).put("p", e.open).toString().toByteArray(),
        Base64.URL_SAFE or Base64.NO_WRAP)

    fun parseEvent(text: String): Event? = runCatching {
        val data = Regex("moments://event\\?d=([A-Za-z0-9_=-]{1,2000})").find(text)!!.groupValues[1]
        val o = JSONObject(String(Base64.decode(data, Base64.URL_SAFE)))
        Event(o.getString("id").take(20), o.getString("n").take(60), o.optBoolean("on", true), o.optString("w").take(200), o.optString("h").take(24), video = o.optBoolean("v"), open = o.optBoolean("p", true))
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
        AlertDialog(onDismissRequest = { Inbox.event = null }, containerColor = Sheet, title = { Text("Group invite") },
            text = { Text("${e.title}\n${e.icon} ${e.kind}\nHosted by ${e.host}") },
            confirmButton = { TextButton({ store.addEvent(e); Inbox.event = null; go("events") }) { Text("Save", color = Pop) } },
            dismissButton = { TextButton({ Inbox.event = null }) { Text("Ignore", color = Dim) } })
    }
}

/** A call room nobody can guess. The free MiroTalk service opens it in the browser, with no account. */
private fun newRoom(video: Boolean): String {
    val abc = "abcdefghjkmnpqrstuvwxyz23456789"
    val random = java.security.SecureRandom()
    val code = String(CharArray(16) { abc[random.nextInt(abc.length)] })
    return "https://p2p.mirotalk.com/join?room=Moments-$code&audio=1&video=${if (video) 1 else 0}&screen=0&notify=0"
}

private fun join(ctx: Context, e: Event, name: String) =
    open(ctx, if (e.where.startsWith("https://p2p.mirotalk.com/")) e.where + "&name=" + Uri.encode(name.ifBlank { "Guest" }) else e.where)

private fun invite(ctx: Context, e: Event) = sharePlan(ctx,
    "${e.icon} Join \"${e.title}\" (${e.kind}) on Moments\n${e.where}\n\nTo save it in Moments, copy this message and use Events > Paste a link:\n${Inbox.eventLink(e)}")

@Composable
fun Events(store: Store, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var creating by remember { mutableStateOf(false) }
    var pasting by remember { mutableStateOf(false) }
    var made by remember { mutableStateOf<Event?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopBar("Events", onBack) { IconButton({ creating = true }) { Icon(Icons.Default.Add, "New group", tint = Pop) } }
        TextButton({ pasting = true }) { Text("Paste a link", color = Pop) }
        if (store.events.isEmpty()) Text("No groups yet. Tap + to create one.", color = Dim)
        store.events.forEach { e ->
            Column(Modifier.fillMaxWidth().glass(22).padding(16.dp)) {
                Text("${e.icon} ${e.kind} • ${if (e.open) "Public" else "Private"}", color = Pop, fontSize = 12.sp)
                Text(e.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(if (e.mine) "You" else e.host, color = Dim, fontSize = 13.sp)
                if (!e.online && e.where.isNotEmpty()) Text(e.where, color = Color.White, fontSize = 13.sp)
                Row {
                    if (e.online && e.where.startsWith("https://")) TextButton({ join(ctx, e, store.card.name) }) { Text("Join", color = Pop) }
                    if (e.open || e.mine) TextButton({ invite(ctx, e) }) { Text("Send link", color = Pop) }
                    Spacer(Modifier.weight(1f))
                    TextButton({ store.removeEvent(e) }) { Text("Remove", color = Dim) }
                }
            }
        }
        Text("Anyone who has a call link can join, so send private ones only to people you trust. Meet ups: choose public places and tell a friend where you are going.", color = Dim, fontSize = 12.sp)
    }
    if (creating) {
        var type by remember { mutableStateOf(0) }
        var private by remember { mutableStateOf(false) }
        var title by remember { mutableStateOf("") }
        var place by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { creating = false }, containerColor = Sheet, title = { Text("New group") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Field(title, "Group name") { title = it.take(60) }
                    Choices(listOf("Voice", "Video", "Meet up"), type) { type = it }
                    Choices(listOf("Public", "Private"), if (private) 1 else 0) { private = it == 1 }
                    if (type == 2) Field(place, "Public place") { place = it.take(200) }
                    Text(if (private) "Only people you send the link to." else if (Cloud.on) "Everyone on Moments can see it." else "People near you can also see it.", color = Dim, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton({
                    if (title.isNotBlank()) {
                        val e = Event("${store.uid}${System.currentTimeMillis() % 100_000_000}", title.trim(), type != 2,
                            if (type == 2) place.trim() else newRoom(type == 1), store.card.name, true, type == 1, !private)
                        store.addEvent(e); Link.shareEvent(e); creating = false; made = e
                    }
                }) { Text("Create", color = Pop) }
            },
            dismissButton = { TextButton({ creating = false }) { Text("Cancel", color = Dim) } })
    }
    made?.let { e ->
        AlertDialog(onDismissRequest = { made = null }, containerColor = Sheet, title = { Text("Group ready ✦") },
            text = { Text("${e.title}\n${e.icon} ${e.kind}" + if (e.online) "\n\n${e.where}" else "") },
            confirmButton = { TextButton({ invite(ctx, e) }) { Text("Send link", color = Pop) } },
            dismissButton = {
                Row {
                    if (e.online) TextButton({ join(ctx, e, store.card.name) }) { Text("Join now", color = Pop) }
                    TextButton({ made = null }) { Text("Done", color = Dim) }
                }
            })
    }
    if (pasting) {
        var raw by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pasting = false }, containerColor = Sheet, title = { Text("Paste a group link") },
            text = { OutlinedTextField(raw, { raw = it.take(3000) }, Modifier.fillMaxWidth(), maxLines = 5) },
            confirmButton = { TextButton({ Inbox.parseEvent(raw)?.let { store.addEvent(it); pasting = false } }) { Text("Add", color = Pop) } })
    }
}

fun shareOut(ctx: Context, photo: String, text: String) {
    runCatching {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.trim())
        if (photo.isNotEmpty()) {
            val f = File(File(ctx.cacheDir, "share").apply { mkdirs() }, "post.jpg")
            File(photo).copyTo(f, true)
            i.setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, androidx.core.content.FileProvider.getUriForFile(ctx, "com.moments.app.files", f))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(i, "Share post"))
    }
}
