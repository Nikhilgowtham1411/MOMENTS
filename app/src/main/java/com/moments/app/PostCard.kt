package com.moments.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

fun ago(at: Long): String {
    if (at < 1_000_000_000_000L) return "example"
    val m = (System.currentTimeMillis() - at) / 60_000
    return if (m < 1) "now" else if (m < 60) "${m}m ago" else if (m < 1440) "${m / 60}h ago" else "${m / 1440}d ago"
}

@Composable
private fun Pill(icon: ImageVector, label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(50)).background(if (on) Color(0x40FF6F91) else Panel).clickable(onClick = onClick).height(42.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(icon, label.ifEmpty { "Action" }, Modifier.size(20.dp), tint = if (on) Rose else Color.White)
        if (label.isNotEmpty()) Text(label, Modifier.padding(start = 6.dp), color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun PostFace(store: Store, post: Post) {
    val card = if (post.mine) store.card else store.peers[post.authorId]?.card
    Box(Modifier.size(46.dp).border(2.dp, Color(0xFFFF6F91), CircleShape).padding(4.dp).clip(CircleShape)) {
        if (card != null) Avatar(card.copy(ring = false, shape = 0), 38)
        else rememberPhoto(post.photo.substringBefore('|'))?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** A pile of photos: swipe the front one away and it goes to the back while the next comes forward. */
@Composable
private fun Deck(photos: List<String>, onFull: (String) -> Unit) {
    val count = photos.size
    var index by remember(photos) { mutableStateOf(0) }
    val offset = remember(photos) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    // The frame takes the shape of the first photo; the others are shown whole inside it.
    val first = rememberPhoto(photos[0])
    val ratio = first?.let { (it.width.toFloat() / it.height).coerceIn(0.66f, 1.5f) } ?: 0.8f
    val swipe = if (count < 2) Modifier else Modifier.pointerInput(photos) {
        fun release() {
            scope.launch {
                if (abs(offset.value) > size.width / 5) {
                    offset.animateTo(sign(offset.value) * size.width * 1.15f, tween(170))
                    index = (index + 1) % count
                    offset.snapTo(0f)
                } else offset.animateTo(0f, spring(dampingRatio = 0.7f))
            }
        }
        detectHorizontalDragGestures(onDragEnd = { release() }, onDragCancel = { release() }) { change, amount ->
            change.consume()
            scope.launch { offset.snapTo(offset.value + amount) }
        }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(ratio).padding(if (count > 1) 10.dp else 0.dp).then(swipe)) {
        for (depth in minOf(count, 3) - 1 downTo 0) {
            val n = (index + depth) % count
            key(n) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    if (depth == 0) {
                        translationX = offset.value
                        rotationZ = offset.value / 55f
                    } else {
                        val d = depth - (abs(offset.value) / size.width).coerceIn(0f, 1f)
                        rotationZ = d * if (depth % 2 == 1) -4f else 4f
                        scaleX = 1f - d * 0.02f
                        scaleY = scaleX
                    }
                }.clip(RoundedCornerShape(26.dp)).background(Color(0xFF2C1433)).clickable { onFull(photos[n]) }) {
                    rememberPhoto(photos[n])?.let {
                        Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.3f)
                        Image(it, "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
            }
        }
        if (count > 1) Text("▣ ${index + 1}/$count", Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color(0x99120717), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 5.dp), color = Color.White, fontSize = 12.sp)
        Box(Modifier.align(Alignment.BottomEnd).padding(12.dp).size(36.dp).background(Color(0x99120717), CircleShape).clickable { onFull(photos[index % count]) }, contentAlignment = Alignment.Center) {
            Icon(Glyphs.Full, "Full view", Modifier.size(20.dp), tint = Color.White)
        }
    }
}

@Composable
fun PostCard(store: Store, post: Post, onPerson: (String) -> Unit) {
    var sending by remember { mutableStateOf(false) }
    var talking by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf<String?>(null) }
    val photos = post.photo.split("|").filter { it.isNotEmpty() }
    val comments = store.comments[store.key(post)].orEmpty()
    val saved = store.key(post) in store.saved

    fun like() {
        val i = store.posts.indexOfFirst { it.id == post.id && it.authorId == post.authorId }
        if (i < 0) return
        val old = store.posts[i]
        store.posts[i] = old.copy(liked = !old.liked, likes = (old.likes + if (old.liked) -1 else 1).coerceAtLeast(0))
        store.savePosts()
        if (!old.mine) Link.like(old.authorId, old.id, !old.liked)
    }

    Column(Modifier.fillMaxWidth().glass(30).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PostFace(store, post)
            Column(Modifier.weight(1f).padding(start = 10.dp).clickable(enabled = post.authorId != "sample") { onPerson(if (post.mine) "" else post.authorId) }) {
                Text(if (post.mine) store.card.name else post.author, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${ago(post.id)} · ${if (post.authorId == "sample") "Sample" else "Public"}", color = Dim, fontSize = 12.sp)
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (post.mine) "Delete" else "Hide") }, {
                        menu = false
                        if (post.mine) { store.removePost(post); Link.unshare(post.id) } else store.hidePost(post)
                    })
                    if (Cloud.isCloud(post.authorId)) DropdownMenuItem({ Text("Report") }, { menu = false; Cloud.report(post); store.hidePost(post) })
                }
            }
        }
        if (post.link.isNotEmpty()) LinkCard(post.link)
        if (photos.isNotEmpty()) Deck(photos) { full = it }
        if (post.text.isNotEmpty()) Text(post.text, color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(if (post.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "${post.likes}", post.liked, Modifier.weight(1f), ::like)
            Pill(Glyphs.Talk, "${comments.size}", false, Modifier.weight(1f)) { talking = true }
            Pill(Glyphs.Send, "Send", false, Modifier.weight(1.2f)) { sending = true }
            Pill(Glyphs.Keep, "", saved) { store.toggleSaved(post) }
        }
    }

    if (sending) SendToChat(store, post) { sending = false }
    if (talking) {
        var text by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { talking = false }, containerColor = Sheet, title = { Text("Comments") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (comments.isEmpty()) Text("No comments yet.", color = Dim)
                    comments.forEach { Text("${it.name}: ${it.text}", color = Color.White) }
                    OutlinedTextField(text, { text = it.take(200) }, Modifier.fillMaxWidth(), placeholder = { Text("Add a comment") })
                    if (note.isNotEmpty()) Text(note, color = Rose, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton({
                    if (text.isNotBlank()) {
                        if (Link.comment(post, text.trim())) text = "" else note = if (post.authorId == "sample") "This is a sample post." else "The author is out of range."
                    }
                }) { Text("Post", color = Pop) }
            },
            dismissButton = { TextButton({ talking = false }) { Text("Close", color = Dim) } })
    }
    full?.let { path ->
        Dialog({ full = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { full = null }, contentAlignment = Alignment.Center) {
                rememberPhoto(path)?.let { Image(it, "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
        }
    }
}
