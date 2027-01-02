package com.moments.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Warm = Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF6F91)))
private val Night = Color(0xFF1F0C28)

/** Each name always gets the same pair of colours. */
private fun hues(name: String): Brush {
    val sets = listOf(0xFFFF9EC0 to 0xFF8E2C63, 0xFFFFC48A to 0xFFD9704A, 0xFF9FE6D0 to 0xFF2C7D86, 0xFFC7B2FF to 0xFF5A3FB0, 0xFFFFE08A to 0xFFB8862E)
    val (a, b) = sets[(name.hashCode() and 0x7fffffff) % sets.size]
    return Brush.linearGradient(listOf(Color(a), Color(b)))
}

/** Fades and lifts in, one after another. */
private fun Modifier.enter(ms: State<Long>, order: Int) = graphicsLayer {
    val q = ((ms.value - order * 70f) / 300f).coerceIn(0f, 1f)
    val e = 1f - (1f - q) * (1f - q)
    alpha = e; translationY = (1f - e) * 40f; scaleX = 0.92f + 0.08f * e; scaleY = scaleX
}

@Composable
private fun SheetTitle(title: String, sub: String) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(sub, color = Dim, fontSize = 12.sp)
    }
}

/** Comments, as echoes of a post. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Echoes(store: Store, post: Post, comments: List<Comment>, close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val time = rememberClock()
    fun send(words: String) {
        if (words.isBlank()) return
        if (Link.comment(post, words.trim())) { text = ""; note = "" }
        else note = if (post.authorId == "sample") "This is a sample post." else "The author is out of range."
    }
    ModalBottomSheet(onDismissRequest = close, containerColor = Night, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp).imePadding()) {
            SheetTitle("✦ Echoes", if (comments.isEmpty()) "Nothing yet. Be the first one." else "${comments.size} on this moment")
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                comments.forEachIndexed { i, c ->
                    val mine = c.name == store.card.name
                    Row(Modifier.fillMaxWidth().enter(time, minOf(i, 8)), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Bottom) {
                        if (!mine) Box(Modifier.padding(end = 8.dp).size(34.dp).clip(CircleShape).background(hues(c.name)), contentAlignment = Alignment.Center) {
                            Text(c.name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = if (mine) 22.dp else 4.dp, bottomEnd = if (mine) 4.dp else 22.dp)
                        Column(Modifier.widthIn(max = 260.dp).clip(shape).background(Color(0x1FFFFFFF)).border(1.dp, hues(c.name), shape).padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(if (mine) "You" else c.name, color = Pop, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(c.text, color = Color.White, fontSize = 15.sp)
                        }
                    }
                }
            }
            Row(Modifier.padding(vertical = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("🔥", "😍", "✨ So good", "🍿 Take me too", "😂").forEachIndexed { i, quick ->
                    Text(quick, Modifier.enter(time, i + 2).clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).clickable { send(quick) }.padding(horizontal = 14.dp, vertical = 8.dp), color = Color.White)
                }
            }
            if (note.isNotEmpty()) Text(note, color = Rose, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(text, { text = it.take(200) }, Modifier.weight(1f), placeholder = { Text("Say something kind…") }, shape = RoundedCornerShape(28.dp), maxLines = 3,
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color(0x26FFFFFF), unfocusedContainerColor = Color(0x1AFFFFFF),
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                Box(Modifier.padding(start = 8.dp).size(52.dp).clip(CircleShape).background(Warm).clickable { send(text) }, contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Post comment", tint = Ink)
                }
            }
        }
    }
}

/** Passes a post to friends: tap their faces, add a word, let it fly. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SendToChat(store: Store, post: Post, close: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val time = rememberClock()
    val picked = remember { mutableStateListOf<String>() }
    var word by remember { mutableStateOf("") }
    val friends = store.accepted.filter { Link.reachable(it) && it !in store.blocked && it in store.peers }
    val author = if (post.mine) store.card.name else post.author
    val photo = post.photo.substringBefore('|')
    ModalBottomSheet(onDismissRequest = close, containerColor = Night, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                rememberPhoto(photo)?.let { Image(it, null, Modifier.padding(end = 12.dp).size(62.dp).graphicsLayer { rotationZ = -6f }.clip(RoundedCornerShape(14.dp)).border(2.dp, Color.White, RoundedCornerShape(14.dp)), contentScale = ContentScale.Crop) }
                SheetTitle("✈ Send to friends", "$author's post")
            }
            if (friends.isEmpty()) Text("No friends yet. Send someone a request from Orbit.", color = Dim)
            FlowRow(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                friends.forEachIndexed { i, id ->
                    val p = store.peers[id] ?: return@forEachIndexed
                    val on = id in picked
                    Column(Modifier.width(76.dp).enter(time, i).clickable { if (!picked.remove(id)) picked.add(id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(70.dp).border(3.dp, if (on) Warm else androidx.compose.ui.graphics.SolidColor(Color.Transparent), CircleShape).padding(5.dp), contentAlignment = Alignment.BottomEnd) {
                            Avatar(p.card, 60)
                            if (on) Text("✓", Modifier.size(22.dp).clip(CircleShape).background(Pop), color = Ink, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                        }
                        Text(p.name, color = if (on) Pop else Color.White, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            if (picked.isNotEmpty()) {
                TextField(word, { word = it.take(120) }, Modifier.fillMaxWidth(), placeholder = { Text("Add a word (optional)") }, shape = RoundedCornerShape(24.dp), singleLine = true,
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color(0x26FFFFFF), unfocusedContainerColor = Color(0x1AFFFFFF),
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                BigButton("Send to ${picked.size} ✈") {
                    val body = listOf(word.trim(), post.text).filter { it.isNotEmpty() }.joinToString("\n")
                    picked.forEach { Link.chat(it, "✦ Post by $author\n$body", photo, post.link) }
                    Rocket.launches++
                    close()
                }
            }
            TextButton({ shareOut(ctx, photo, "${post.text}\n${post.link}\n— $author on Moments"); close() }, Modifier.align(Alignment.CenterHorizontally)) { Text("Share outside Moments ↗", color = Dim) }
        }
    }
}
