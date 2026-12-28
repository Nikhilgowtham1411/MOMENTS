package com.moments.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.sin

/** A folded paper plane pointing right, [w] wide. */
private fun DrawScope.paper(w: Float) {
    val top = Path().apply { moveTo(w / 2, 0f); lineTo(-w / 2, -w * 0.34f); lineTo(-w * 0.22f, 0f); close() }
    val low = Path().apply { moveTo(w / 2, 0f); lineTo(-w / 2, w * 0.34f); lineTo(-w * 0.22f, 0f); close() }
    val fold = Path().apply { moveTo(w / 2, 0f); lineTo(-w * 0.22f, 0f); lineTo(-w * 0.28f, w * 0.2f); close() }
    drawPath(top, Color.White)
    drawPath(low, Color(0xFFFFC9D8))
    drawPath(fold, Color(0xFFE58AA8))
}

object Rocket {
    /** Goes up by one every time a request is sent. */
    var launches by mutableStateOf(0)
    /** Goes up each time the app is opened, so that waiting requests fly in again. */
    var opens by mutableStateOf(0)
}

/** The plane that takes off when a request is sent. */
@Composable
fun LaunchLayer() {
    var seen by remember { mutableStateOf(Rocket.launches) }
    val now = Rocket.launches
    if (now == seen) return
    val t by rememberClock(now)
    val q = (t / 1800f).coerceAtMost(1f)
    Canvas(Modifier.fillMaxSize()) {
        val e = q * q
        for (i in 1..10) {
            val b = (q - i * 0.03f).coerceAtLeast(0f)
            drawCircle(Color(0xFFFF9EC0).copy(alpha = (1f - i / 11f) * (1f - q)), (7 - i * 0.5f).dp.toPx(),
                androidx.compose.ui.geometry.Offset(size.width * (0.3f + 0.9f * b * b), size.height * (0.72f - 0.55f * b * b)))
        }
        translate(size.width * (0.3f + 0.9f * e), size.height * (0.72f - 0.55f * e)) {
            rotate(-32f, androidx.compose.ui.geometry.Offset.Zero) { paper(110.dp.toPx()) }
        }
    }
    if (q >= 1f) seen = now
}

fun waitingRequests(store: Store) = Link.incoming.filter { it.id !in store.silenced && it.id !in store.blocked }

/** Flies in when someone wants to talk, then waits at the side, trembling, until the requests are answered. */
@Composable
fun BoxScope.RequestRocket(store: Store, onPerson: (String) -> Unit) {
    val waiting = waitingRequests(store)
    var list by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Ask?>(null) }
    if (waiting.isNotEmpty()) {
        val t by rememberClock(Rocket.opens)
        val arrive = (t / 1700f).coerceAtMost(1f).let { 1f - (1f - it) * (1f - it) }
        // A short shake every couple of seconds.
        val beat = t % 2200
        val shake = if (arrive >= 1f && beat < 600) sin(beat / 600f * 25f) * 9f * (1f - beat / 600f) else 0f
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 18.dp)
            // Swoops in from the far side with a loop on the way.
            .offset(x = (-330 * (1 - arrive)).dp + (sin(arrive * 6.283f) * 40f).dp, y = (-260 * (1 - arrive)).dp + (sin(arrive * 9.42f) * 70f * (1 - arrive)).dp + (sin(t / 500f) * 3f).dp)
            .size(78.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xCC8E2C63), Color(0x99200A1C))))
            .clickable { list = true }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(52.dp)) {
                translate(center.x, center.y) { rotate(if (arrive < 1f) 20f + sin(arrive * 12f) * 35f else -28f + shake, androidx.compose.ui.geometry.Offset.Zero) { paper(size.width) } }
            }
            Text("${waiting.size}", Modifier.align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(Pop).padding(horizontal = 6.dp), color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
    if (list) AlertDialog(onDismissRequest = { list = false }, containerColor = Sheet,
        title = { Text(if (waiting.size == 1) "1 person wants to message you" else "${waiting.size} people want to message you") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (waiting.isEmpty()) Text("No requests right now.", color = Dim)
                waiting.forEach { ask ->
                    val person = store.peers[ask.id]
                    if (person != null) PersonRow(person.name, if (ask.kind == "movie") "🍿 Popcorn invite" else person.interests.joinToString(" • "), person.card) { picked = ask; list = false }
                }
            }
        },
        confirmButton = { TextButton({ list = false }) { Text("Close", color = Dim) } })
    picked?.let { RequestCard(store, it, onPerson) { picked = null } }
}

/** The sender's card with the three answers. Closing it leaves the request where it was. */
@Composable
private fun RequestCard(store: Store, ask: Ask, onPerson: (String) -> Unit, close: () -> Unit) {
    val p = store.peers[ask.id] ?: return
    AlertDialog(onDismissRequest = close, containerColor = Sheet, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(cardBrush(p.card)).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Avatar(p.card, 100)
                Text(p.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(p.card.vibe, color = Color.White, fontSize = 13.sp)
                Text(p.interests.joinToString(" • "), color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
            }
            if (p.openCard) TextButton({ close(); onPerson(p.id) }) { Text("View full card", color = Color.White) }
            BigButton("Accept") { close(); Link.answer(ask.id, true) }
        }
    }, confirmButton = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ close(); Link.answer(ask.id, false) }) { Text("Reject", color = Rose) }
            TextButton({ store.silence(ask.id, true); close() }) { Text("🔕 Silent", color = Color.White) }
            TextButton(close) { Text("Later", color = Dim) }
        }
    })
}

/** People who were silenced; removing one brings their requests and notifications back. */
@Composable
fun SilencedList(store: Store) {
    Text("Silenced", color = Color.White, fontSize = 17.sp)
    if (store.silenced.isEmpty()) Text("No one", color = Dim)
    store.silenced.toList().forEach { id ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(store.nameOf(id), Modifier.weight(1f), color = Color.White)
            TextButton({ store.silence(id, false) }) { Text("Remove", color = Pop) }
        }
    }
}

/** "Unfriend" with one confirmation. */
@Composable
fun UnfriendButton(store: Store, id: String, after: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    TextButton({ sure = true }) { Text("Unfriend", color = Rose) }
    if (sure) AlertDialog(onDismissRequest = { sure = false }, containerColor = Sheet, title = { Text("Unfriend ${store.nameOf(id)}?") },
        text = { Text("The chat is removed from both phones. You can send a request again later.") },
        confirmButton = { TextButton({ sure = false; Link.unfriend(id); after() }) { Text("Unfriend", color = Rose) } },
        dismissButton = { TextButton({ sure = false }) { Text("Cancel", color = Dim) } })
}
