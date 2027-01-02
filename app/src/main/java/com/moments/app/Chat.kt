package com.moments.app

import kotlin.math.sin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun clock(at: Long) = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(at))
private val Live = Color(0xFF5BE38B)

/** How far my message got: sad when only sent, smiling when delivered, heart eyes once seen. */
@Composable
private fun StatusFace(state: Int) {
    val label = listOf("Sent", "Delivered", "Seen")[state]
    Canvas(Modifier.size(18.dp).background(Color.White, CircleShape).semantics { contentDescription = label }) {
        val s = size.width
        val black = Color(0xFF1B1B1B)
        for (x in listOf(0.33f, 0.67f)) {
            val c = Offset(s * x, s * 0.38f)
            if (state < 2) drawCircle(black, s * 0.075f, c)
            else {
                val r = s * 0.15f
                drawPath(Path().apply {
                    moveTo(c.x, c.y + r)
                    cubicTo(c.x - r * 1.6f, c.y - r * 0.1f, c.x - r * 0.7f, c.y - r * 1.4f, c.x, c.y - r * 0.45f)
                    cubicTo(c.x + r * 0.7f, c.y - r * 1.4f, c.x + r * 1.6f, c.y - r * 0.1f, c.x, c.y + r)
                    close()
                }, Color(0xFFF50A0A))
            }
        }
        // The mouth turns down until the message has arrived.
        drawArc(black, if (state == 0) 215f else 35f, 110f, false, Offset(s * 0.27f, s * if (state == 0) 0.62f else 0.34f), Size(s * 0.46f, s * 0.4f),
            style = Stroke(s * 0.085f, cap = StrokeCap.Round))
    }
}

/** Avatar with a green dot while the person is connected. */
@Composable
private fun Face(card: CardStyle, size: Int, on: Boolean) {
    Box(contentAlignment = Alignment.BottomEnd) {
        Avatar(card, size)
        if (on) Box(Modifier.size((size / 4).dp).background(Ink, CircleShape).padding(2.dp).background(Live, CircleShape))
    }
}

@Composable
fun Chats(store: Store, onActivity: () -> Unit, onChat: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TopBar("Whispers") { Bell(store, onActivity) }
        val ids = store.chats.keys.filter { it in store.peers && it !in store.blocked }
            .sortedByDescending { store.chats[it]?.lastOrNull()?.at ?: 0L }
        if (ids.isEmpty()) Column(Modifier.fillMaxWidth().glass().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("💬", fontSize = 42.sp)
            Text("No chats yet", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("Find someone in Orbit and send a request.", color = Dim, fontSize = 13.sp)
        }
        ids.forEach { id ->
            val person = store.peers[id] ?: return@forEach
            val last = store.chats[id]?.lastOrNull()
            Row(Modifier.fillMaxWidth().glass(22).clickable { onChat(id) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(person.card, 54, id in Link.online)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(person.name, color = Color.White, fontWeight = FontWeight.Bold)
                    Text(last?.let { (if (it.mine) "You: " else "") + it.text } ?: "Say hi 👋", color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (last != null) Text(clock(last.at), color = Dim, fontSize = 11.sp)
                    if (id in store.friends) Text("Friend ✨", color = Pop, fontSize = 11.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatThread(store: Store, id: String, onBack: () -> Unit, onPerson: () -> Unit) {
    val ctx = LocalContext.current
    val person = store.peers[id]
    if (person == null) { Column(Modifier.fillMaxSize()) { TopBar("Chat", onBack) }; return }
    val msgs = store.chats[id] ?: emptyList()
    var text by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var reacting by remember { mutableStateOf<Long?>(null) }
    val list = rememberLazyListState()
    val friend = id in store.friends
    val on = Link.reachable(id)
    val remote = Cloud.isCloud(id)
    DisposableEffect(id) { Link.reading = id; onDispose { Link.reading = null } }
    LaunchedEffect(id, msgs.size) { if (remote) Cloud.look(id) else Link.saw(id) }
    LaunchedEffect(id) { while (true) { store.purge(); delay(30_000) } }
    LaunchedEffect(msgs.size) { if (msgs.isNotEmpty()) list.animateScrollToItem(msgs.size - 1) }
    var shots by remember { mutableStateOf(0) }
    fun send(t: String) { if (on && t.isNotBlank()) { Link.chat(id, t.trim()); text = ""; shots++ } }
    // Messages already here when the chat opened do not fly in again.
    val seen = remember(id) { msgs.mapTo(HashSet()) { it.id } }

    Column(Modifier.fillMaxSize()) {
    val here = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(id, store.chats[id]?.size) { Notes.clear(here, "chat:$id") }
        Row(Modifier.fillMaxWidth().background(Color(0x66120717)).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            Row(Modifier.weight(1f).clickable(enabled = person.openCard || friend) { onPerson() }, verticalAlignment = Alignment.CenterVertically) {
                Face(person.card, 42, on)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(person.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                    Text(if (remote) "🔒 encrypted" else if (on) "nearby now" else "out of range", color = if (on) Live else Dim, fontSize = 12.sp)
                }
            }
            if (remote && id in store.accepted) {
                IconButton({ Calls.start(store, id, false) }) { Icon(Icons.Default.Call, "Voice call", tint = Color.White) }
                IconButton({ Calls.start(store, id, true) }) { Icon(Icons.Default.Videocam, "Video call", tint = Color.White) }
            }
            IconButton({ sharePlan(ctx, "I'm meeting a new friend (${person.name} on Moments). I'll message you after. Please check on me if I don't.") }) { Icon(Icons.Default.Shield, "Share my plan", tint = Pop) }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (store.hasMet(id)) "Marked as met ✓" else "We met") }, { menu = false; store.addMet(id) })
                    if (id in store.accepted) DropdownMenuItem({ Text("Unfriend") }, { menu = false; onBack(); Link.unfriend(id) })
                    DropdownMenuItem({ Text("Block and report") }, { menu = false; onBack(); Link.block(id) })
                }
            }
        }
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).fillMaxWidth().glass(18).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val minutes = store.keepFor(id)
            var timing by remember { mutableStateOf(false) }
            Text(if (friend) "You are friends ✨" else if (minutes == 0) "Stranger chat • kept until you change it ▾" else "Stranger chat • vanishes after ${ttlLabel(minutes)} ▾",
                Modifier.weight(1f).clickable(enabled = !friend) { timing = true }.padding(vertical = 12.dp), color = Pop, fontSize = 13.sp)
            if (timing) AlertDialog(onDismissRequest = { timing = false }, containerColor = Sheet, title = { Text("Delete this chat after") },
                text = {
                    Column {
                        Text("Only for this person, on your phone.", color = Dim, fontSize = 12.sp)
                        listOf(120 to "2 hours", 1440 to "24 hours", 10080 to "7 days", 43200 to "30 days", 0 to "Never").forEach { (m, label) ->
                            TextButton({ store.setKeep(id, m); timing = false }) { Text((if (m == minutes) "● " else "○ ") + label, color = if (m == minutes) Pop else Color.White) }
                        }
                    }
                },
                confirmButton = { TextButton({ timing = false }) { Text("Close", color = Dim) } })
            if (!friend) TextButton({ Link.friend(id) }, enabled = on && id !in Link.friendAsked) {
                Text(if (id in Link.friendWaiting) "Accept friend" else if (id in Link.friendAsked) "Request sent" else "Add friend", color = Color.White)
            }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), list, contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (msgs.isEmpty()) item { Text("Say something nice. Don't share your address, OTP or ticket QR.", Modifier.fillMaxWidth().padding(24.dp), color = Dim, fontSize = 13.sp) }
            items(msgs) { m ->
                val fresh = remember(m.id) { seen.add(m.id) }
                Column(Modifier.fillMaxWidth().then(if (fresh) flyIn(m.mine) else Modifier), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                    val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (m.mine) 20.dp else 4.dp, bottomEnd = if (m.mine) 4.dp else 20.dp)
                    Column(Modifier.widthIn(max = 290.dp).clip(shape)
                        .background(if (m.mine) Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF7E91))) else SolidColor(Color(0x2EFFFFFF)))
                        .combinedClickable(onClick = {}, onLongClick = { reacting = m.id })
                        .padding(horizontal = 14.dp, vertical = 10.dp)) {
                        rememberPhoto(m.photo)?.let { Image(it, null, Modifier.width(240.dp).height(300.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, Color(0x66FF8FB0), RoundedCornerShape(18.dp)), contentScale = ContentScale.Crop) }
                        if (m.text.startsWith("✦ Post by ")) SharedPost(m.text, m.mine)
                        else if (m.text.isNotEmpty()) Text(m.text, color = if (m.mine) Ink else Color.White)
                        if (m.link.isNotEmpty()) LinkCard(m.link)
                    }
                    if (m.react.isNotEmpty()) Text(m.react, fontSize = 18.sp)
                    if (reacting == m.id) Row(Modifier.glass(20).padding(6.dp)) {
                        listOf("❤️", "😂", "🔥", "😮", "👍").forEach { e ->
                            Text(e, Modifier.clickable { Link.react(id, m.id, e); reacting = null }.padding(8.dp), fontSize = 22.sp)
                        }
                    }
                    if (m.mine && m.id in Cloud.sending) Flying()
                    else if (m.mine && "${m.id}" in store.unsent) Text("Not sent • tap to retry", Modifier.clickable { Cloud.message(id, m.text, m.photo, m.link, m) }.padding(6.dp), color = Rose, fontSize = 11.sp)
                    else Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(clock(m.at), color = Dim, fontSize = 10.sp)
                        if (m.mine) StatusFace(store.status(id, m))
                    }
                }
            }
        }
        if (!on) Text("${person.name} is out of range. You can send when you are both nearby.", Modifier.padding(horizontal = 16.dp), color = Rose, fontSize = 12.sp)
        else if (msgs.size < 6) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Hi 👋", "Which show?", "Meet at the popcorn counter? 🍿", "On my way").forEach { quick ->
                Text(quick, Modifier.glass(18).clickable { send(quick) }.padding(horizontal = 14.dp, vertical = 8.dp), color = Color.White, fontSize = 13.sp)
            }
        }
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(text, { text = it.take(1000) }, Modifier.weight(1f), placeholder = { Text("Message") }, shape = RoundedCornerShape(26.dp), maxLines = 4,
                colors = TextFieldDefaults.colors(focusedContainerColor = Color(0x26FFFFFF), unfocusedContainerColor = Color(0x1AFFFFFF),
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            Box(Modifier.padding(start = 8.dp).size(52.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF6F91)))).clickable(enabled = on) { send(text) },
                contentAlignment = Alignment.Center) { key(shots) { Icon(Icons.AutoMirrored.Filled.Send, "Send", if (shots > 0) takeOff() else Modifier, tint = Ink) } }
        }
    }
}

/** A new bubble springs up from its own corner. */
@Composable
private fun flyIn(mine: Boolean): Modifier {
    val time = rememberClock()
    return Modifier.graphicsLayer {
        val q = (time.value / 420f).coerceIn(0f, 1f)
        val back = q - 1f
        val o = 1f + 2.7f * back * back * back + 1.7f * back * back
        transformOrigin = TransformOrigin(if (mine) 1f else 0f, 1f)
        scaleX = 0.3f + 0.7f * o; scaleY = scaleX
        translationY = (1f - o) * 70.dp.toPx()
        rotationZ = (1f - o) * if (mine) 9f else -9f
        alpha = (q * 3f).coerceAtMost(1f)
    }
}

/** The send arrow shoots out of its button and slides back in from below. */
@Composable
private fun takeOff(): Modifier {
    val time = rememberClock()
    return Modifier.graphicsLayer {
        val t = time.value
        if (t < 260) { val q = t / 260f; translationX = q * q * 46.dp.toPx(); translationY = -q * q * 46.dp.toPx() }
        else if (t < 520) { val q = 1f - (t - 260) / 260f; translationX = -q * 40.dp.toPx(); translationY = q * 40.dp.toPx() }
    }
}

/** A little paper plane bobbing while a message is on its way. */
@Composable
private fun Flying() {
    val time = rememberClock()
    Text("✈ sending", Modifier.padding(horizontal = 6.dp, vertical = 2.dp).graphicsLayer {
        translationX = sin(time.value / 140f) * 5.dp.toPx(); translationY = sin(time.value / 90f) * 2.dp.toPx()
    }, color = Pop, fontSize = 10.sp)
}

/** A post a friend passed on, set apart from ordinary words. */
@Composable
private fun SharedPost(text: String, mine: Boolean) {
    val author = text.substringBefore('\n').removePrefix("✦ Post by ")
    val words = text.substringAfter('\n', "").trim()
    val ink = if (mine) Ink else Color.White
    Column(Modifier.padding(top = 6.dp)) {
        Text("✦ $author's post", color = ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        if (words.isNotEmpty()) Text(words, color = ink)
    }
}
