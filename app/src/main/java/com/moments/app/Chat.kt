package com.moments.app

import androidx.compose.foundation.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun Chats(store: Store, onActivity: () -> Unit, onChat: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TopBar("Chats") { Bell(store, onActivity) }
        if (store.chats.isEmpty()) Text("No chats yet. Offer popcorn or accept an invite in Movie.", color = Dim)
        store.chats.keys.sorted().forEach { name ->
            val person = samplePeople.firstOrNull { it.name == name } ?: return@forEach
            PersonRow(name, store.chats[name]?.lastOrNull()?.text ?: if (name in store.friends) "Say hi" else "Stranger chat", person.card) { onChat(name) }
        }
    }
}

@Composable
fun ChatThread(store: Store, name: String, onBack: () -> Unit, onPerson: () -> Unit) {
    val ctx = LocalContext.current
    val msgs = store.chats[name] ?: emptyList()
    var text by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var metDone by remember(name) { mutableStateOf(store.hasMet(name)) }
    val list = rememberLazyListState()
    val friend = name in store.friends
    var asked by rememberSaveable(name) { mutableStateOf(false) }
    val canSeeCard = friend || samplePeople.firstOrNull { it.name == name }?.openCard == true
    LaunchedEffect(asked) { if (asked && !friend) { delay(3000); store.addFriend(name) } }
    LaunchedEffect(name) { while (true) { store.purge(); delay(30_000) } }
    LaunchedEffect(msgs.size) {
        if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.size - 1)
        if (msgs.lastOrNull()?.mine == true) {
            delay(1200)
            store.send(name, Msg(false, listOf("Sounds good! 🍿", "See you at the popcorn counter.", "Cool, which row of the queue? Kidding 😄", "Nice, see you there!")[(msgs.size / 2) % 4]))
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        TopBar(name, onBack) {
            if (canSeeCard) IconButton(onPerson) { Icon(Icons.Default.Badge, "ID card", tint = Color.White) }
            IconButton({ sharePlan(ctx, "I'm meeting a new friend ($name on Moments). I'll message you after. Please check on me if I don't.") }) { Icon(Icons.Default.Shield, "Share my plan", tint = Pop) }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Block and report") }, { menu = false; store.block(name); onBack() })
                }
            }
        }
        Row(Modifier.fillMaxWidth().glass(18).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (friend) "You are friends ✨" else "Stranger chat • vanishes after ${ttlLabel(store.ttl)}", Modifier.weight(1f).padding(vertical = 12.dp), color = Pop, fontSize = 13.sp)
            if (!friend) TextButton({ asked = true }, enabled = !asked) { Text(if (asked) "Request sent" else "Add friend", color = Color.White) }
        }
        LazyColumn(Modifier.weight(1f), list, contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(msgs) { m ->
                Box(Modifier.fillMaxWidth(), contentAlignment = if (m.mine) Alignment.CenterEnd else Alignment.CenterStart) {
                    Text(m.text, Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(16.dp)).background(if (m.mine) Pop else Color(0x2EFFFFFF)).padding(12.dp), color = if (m.mine) Ink else Color.White)
                }
            }
        }
        TextButton({ if (!metDone) { metDone = true; store.addMet(name) } }, Modifier.align(Alignment.CenterHorizontally)) {
            Text(if (metDone) "Marked as met ✓" else "We met", color = Pop, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("Message") }, shape = RoundedCornerShape(24.dp), maxLines = 4)
            IconButton({ if (text.isNotBlank()) { store.send(name, Msg(true, text.trim())); text = "" } }) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Pop) }
        }
        Text("Demo chat: replies are automatic.", color = Dim, fontSize = 11.sp)
    }
}
