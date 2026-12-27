package com.moments.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val times = listOf(30, 60, 120, 360, 1440)
fun ttlLabel(m: Int) = if (m < 60) "$m min" else "${m / 60} h"

@Composable
fun NearbySettings(store: Store) {
    val ctx = LocalContext.current
    fun save(show: Boolean = store.showNearby, full: Boolean = store.fullCard, t: Int = store.ttl) { store.setNearby(show, full, t); Link.refresh(); Link.hello() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (Link.allowed(ctx)) save(show = true) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NameField(store)
        Text("My profile in Nearby", color = Color.White)
        Choices(listOf("Show me", "Don't show"), if (store.showNearby) 0 else 1) {
            if (it != 0) save(show = false) else if (Link.allowed(ctx)) save(show = true) else ask.launch(Link.permissions())
        }
        Text("Strangers who find me can", color = Color.White)
        Choices(listOf("See full card", "Only message"), if (store.fullCard) 0 else 1) { save(full = it == 0) }
        Text("Stranger messages vanish after", color = Color.White)
        Choices(times.map(::ttlLabel), times.indexOf(store.ttl)) { save(t = times[it]) }
    }
}

@Composable
private fun NameField(store: Store) {
    var name by rememberSaveable { mutableStateOf(store.card.name.takeIf { it != "You" } ?: "") }
    Field(name, "Your name (others see this)") {
        name = it.take(24)
        if (name.isNotBlank()) { store.saveCard(store.card.copy(name = name.trim())); Link.hello() }
    }
}

/** Shown until this phone is visible to real people around it. */
@Composable
fun GoLive(store: Store) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(Link.allowed(ctx)) }
    fun start() { store.setNearby(true, store.fullCard, store.ttl); Link.refresh() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = Link.allowed(ctx); if (allowed) start() }
    if (store.showNearby && allowed) {
        Column(Modifier.fillMaxWidth().glass(18).padding(14.dp)) {
            Text("🟢 Live • ${Link.online.size} ${if (Link.online.size == 1) "person" else "people"} nearby", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(if (Link.error.isNotEmpty()) Link.error else "Keep Bluetooth, Wi-Fi and Location on. The other phone needs Moments open and live too.", color = if (Link.error.isNotEmpty()) Rose else Dim, fontSize = 12.sp)
            if (Link.error.isNotEmpty()) TextButton({ Link.restart() }) { Text("Try again", color = Pop) }
        }
    } else Column(Modifier.fillMaxWidth().glass(18).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("🙈 You are hidden and cannot see anyone.", color = Color.White)
        NameField(store)
        BigButton("Go live") {
            if (store.card.name != "You") if (Link.allowed(ctx)) { allowed = true; start() } else ask.launch(Link.permissions())
        }
        if (store.card.name == "You") Text("Type your name first.", color = Dim, fontSize = 12.sp)
    }
}

@Composable
private fun ShortCard(store: Store, person: Person, onClick: () -> Unit) {
    val common = person.interests.filter { it in store.interests }
    PersonRow(person.name, if (common.isEmpty()) person.interests.take(2).joinToString(" • ") else "You both like " + common.joinToString(", "), person.card, onClick)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Nearby(store: Store, onActivity: () -> Unit, onPerson: (String) -> Unit, onChat: (String) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Person?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var match by rememberSaveable { mutableStateOf<String?>(null) }
    var turn by rememberSaveable { mutableStateOf(0) }

    val people = Link.online.keys.mapNotNull { store.peers[it] }.filter { it.id !in store.blocked }
        .sortedByDescending { p -> p.interests.count { it in store.interests } }
    fun hello(id: String) { if (id in store.accepted) onChat(id) else Link.ask(id, "hi") }

    LaunchedEffect(searching, people.size) {
        if (searching && people.isNotEmpty()) {
            delay(2500)
            // People sharing an interest come first; Next walks through them.
            val pool = people.filter { p -> p.interests.any { it in store.interests } }.ifEmpty { people }
            match = pool[turn % pool.size].id
            searching = false
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopBar("Nearby") {
            IconButton({ settings = true }) { Icon(Icons.Default.Settings, "Nearby settings", tint = Color.White) }
            Bell(store, onActivity)
        }
        GoLive(store)
        Choices(listOf("Around me", "Random"), mode) { mode = it }
        Text("My interests", color = Color.White)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            allInterests.forEach { i ->
                FilterChip(i in store.interests, { store.toggleInterest(i); Link.hello() }, { Text(i) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Pop, selectedLabelColor = Ink))
            }
        }
        if (mode == 0) {
            people.forEach { p -> ShortCard(store, p) { picked = p } }
            if (people.isEmpty() && store.showNearby) { Orbit(true); Center("Looking for people around you…") }
        } else {
            Orbit(searching)
            val found = people.firstOrNull { it.id == match }
            when {
                !store.showNearby -> Center("Go live to find a random match.")
                searching -> Center(if (people.isEmpty()) "No one nearby yet. Still looking…" else "Looking for someone who likes what you like…")
                found != null -> {
                    Center("Found a match!")
                    ShortCard(store, found) { picked = found }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton(if (found.id in Link.asked) "Waiting…" else "Say hi", Modifier.weight(1f)) { hello(found.id) }
                        BigButton("Next", Modifier.weight(1f), Panel, Color.White) { turn++; match = null; searching = true }
                    }
                }
                else -> BigButton("Find a random match") { searching = true }
            }
        }
    }

    if (settings) AlertDialog(onDismissRequest = { settings = false }, containerColor = Sheet,
        confirmButton = { TextButton({ settings = false }) { Text("Done", color = Pop) } },
        title = { Text("Nearby settings") }, text = { Column(Modifier.verticalScroll(rememberScrollState())) { NearbySettings(store) } })

    picked?.let { p ->
        val open = p.openCard || p.id in store.friends
        AlertDialog(onDismissRequest = { picked = null }, containerColor = Sheet,
            title = { Text(p.name) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Avatar(p.card, 96)
                    Text(p.interests.joinToString(" • "), textAlign = TextAlign.Center)
                    if (!open) Text("Full card opens only after you become friends.", color = Dim, textAlign = TextAlign.Center)
                }
            },
            confirmButton = { TextButton({ picked = null; hello(p.id) }) { Text(if (p.id in store.accepted) "Open chat" else "Send request", color = Pop) } },
            dismissButton = { if (open) TextButton({ picked = null; onPerson(p.id) }) { Text("View full card", color = Color.White) } })
    }
}

@Composable
private fun Center(text: String) = Text(text, Modifier.fillMaxWidth(), color = Color.White, textAlign = TextAlign.Center, fontSize = 16.sp)

/** You in the middle; lights circle around while searching. */
@Composable
private fun Orbit(active: Boolean) {
    val spin = if (active) rememberInfiniteTransition(label = "orbit").animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "a") else null
    Canvas(Modifier.fillMaxWidth().height(220.dp)) {
        val t = spin?.value ?: 0f
        val max = size.height / 2
        for (i in 1..3) drawCircle(Color.White.copy(alpha = 0.14f), max * i / 3.2f, style = Stroke(1.dp.toPx()))
        if (active) {
            drawCircle(Pop.copy(alpha = 1f - t), max * t, style = Stroke(3.dp.toPx()))
            listOf(Pop, Rose, Color.White, Color(0xFFB9A5E2)).forEachIndexed { i, col ->
                val ring = max * (1 + i % 3) / 3.2f
                val a = (t * (if (i % 2 == 0) 1 else -1) + i * 0.27f) * 2f * PI.toFloat()
                for (k in 0..6) {
                    val b = a - k * 0.09f * (if (i % 2 == 0) 1 else -1)
                    drawCircle(col.copy(alpha = 1f - k / 7f), (8 - k).dp.toPx(), center + Offset(cos(b) * ring, sin(b) * ring))
                }
            }
        }
        drawCircle(Pop, 16.dp.toPx())
    }
}
