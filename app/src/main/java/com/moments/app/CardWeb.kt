package com.moments.app

import android.annotation.SuppressLint
import android.app.Activity
import android.net.Uri
import android.util.Base64
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

private fun hex(c: Long) = "#%06X".format(c and 0xFFFFFF)

/** Small copies of the photos in [posts], for the grid on the ID card. */
private fun thumbs(ctx: android.content.Context, posts: List<Post>): String = org.json.JSONArray(posts.take(30).map { post ->
    val picture = post.photo.split("|").firstOrNull { it.isNotEmpty() }.let { it ?: Covers.cached(ctx, post.link).ifEmpty { null } }?.let { loadBitmap(it, 360) }?.let { bitmap ->
        val out = java.io.ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 78, out)
        "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.orEmpty()
    // Shared links have no photo of their own; the card draws a tile for them.
    JSONObject().put("id", "${post.id}").put("img", picture).put("link", post.link.isNotEmpty()).put("text", post.text.take(40))
}).toString()

/** The card editor (assets/card.html). With [who] set it shows another person's card, read only. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CardWeb(store: Store, who: Person?, onCreate: () -> Unit = {}, design: String = "", onActivity: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var files by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var editing by remember { mutableStateOf(false) }
    var changingId by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf<Long?>(null) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        files?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(if (r.resultCode == Activity.RESULT_OK) Activity.RESULT_OK else r.resultCode, r.data))
        files = null
    }
    // While the editor is open, Back closes the editor before it leaves the screen.
    BackHandler(editing) { web?.evaluateJavascript("window.__moments.back()", null) }
    DisposableEffect(Unit) { onDispose { files?.onReceiveValue(null); web?.destroy(); web = null } }

    val url = remember {
        val b = Uri.parse("https://appassets.androidplatform.net/assets/card.html").buildUpon()
        if (who == null) b.appendQueryParameter("name", store.card.name)
            .appendQueryParameter("c1", hex(store.card.bgColors[0])).appendQueryParameter("c2", hex(store.card.bgColors[1])).appendQueryParameter("c3", hex(store.card.bgColors[2]))
            .appendQueryParameter("following", "${store.following.size}").appendQueryParameter("met", "${store.met}")
        else b.appendQueryParameter("who", who.name).appendQueryParameter("name", who.name).appendQueryParameter("vibe", who.card.vibe).appendQueryParameter("tags", who.card.tags)
            .appendQueryParameter("c1", hex(who.card.bgColors[0])).appendQueryParameter("c2", hex(who.card.bgColors[1])).appendQueryParameter("c3", hex(who.card.bgColors[2]))
        b.build().toString()
    }

    // A post added or deleted shows on the card at once.
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(store.posts.size) {
        web?.evaluateJavascript("window.__moments&&window.__moments.refresh()", null)
        // Covers of shared reels arrive one by one and fill their tiles.
        store.posts.toList().filter { (if (who == null) it.mine else it.authorId == who.id) && it.photo.isEmpty() && it.link.isNotEmpty() }.take(30).forEach {
            if (Covers.cached(app, it.link).isEmpty() && Covers.get(app, it.link).isNotEmpty()) web?.evaluateJavascript("window.__moments&&window.__moments.refresh()", null)
        }
    }

    AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx)).build()
        WebView(ctx).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setSupportZoom(false)
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = loader.shouldInterceptRequest(request.url)
                // The bridge below must only ever see the bundled page.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun onPageFinished(view: WebView, url: String) {
                    // A song chosen earlier fills the card's music box if it is still empty.
                    CoroutineScope(Dispatchers.Main).launch {
                        runCatching {
                            if (!Cloud.on || who != null && !Cloud.isCloud(who.id)) return@launch
                            val (song, title) = Cloud.cardSong(who?.id.orEmpty())
                            if (song.isNotEmpty()) view.evaluateJavascript("window.__moments&&window.__moments.setSong(${JSONObject.quote(title)},${JSONObject.quote(song)},true)", null)
                        }
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(v: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                    files?.onReceiveValue(null)
                    files = callback
                    return runCatching { chooser.launch(params.createIntent()); true }.getOrElse { files = null; false }
                }
            }
            if (who != null) addJavascriptInterface(object {
                @JavascriptInterface fun design(): String = design
                @JavascriptInterface fun open(id: String) { post { opened = id.toLongOrNull() } }
                @JavascriptInterface fun posts(): String = thumbs(ctx, store.posts.toList().filter { it.authorId == who.id })
                @JavascriptInterface fun photo(): String = runCatching {
                    "data:image/jpeg;base64," + Base64.encodeToString(java.io.File(who.card.photo).readBytes(), Base64.NO_WRAP)
                }.getOrDefault("")
            }, "MomentsPeer")
            if (who == null) addJavascriptInterface(object {
                @JavascriptInterface fun sync(a: String, b: String, c: String, photo: String) {
                    post {
                        runCatching {
                            val colors = listOf(a, b, c).map { android.graphics.Color.parseColor(it).toLong() and 0xFFFFFFFFL }
                            val bytes = if (photo.isEmpty()) null else Base64.decode(photo.substringAfter(','), Base64.DEFAULT)
                            store.syncCard(colors, bytes)
                        }
                    }
                }
                @JavascriptInterface fun posts(): String = thumbs(ctx, store.posts.toList().filter { it.mine })
                @JavascriptInterface fun photo(): String = runCatching {
                    "data:image/jpeg;base64," + Base64.encodeToString(java.io.File(store.card.photo).readBytes(), Base64.NO_WRAP)
                }.getOrDefault("")
                @JavascriptInterface fun rename(name: String) {
                    post { val n = name.trim().take(24); if (n.isNotEmpty() && n != store.card.name) { store.saveCard(store.card.copy(name = n)); Link.hello() } }
                }
                @JavascriptInterface fun design(json: String) { runCatching { java.io.File(ctx.filesDir, "design.json").writeText(json) } }
                @JavascriptInterface fun pickSong() { post { picking = true } }
                @JavascriptInterface fun username(): String = Cloud.username()
                @JavascriptInterface fun changeId() { post { changingId = true } }
                @JavascriptInterface fun activity() { post { onActivity() } }
                @JavascriptInterface fun open(id: String) { post { opened = id.toLongOrNull() } }
                @JavascriptInterface fun create() { post { onCreate() } }
                @JavascriptInterface fun editing(on: Boolean) { post { editing = on } }
            }, "MomentsNative")
            loadUrl(url)
            web = this
        }
    })
    store.posts.firstOrNull { it.id == opened && if (who == null) it.mine else it.authorId == who.id }?.let { OpenPost(store, it) { opened = null } }
    if (changingId) ChangeId({ changingId = false }) { web?.evaluateJavascript("window.__moments.setId(${JSONObject.quote(Cloud.username())})", null) }
    if (picking) SongSearch({ t ->
        picking = false
        web?.evaluateJavascript("window.__moments.setSong(${JSONObject.quote(t.title)},${JSONObject.quote(t.url)},false)", null)
        CoroutineScope(Dispatchers.Main).launch { runCatching { Cloud.setCardSong(t.url, t.title) } }
    }) { picking = false }
}

/** One post from the card, full size, with delete for my own. */
@Composable
private fun OpenPost(store: Store, post: Post, close: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth().padding(12.dp).background(Sheet, RoundedCornerShape(30.dp)).verticalScroll(rememberScrollState()).padding(8.dp)) {
            PostCard(store, post) {}
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(close) { Text("Close", color = Dim) }
                if (post.mine) TextButton({ sure = true }) { Text("Delete post", color = Rose) }
            }
        }
    }
    if (sure) AlertDialog(onDismissRequest = { sure = false }, containerColor = Sheet, title = { Text("Delete this post?") },
        confirmButton = { TextButton({ sure = false; close(); store.removePost(post); Link.unshare(post.id) }) { Text("Delete", color = Rose) } },
        dismissButton = { TextButton({ sure = false }) { Text("Keep", color = Dim) } })
}

@Composable
private fun ChangeId(close: () -> Unit, changed: () -> Unit) {
    var id by remember { mutableStateOf(Cloud.username()) }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = close, containerColor = Sheet, title = { Text("Change my ID") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(id, { id = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '_' || c == '.' }.take(20) }, label = { Text("New ID") }, prefix = { Text("@") }, singleLine = true)
                OutlinedTextField(pass, { pass = it }, label = { Text("Your password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                Text("Next time, log in with the new ID.", color = Dim, fontSize = 12.sp)
                if (error.isNotEmpty()) Text(error, color = Rose, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton({
                busy = true
                scope.launch {
                    runCatching { Cloud.rename(id, pass) }.onSuccess { changed(); close() }.onFailure { error = it.message ?: "Could not change it" }
                    busy = false
                }
            }, enabled = !busy && id.length >= 3 && pass.isNotEmpty()) { Text("Change", color = Pop) }
        },
        dismissButton = { TextButton(close) { Text("Cancel", color = Dim) } })
}

/** Someone else's card, drawn from the design they saved, so that it looks the way they made it. */
@Composable
fun PeerCard(store: Store, person: Person) {
    var design by remember(person.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(person.id) { design = runCatching { if (Cloud.on && Cloud.isCloud(person.id)) Cloud.design(person.id) else "" }.getOrDefault("") }
    design?.let { CardWeb(store, person, design = it) {} }
}
