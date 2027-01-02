package com.moments.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
private fun Line(text: String) = Text(text, Modifier.fillMaxWidth().glass(18).padding(14.dp), color = Color.White)

@Composable
fun ActivityScreen(store: Store, onBack: () -> Unit, onPerson: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(store.unread) { if (store.unread > 0) store.readNotes() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TopBar("Activity", onBack)
        UpdateCard()
        Choices(listOf("Notifications", "Following", "Liked & saved", "Settings"), tab) { tab = it }
        when (tab) {
            0 -> { NotifyCheck(); if (store.notes.isEmpty()) Text("Nothing yet.", color = Dim); store.notes.forEach { Line(it) } }
            1 -> {
                if (store.following.isEmpty()) Text("You are not following anyone. Try the Nearby tab.", color = Dim)
                store.following.toList().forEach { n ->
                    val s = store.peers[n] ?: return@forEach
                    PersonRow(s.name, "Following", s.card, n) { onPerson(n) }
                    TextButton({ store.toggleFollow(n) }) { Text("Unfollow ${s.name}", color = Rose) }
                }
            }
            2 -> {
                val liked = store.posts.filter { (it.liked || store.key(it) in store.saved) && it.authorId !in store.blocked }
                if (liked.isEmpty()) Text("Posts you like or save show here.", color = Dim)
                liked.forEach { PostCard(store, it, onPerson) }
            }
            else -> {
                NearbySettings(store)
                SilencedList(store)
                Text("Blocked", color = Color.White, fontSize = 17.sp)
                if (store.blocked.isEmpty()) Text("No one", color = Dim)
                store.blocked.toList().forEach { n ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(store.nameOf(n), Modifier.weight(1f), color = Color.White)
                        if (!Cloud.isCloud(n)) TextButton({ store.unblock(n) }) { Text("Unblock", color = Pop) }
                    }
                }
                Text("Safety", color = Color.White, fontSize = 17.sp)
                Line("Meet in public places. Tell a friend your plan. Never share OTPs, ticket QR codes, PNR or your home address. Don't send money.")
                if (Cloud.on) {
                    Text("Signed in as @${Cloud.username()}", color = Dim)
                    Tag("")
                    LaunchedEffect(Unit) { runCatching { Cloud.checkReal() } }
                    if (Cloud.admin) ReviewQueue()
                }
                TermsLink()
                BigButton("Log out", color = Panel, content = Rose) { Cloud.logout(); store.logout(); Link.refresh() }
                if (Cloud.on) DeleteAccount(store)
            }
        }
    }
}

@Composable
private fun DeleteAccount(store: Store) {
    var open by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    TextButton({ open = true }) { Text("Delete my account", color = Rose) }
    if (open) AlertDialog(onDismissRequest = { open = false }, containerColor = Sheet, title = { Text("Delete account?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your posts, moments and chats are removed from the server. This cannot be undone.")
                Field(pass, "Password", password = true) { pass = it }
                if (error.isNotEmpty()) Text(error, color = Rose)
            }
        },
        confirmButton = {
            TextButton({
                scope.launch {
                    try { Cloud.deleteAccount(pass); store.logout(); Link.refresh() } catch (e: CloudError) { error = e.message.orEmpty() }
                }
            }) { Text("Delete", color = Rose) }
        },
        dismissButton = { TextButton({ open = false }) { Text("Cancel", color = Dim) } })
}

@Composable
fun PersonCard(store: Store, name: String, onBack: () -> Unit, onChat: (String) -> Unit) {
    val known = store.peers[name]?.takeIf { it.id !in store.blocked }
    LaunchedEffect(name) { runCatching { Cloud.loadBadge(name, again = true) } }
    val locked = known != null && Cloud.badge(name)?.locked == true
    val s = known?.takeIf { !locked && (it.openCard || it.id in store.friends) }
    Column(Modifier.fillMaxSize()) {
        if (known != null) Box(Modifier.padding(horizontal = 16.dp)) { Tag(known.id) }
        TopBar("Moments ID", onBack) {
            if (known != null) {
                TextButton({ store.toggleFollow(name) }) { Text(if (name in store.following) "Following" else "Follow", color = Pop) }
                TextButton({ if (name in store.accepted) onChat(name) else Link.ask(name, "hi") }, enabled = name in store.accepted || (Link.reachable(name) && name !in Link.asked)) {
                    Text(if (name in Link.asked) "Asked…" else if (name in store.accepted) "Chat" else "Say hi", color = Pop)
                }
                if (name in store.accepted) UnfriendButton(store, name) {}
            }
        }
        if (s == null && known != null) Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Avatar(known.card, 96)
            Text(known.name, color = Color.White, fontSize = 20.sp)
            Text(known.interests.joinToString(" • "), color = Dim)
            Text(if (locked) "🔒 Private account\nSay hi. Once they accept, you can see their posts and moments." else "Full card opens after you become friends.", color = Dim, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        else if (s == null) Text("This card is not available.", Modifier.padding(16.dp), color = Dim)
        else Box(Modifier.weight(1f)) { PeerCard(store, s) }
    }
}
