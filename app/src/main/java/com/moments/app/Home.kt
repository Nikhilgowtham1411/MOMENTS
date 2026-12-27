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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun Tile(title: String, sub: String, icon: ImageVector, a: Color, b: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(a, b))).clickable(onClick = onClick).padding(16.dp)) {
        Icon(icon, null, tint = Color.White)
        Spacer(Modifier.height(14.dp))
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
fun Home(store: Store, onMovie: () -> Unit, onNearby: () -> Unit, onActivity: () -> Unit, onPerson: (String) -> Unit) {
    var building by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TopBar("Moments") { Bell(store, onActivity) } }
        item { Tile("Movie", "Find company for today's show", Icons.Default.Movie, Color(0xFFD98A1F), Color(0xFFC8425A), Modifier.fillMaxWidth(), onMovie) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("Events", "Coming soon", Icons.Default.Celebration, Color(0xFF6B45C6), Color(0xFF3A2A78), Modifier.weight(1f)) { building = "Events" }
                Tile("Travel", "Coming soon", Icons.Default.Train, Color(0xFF1F7F86), Color(0xFF174260), Modifier.weight(1f)) { building = "Travel" }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Nearby now", Modifier.weight(1f), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                TextButton(onNearby) { Text("See all", color = Pop) }
            }
        }
        items(samplePeople.filter { it.name !in store.blocked }, key = { it.name }) { PersonRow(it.name, "~${it.km} km • sample profile", it.card) { onPerson(it.name) } }
    }
    building?.let { title ->
        AlertDialog(onDismissRequest = { building = null }, containerColor = Panel,
            confirmButton = { TextButton({ building = null }) { Text("Got it", color = Pop) } },
            title = { Text("$title is still being built") },
            text = { Text("Under process. Safety precautions when meeting people:\n\n• Meet only in public places\n• Tell a friend where you are going\n• Never share OTP, ticket QR, PNR or home address\n• Don't send money to anyone\n• Leave and report if you feel unsafe") })
    }
}

@Composable
fun Feed(store: Store, onActivity: () -> Unit, onPerson: (String) -> Unit) {
    var writing by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { TopBar("Moments") { Bell(store, onActivity) } }
        item { BigButton("+ New moment") { writing = true } }
        items(store.posts.filter { it.author !in store.blocked }, key = { it.id }) { PostCard(store, it, onPerson) }
    }
    if (writing) NewPost(store) { writing = false }
}

@Composable
private fun NewPost(store: Store, close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) photo = store.keep(u, "post") }
    AlertDialog(onDismissRequest = close, containerColor = Panel,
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
                    store.posts.add(0, Post(System.currentTimeMillis(), store.card.name, text.trim(), photo, mine = true))
                    store.savePosts(); close()
                }
            }) { Text("Post", color = Pop) }
        },
        dismissButton = { TextButton(close) { Text("Cancel", color = Dim) } })
}

@Composable
fun PostCard(store: Store, post: Post, onPerson: (String) -> Unit) {
    fun change(f: (Post) -> Post?) {
        val i = store.posts.indexOfFirst { it.id == post.id }
        if (i < 0) return
        val n = f(store.posts[i])
        if (n == null) store.posts.removeAt(i) else store.posts[i] = n
        store.savePosts()
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel).padding(14.dp)) {
        Text(if (post.mine) store.card.name else post.author, Modifier.clickable { onPerson(if (post.mine) "" else post.author) }, color = Pop, fontWeight = FontWeight.Bold)
        if (post.text.isNotEmpty()) Text(post.text, Modifier.padding(top = 6.dp), color = Color.White)
        rememberPhoto(post.photo)?.let { Image(it, null, Modifier.padding(top = 8.dp).fillMaxWidth().height(220.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ if (!post.liked) store.notify("You liked a post by ${post.author}"); change { it.copy(liked = !it.liked, likes = it.likes + if (it.liked) -1 else 1) } }) {
                Icon(if (post.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like", tint = if (post.liked) Rose else Dim)
            }
            Text("${post.likes}", color = Dim)
            Spacer(Modifier.weight(1f))
            TextButton({ change { null } }) { Text(if (post.mine) "Delete" else "Hide", color = Dim) }
        }
    }
}
