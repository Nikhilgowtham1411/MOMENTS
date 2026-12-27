package com.moments.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One search box over the people, posts and events this phone knows about. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Explore(store: Store, onBack: () -> Unit, onPerson: (String) -> Unit, onChat: (String) -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var picked by remember { mutableStateOf<Person?>(null) }
    val word = q.trim()
    fun has(s: String) = s.contains(word, true)
    val people = store.peers.values.filter { it.id !in store.blocked && (word.isEmpty() || has(it.name) || it.interests.any(::has)) }
        .sortedByDescending { it.id in Link.online }
    val posts = store.posts.filter { it.authorId !in store.blocked && (word.isEmpty() || has(it.text) || has(if (it.mine) store.card.name else it.author)) }.take(15)
    val events = store.events.filter { word.isEmpty() || has(it.title) || has(it.host) }

    @Composable
    fun Head(text: String) = Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopBar("Explore", onBack)
        Field(q, "Search name, interest, post or event") { q = it.take(40) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (allInterests + store.interestsExtra).forEach { i ->
                FilterChip(word == i, { q = if (word == i) "" else i }, { Text(i) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Pop, selectedLabelColor = Ink))
            }
        }
        Head("People")
        if (people.isEmpty()) Text("No one found. People appear here after your phones meet in Radar.", color = Dim)
        people.forEach { p -> PersonRow(p.name, (if (p.id in Link.online) "🟢 " else "") + p.interests.joinToString(" • "), p.card) { picked = p } }
        if (events.isNotEmpty()) {
            Head("Events")
            events.forEach { Text("${if (it.online) "🌐" else "📍"} ${it.title} • ${it.time}", Modifier.fillMaxWidth().glass(16).padding(14.dp), color = Color.White) }
        }
        Head("Posts")
        if (posts.isEmpty()) Text("No posts found.", color = Dim)
        posts.forEach { PostCard(store, it, onPerson) }
    }
    picked?.let { PersonDialog(store, it, onPerson, onChat) { picked = null } }
}
