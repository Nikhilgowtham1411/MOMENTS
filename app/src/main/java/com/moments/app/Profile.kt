package com.moments.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/** The owner's page: photo, name, counts and everything they posted. */
@Composable
fun Profile(store: Store, onBack: () -> Unit, onCreate: () -> Unit, onCard: () -> Unit) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) { store.choosePic(store.keep(u, "me")); Link.hello() }
    }
    var renaming by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<Post?>(null) }
    val mine = store.posts.filter { it.mine }

    @Composable
    fun Count(value: Int, label: String) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$value", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(label, color = Dim, fontSize = 12.sp)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar("Profile", onBack)
        Box(Modifier.clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Avatar(store.card, 104) }
        Text(store.card.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Row {
            TextButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(if (store.pic.isEmpty()) "Add photo" else "Change photo", color = Pop) }
            TextButton({ renaming = true }) { Text("Edit name", color = Pop) }
            TextButton(onCard) { Text("My ID card", color = Pop) }
        }
        Row(Modifier.fillMaxWidth().glass(20).padding(12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Count(mine.size, "Posts"); Count(store.friends.size, "Friends"); Count(store.following.size, "Following"); Count(store.met, "Met")
        }
        if (mine.isEmpty()) BigButton("Make your first post", onClick = onCreate)
        mine.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { post ->
                    Box(Modifier.weight(1f).aspectRatio(0.8f).clip(RoundedCornerShape(14.dp)).background(Panel).clickable { shown = post }, contentAlignment = Alignment.Center) {
                        val img = rememberPhoto(post.photo.substringBefore('|'))
                        if (img != null) Image(img, "Post", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Text(post.text, Modifier.padding(8.dp), color = Color.White, fontSize = 11.sp, maxLines = 5)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    shown?.let { post ->
        val live = mine.firstOrNull { it.id == post.id }
        if (live == null) shown = null
        else Dialog({ shown = null }) { Box(Modifier.clip(RoundedCornerShape(30.dp)).background(Sheet).verticalScroll(rememberScrollState())) { PostCard(store, live) {} } }
    }
    if (renaming) {
        var name by remember { mutableStateOf(store.card.name) }
        AlertDialog(onDismissRequest = { renaming = false }, containerColor = Sheet, title = { Text("Your name") },
            text = { Field(name, "Name") { name = it.take(24) } },
            confirmButton = { TextButton({ if (name.isNotBlank()) { store.saveCard(store.card.copy(name = name.trim())); Link.hello(); renaming = false } }) { Text("Save", color = Pop) } })
    }
}
