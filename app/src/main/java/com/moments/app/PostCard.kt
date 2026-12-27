package com.moments.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.draw.rotate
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
                }
            }
        }
        if (post.link.isNotEmpty()) LinkCard(post.link)
        if (photos.isNotEmpty()) {
            val pager = rememberPagerState { photos.size }
            Box(Modifier.fillMaxWidth().aspectRatio(0.86f)) {
                // A second sheet peeking out from behind gives the stacked-photo look.
                if (photos.size > 1) Box(Modifier.fillMaxSize().padding(10.dp).rotate(-4f).clip(RoundedCornerShape(26.dp)).background(Color(0x40FFFFFF)))
                HorizontalPager(pager, Modifier.fillMaxSize().padding(if (photos.size > 1) 8.dp else 0.dp).rotate(if (photos.size > 1) 1.2f else 0f).clip(RoundedCornerShape(26.dp))) { n ->
                    rememberPhoto(photos[n])?.let { Image(it, "Photo", Modifier.fillMaxSize().clickable { full = photos[n] }, contentScale = ContentScale.Crop) }
                }
                if (photos.size > 1) Text("▣ ${pager.currentPage + 1}/${photos.size}", Modifier.align(Alignment.TopEnd).padding(18.dp).background(Color(0x99120717), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 5.dp), color = Color.White, fontSize = 12.sp)
                Box(Modifier.align(Alignment.BottomEnd).padding(18.dp).size(36.dp).background(Color(0x99120717), CircleShape).clickable { full = photos[pager.currentPage] }, contentAlignment = Alignment.Center) {
                    Icon(Glyphs.Full, "Full view", Modifier.size(20.dp), tint = Color.White)
                }
            }
        }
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
