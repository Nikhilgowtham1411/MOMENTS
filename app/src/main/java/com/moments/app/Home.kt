package com.moments.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun Tile(title: String, sub: String, icon: ImageVector, a: Color, b: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(topStart = 40.dp, topEnd = 14.dp, bottomEnd = 40.dp, bottomStart = 14.dp)).background(Brush.linearGradient(listOf(a, b))).clickable(onClick = onClick).padding(16.dp)) {
        Icon(icon, null, tint = Color.White)
        Spacer(Modifier.height(14.dp))
        Text(title, color = Color.White, fontSize = 22.sp, fontFamily = Serif, fontWeight = FontWeight.SemiBold)
        Text(sub, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
    }
}

@Composable
fun Bell(store: Store, onClick: () -> Unit) {
    IconButton(onClick) {
        BadgedBox(badge = { if (store.unread > 0) Badge { Text("${store.unread}") } }) { Icon(Icons.Default.Notifications, "Notifications", tint = Color.White) }
    }
}

@Composable
fun Hub(store: Store, onMovie: () -> Unit, onActivity: () -> Unit, onEvents: () -> Unit, onRandom: () -> Unit) {
    var building by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TopBar("Moments") { Bell(store, onActivity) }
        Text("what's the plan today?", color = Pop, fontFamily = FontFamily.Cursive, fontSize = 26.sp)
        Tile("Movie", "Find company for today's show", Icons.Default.Movie, Color(0xFFD9704A), Color(0xFF8E2C63), Modifier.fillMaxWidth(), onMovie)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Tile("Events", "Online & offline", Icons.Default.Celebration, Color(0xFF7A3FB0), Color(0xFF34205E), Modifier.weight(1f).rotate(-2f), onEvents)
            Tile("Travel", "Coming soon", Icons.Default.Train, Color(0xFF2C7D86), Color(0xFF1B2E5C), Modifier.weight(1f).rotate(2f)) { building = "Travel" }
        }
        Tile("Random", "Search people by interests", Icons.Default.PersonSearch, Color(0xFFB03F6E), Color(0xFF3A1D55), Modifier.fillMaxWidth(), onRandom)
    }
    building?.let { title ->
        AlertDialog(onDismissRequest = { building = null }, containerColor = Sheet,
            confirmButton = { TextButton({ building = null }) { Text("Got it", color = Pop) } },
            title = { Text("$title is still being built") },
            text = { Text("Under process. Safety precautions when meeting people:\n\n• Meet only in public places\n• Tell a friend where you are going\n• Never share OTP, ticket QR, PNR or home address\n• Don't send money to anyone\n• Leave and report if you feel unsafe") })
    }
}

@Composable
fun Feed(store: Store, onActivity: () -> Unit, onPerson: (String) -> Unit, onRandom: () -> Unit) {
    var writing by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { TopBar("Home") { IconButton(onRandom) { Icon(Icons.Default.PersonSearch, "Random people", tint = Color.White) }; Bell(store, onActivity) } }
        item { StoryRow(store) }
        item { BigButton("+ Share a moment") { writing = true } }
        if (store.posts.isEmpty()) item { Text("No posts yet. Share the first one. Posts from people near you appear when both phones have Nearby live.", color = Dim) }
        items(store.posts.filter { it.authorId !in store.blocked }, key = { "${it.authorId}:${it.id}" }) { PostCard(store, it, onPerson) }
    }
    if (writing) NewPost(store) { writing = false }
}

@Composable
private fun NewPost(store: Store, close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) photo = store.keep(u, "post") }
    AlertDialog(onDismissRequest = close, containerColor = Sheet,
        title = { Text("New post") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it.take(280) }, Modifier.fillMaxWidth(), placeholder = { Text("Share a moment") }, minLines = 3)
                TextButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(if (photo.isEmpty()) "Add photo" else "Photo added ✓", color = Pop) }
            }
        },
        confirmButton = {
            TextButton({
                if (text.isNotBlank() || photo.isNotEmpty()) {
                    val post = Post(System.currentTimeMillis(), store.card.name, text.trim(), photo, mine = true)
                    store.posts.add(0, post)
                    store.savePosts(); Link.share(post); close()
                }
            }) { Text("Post", color = Pop) }
        },
        dismissButton = { TextButton(close) { Text("Cancel", color = Dim) } })
}

@Composable
fun PostCard(store: Store, post: Post, onPerson: (String) -> Unit) {
    fun like() {
        val i = store.posts.indexOfFirst { it.id == post.id && it.authorId == post.authorId }
        if (i < 0) return
        val old = store.posts[i]
        store.posts[i] = old.copy(liked = !old.liked, likes = (old.likes + if (old.liked) -1 else 1).coerceAtLeast(0))
        store.savePosts()
        if (!old.mine) Link.like(old.authorId, old.id, !old.liked)
    }
    var sending by remember { mutableStateOf(false) }
    if (sending) SendToChat(store, post) { sending = false }
    Column(Modifier.fillMaxWidth().glass(28).padding(16.dp)) {
        Text(if (post.mine) store.card.name else post.author, Modifier.clickable { onPerson(if (post.mine) "" else post.authorId) }, color = Pop, fontWeight = FontWeight.Bold)
        if (post.text.isNotEmpty()) Text(post.text, Modifier.padding(top = 6.dp), color = Color.White)
        if (post.link.isNotEmpty()) LinkCard(post.link)
        rememberPhoto(post.photo)?.let { Image(it, null, Modifier.padding(top = 8.dp).fillMaxWidth().height(320.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ like() }) {
                Icon(if (post.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like", tint = if (post.liked) Rose else Dim)
            }
            Text("${post.likes}", color = Dim)
            IconButton({ sending = true }) { Icon(Icons.AutoMirrored.Filled.Send, "Send in chat", tint = Dim) }
            Spacer(Modifier.weight(1f))
            TextButton({ if (post.mine) { store.removePost(post); Link.unshare(post.id) } else store.hidePost(post) }) { Text(if (post.mine) "Delete" else "Hide", color = Dim) }
        }
    }
}
