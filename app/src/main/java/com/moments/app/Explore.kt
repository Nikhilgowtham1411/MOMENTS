package com.moments.app

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay

/** A mosaic of posts with one search box over the people, posts and events this phone knows about. */
@Composable
fun Explore(store: Store, onBack: () -> Unit, onPerson: (String) -> Unit, onChat: (String) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var onlySaved by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Person?>(null) }
    var shown by remember { mutableStateOf<String?>(null) }
    val word = q.trim()
    var online by remember { mutableStateOf(listOf<Person>()) }
    LaunchedEffect(word) {
        online = emptyList()
        if (Cloud.on && word.length >= 2) { delay(400); online = runCatching { Cloud.search(word) }.getOrDefault(emptyList()) }
    }
    fun has(s: String) = s.contains(word, true)
    val posts = store.posts.filter {
        it.authorId !in store.blocked && (!onlySaved || store.key(it) in store.saved) &&
            (word.isEmpty() || has(it.text) || has(if (it.mine) store.card.name else it.author))
    }
    val people = if (word.isEmpty()) emptyList() else (online + store.peers.values.filter { it.id !in store.blocked && (has(it.name) || it.interests.any(::has)) }).distinctBy { it.id }
    val events = if (word.isEmpty()) emptyList() else store.events.filter { has(it.title) || has(it.host) }

    @Composable
    fun Tile(post: Post, modifier: Modifier, big: Boolean) {
        val shape = RoundedCornerShape(topStart = if (big) 34.dp else 20.dp, topEnd = 8.dp, bottomEnd = if (big) 34.dp else 20.dp, bottomStart = 8.dp)
        Box(modifier.clip(shape).background(Panel).clickable { shown = store.key(post) }, contentAlignment = Alignment.Center) {
            val video = post.photo.isEmpty() && post.link.isNotEmpty()
            val img = rememberPhoto(if (video) rememberCover(post.link) else post.photo.substringBefore('|'))
            if (img != null) Image(img, "Post", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(post.text, Modifier.padding(10.dp), color = Color.White, fontSize = 12.sp, maxLines = 6)
            if (video) Text("▶", Modifier.size(if (big) 52.dp else 36.dp).clip(CircleShape).background(Color(0x99120717)).wrapContentSize(), color = Color.White, fontSize = if (big) 22.sp else 15.sp)
            val extra = post.photo.split("|").size
            if (extra > 1) Text("▣ $extra", Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0x99120717), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp), color = Color.White, fontSize = 11.sp)
            if (post.likes > 0) Text("♥ ${post.likes}", Modifier.align(Alignment.BottomStart).padding(8.dp), color = Color.White, fontSize = 12.sp)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            TextField(q, { q = it.take(40) }, Modifier.weight(1f).height(52.dp), placeholder = { Text("Search moments, people…", color = Dim) }, singleLine = true,
                leadingIcon = { Icon(Glyphs.Explore, null, Modifier.size(20.dp), tint = Pop) }, shape = RoundedCornerShape(26.dp),
                colors = TextFieldDefaults.colors(focusedContainerColor = Panel, unfocusedContainerColor = Panel, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            IconButton({ onlySaved = !onlySaved }) { Icon(Glyphs.Keep, "Saved posts", tint = if (onlySaved) Pop else Color.White) }
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(people) { p -> PersonRow(p.name, (if (p.id in Link.online) "🟢 " else "") + p.interests.joinToString(" • "), p.card, p.id) { picked = p } }
            items(events) { Text("${it.icon} ${it.title} • ${it.kind}", Modifier.fillMaxWidth().glass(16).padding(14.dp), color = Color.White) }
            if (posts.isEmpty() && people.isEmpty() && events.isEmpty()) item { Text(if (onlySaved) "Nothing saved yet." else "Nothing found.", Modifier.padding(16.dp), color = Dim) }
            // Rows of three: every other row has one large tile beside two small ones.
            val groups = posts.chunked(3)
            items(groups.size) { g ->
                val row = groups[g]
                if (g % 2 == 0 && row.size == 3) Row(Modifier.height(250.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val bigFirst = g % 4 == 0
                    if (bigFirst) Tile(row[0], Modifier.weight(2f).fillMaxHeight(), true)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Tile(row[1], Modifier.weight(1f).fillMaxWidth(), false)
                        Tile(row[2], Modifier.weight(1f).fillMaxWidth(), false)
                    }
                    if (!bigFirst) Tile(row[0], Modifier.weight(2f).fillMaxHeight(), true)
                } else Row(Modifier.height(170.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEach { Tile(it, Modifier.weight(1f).fillMaxHeight(), false) }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    store.posts.firstOrNull { store.key(it) == shown }?.let { post ->
        Dialog({ shown = null }) { Box(Modifier.clip(RoundedCornerShape(30.dp)).background(Sheet).verticalScroll(rememberScrollState())) { PostCard(store, post) { shown = null; onPerson(it) } } }
    }
    picked?.let { PersonDialog(store, it, onPerson, onChat) { picked = null } }
}
