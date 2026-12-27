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

@Composable
private fun Line(text: String) = Text(text, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(14.dp), color = Color.White)

@Composable
fun ActivityScreen(store: Store, onBack: () -> Unit, onPerson: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(store.unread) { if (store.unread > 0) store.readNotes() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TopBar("Activity", onBack)
        Choices(listOf("Notifications", "Following", "Liked", "Settings"), tab) { tab = it }
        when (tab) {
            0 -> { if (store.notes.isEmpty()) Text("Nothing yet.", color = Dim); store.notes.forEach { Line(it) } }
            1 -> {
                if (store.following.isEmpty()) Text("You are not following anyone. Try the Nearby tab.", color = Dim)
                store.following.toList().forEach { n ->
                    val s = samplePeople.firstOrNull { it.name == n } ?: return@forEach
                    PersonRow(n, "Following", s.card) { onPerson(n) }
                    TextButton({ store.toggleFollow(n) }) { Text("Unfollow $n", color = Rose) }
                }
            }
            2 -> {
                val liked = store.posts.filter { it.liked && it.author !in store.blocked }
                if (liked.isEmpty()) Text("Moments you like show here.", color = Dim)
                liked.forEach { PostCard(store, it, onPerson) }
            }
            else -> {
                Text("Who can see me in Nearby", color = Color.White, fontSize = 17.sp)
                Choices(listOf("Everyone", "Women", "Men", "Hide me"), store.visibility) { store.setSeenBy(it) }
                Text("Saved for later: it takes effect when real accounts are added.", color = Dim, fontSize = 12.sp)
                Text("Blocked", color = Color.White, fontSize = 17.sp)
                if (store.blocked.isEmpty()) Text("No one", color = Dim)
                store.blocked.toList().forEach { n ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(n, Modifier.weight(1f), color = Color.White)
                        TextButton({ store.unblock(n) }) { Text("Unblock", color = Pop) }
                    }
                }
                Text("Safety", color = Color.White, fontSize = 17.sp)
                Line("Meet in public places. Tell a friend your plan. Never share OTPs, ticket QR codes, PNR or your home address. Don't send money.")
                BigButton("Log out", color = Panel, content = Rose) { store.logout() }
            }
        }
    }
}

@Composable
fun PersonCard(store: Store, name: String, onBack: () -> Unit, onChat: (String) -> Unit) {
    val s = samplePeople.firstOrNull { it.name == name && it.name !in store.blocked }
    Column(Modifier.fillMaxSize()) {
        TopBar("Moments ID", onBack) {
            if (s != null) {
                TextButton({ store.toggleFollow(name) }) { Text(if (name in store.following) "Following" else "Follow", color = Pop) }
                TextButton({ store.openChat(name); onChat(name) }) { Text("Say hi", color = Pop) }
            }
        }
        if (s == null) Text("This card is not available.", Modifier.padding(16.dp), color = Dim)
        else Box(Modifier.weight(1f)) { CardWeb(store, s) {} }
    }
}
