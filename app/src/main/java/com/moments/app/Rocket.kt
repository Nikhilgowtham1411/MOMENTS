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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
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

/** A point on a swoop from [a] to [b] that loops [loops] times on the way. */
private fun swoop(a: Offset, b: Offset, p: Float, radius: Float, loops: Int): Offset {
    val e = p * p * (3f - 2f * p)
    val r = radius * sin(p * PI.toFloat())
    val turn = p * loops * 2f * PI.toFloat()
    return Offset(a.x + (b.x - a.x) * e + sin(turn) * r, a.y + (b.y - a.y) * e + (cos(turn) - 1f) * r * 0.8f)
}

/** The plane on that path, its glowing tail and the sparks it sheds. */
private fun DrawScope.flight(a: Offset, b: Offset, p: Float, loops: Int, wing: Float) {
    val radius = 70.dp.toPx()
    var last = swoop(a, b, p, radius, loops)
    for (i in 1..28) {
        val back = p - i * 0.012f
        if (back < 0f) break
        val at = swoop(a, b, back, radius, loops)
        val f = 1f - i / 29f
        drawLine(Color(0xFFFF9EC0).copy(alpha = f), last, at, strokeWidth = 9.dp.toPx() * f, cap = StrokeCap.Round)
        if (i % 3 == 0) spark(at + Offset(sin(i * 2.7f + p * 30f), cos(i * 1.9f + p * 30f)) * (16.dp.toPx() * (1f - f)), 5.dp.toPx() * f, sparkColors[i % 3], f)
        last = at
    }
    val here = swoop(a, b, p, radius, loops)
    val ahead = swoop(a, b, (p + 0.012f).coerceAtMost(1f), radius, loops) - swoop(a, b, (p - 0.012f).coerceAtLeast(0f), radius, loops)
    drawCircle(Brush.radialGradient(listOf(Color(0x88FFC9A8), Color.Transparent), here, wing), wing, here)
    translate(here.x, here.y) { rotate(atan2(ahead.y, ahead.x) * 180f / PI.toFloat(), Offset.Zero) { paper(wing) } }
}

private val sparkColors = listOf(Color(0xFFFFD45A), Color(0xFFFF9EC0), Color.White)

/** A four pointed twinkle. */
private fun DrawScope.spark(at: Offset, r: Float, color: Color, alpha: Float) {
    if (r <= 0f) return
    val a = alpha.coerceIn(0f, 1f)
    drawLine(color.copy(alpha = a), at - Offset(r, 0f), at + Offset(r, 0f), strokeWidth = r * 0.3f, cap = StrokeCap.Round)
    drawLine(color.copy(alpha = a), at - Offset(0f, r), at + Offset(0f, r), strokeWidth = r * 0.3f, cap = StrokeCap.Round)
}

/** Two rings and a shower of twinkles; [q] runs from 0 to 1. */
private fun DrawScope.boom(at: Offset, q: Float) {
    if (q <= 0f || q >= 1f) return
    val out = 1f - (1f - q) * (1f - q)
    for (i in 0..1) drawCircle(sparkColors[i].copy(alpha = 1f - q), (30 + 80 * i).dp.toPx() * out, at, style = Stroke(5.dp.toPx() * (1f - q)))
    for (i in 0 until 16) {
        val angle = i * 2f * PI.toFloat() / 16
        spark(at + Offset(cos(angle), sin(angle)) * ((50 + (i % 3) * 25).dp.toPx() * out), 8.dp.toPx() * (1f - q), sparkColors[i % 3], 1f - q)
    }
}

/** The plane that takes off when a request is sent: a pull back, two loops and away. */
@Composable
fun LaunchLayer() {
    var seen by remember { mutableStateOf(Rocket.launches) }
    val now = Rocket.launches
    if (now == seen) return
    val t by rememberClock(now)
    Canvas(Modifier.fillMaxSize()) {
        val start = Offset(size.width * 0.5f, size.height * 0.78f)
        val away = Offset(size.width + 60.dp.toPx(), size.height * 0.06f)
        drawRect(Color.Black.copy(alpha = 0.35f * (1f - ((t - 1600f) / 400f).coerceIn(0f, 1f))))
        boom(start, (t - 350f) / 600f)
        if (t < 350) {
            // Winding up.
            val w = t / 350f
            translate(start.x - 30.dp.toPx() * w, start.y + 24.dp.toPx() * w) { rotate(-40f + sin(t / 18f) * 6f * w, Offset.Zero) { paper(56.dp.toPx() * (0.6f + 0.6f * w)) } }
        } else if (t < 1750) flight(start, away, (t - 350f) / 1400f, 2, 56.dp.toPx())
        boom(Offset(size.width * 0.88f, size.height * 0.12f), (t - 1450f) / 550f)
    }
    if (t >= 2050) seen = now
}

/** A paper rocket that keeps flying in a figure of eight, shedding sparks. */
@Composable
fun RocketHero(modifier: Modifier) {
    val time = rememberClock()
    Canvas(modifier) {
        val t = time.value.toFloat()
        fun at(ms: Float) = Offset(size.width / 2 + sin(ms / 800f) * size.width * 0.36f, size.height / 2 + sin(ms / 400f) * size.height * 0.3f)
        var last = at(t)
        for (i in 1..34) {
            val point = at(t - i * 16f)
            val f = 1f - i / 35f
            drawLine(Color(0xFFFF9EC0).copy(alpha = f), last, point, strokeWidth = 8.dp.toPx() * f, cap = StrokeCap.Round)
            if (i % 4 == 0) spark(point + Offset(sin(i * 2.7f + t / 90f), cos(i * 1.9f + t / 110f)) * (14.dp.toPx() * (1f - f)), 6.dp.toPx() * f, sparkColors[i % 3], f)
            last = point
        }
        val here = at(t)
        val ahead = at(t + 12f) - at(t - 12f)
        val wing = 54.dp.toPx()
        drawCircle(Brush.radialGradient(listOf(Color(0x77FFC9A8), Color.Transparent), here, wing), wing, here)
        translate(here.x, here.y) { rotate(atan2(ahead.y, ahead.x) * 180f / PI.toFloat(), Offset.Zero) { paper(wing) } }
    }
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
        val landed = t >= 1900
        Canvas(Modifier.matchParentSize()) {
            val home = Offset(size.width - 40.dp.toPx(), size.height - 48.dp.toPx())
            if (!landed) flight(Offset(-50.dp.toPx(), size.height * 0.15f), home, t / 1900f, 2, 48.dp.toPx())
            boom(home, (t - 1900f) / 700f)
        }
        if (landed) {
            // A hard shake every couple of seconds, with a soft glow in between.
            val beat = (t - 1900) % 2000
            val shake = if (beat < 600) sin(beat / 600f * 30f) * 18f * (1f - beat / 600f) else 0f
            val bump = if (t < 2300) 1f + 0.4f * sin((t - 1900) / 400f * PI.toFloat()) else 1f + 0.04f * sin(t / 220f)
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 18.dp).graphicsLayer { scaleX = bump; scaleY = bump }
                .size(60.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xE68E2C63), Color(0xCC200A1C))))
                .border(1.5.dp, Color(0x99FF9EC0), CircleShape).clickable { list = true }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(34.dp)) { translate(center.x, center.y) { rotate(-28f + shake, Offset.Zero) { paper(size.width) } } }
                Text("${waiting.size}", Modifier.align(Alignment.TopEnd).padding(3.dp).clip(CircleShape).background(Pop).padding(horizontal = 5.dp), color = Ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    if (list) AlertDialog(onDismissRequest = { list = false }, containerColor = Sheet,
        title = { Text(if (waiting.size == 1) "1 person wants to message you" else "${waiting.size} people want to message you") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (waiting.isEmpty()) Text("No requests right now.", color = Dim)
                waiting.forEach { ask ->
                    val person = store.peers[ask.id]
                    if (person != null) PersonRow(person.name, if (ask.kind == "movie") "🍿 Popcorn invite" else person.interests.joinToString(" • "), person.card, person.id) { picked = ask; list = false }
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
                Tag(p.id)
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
