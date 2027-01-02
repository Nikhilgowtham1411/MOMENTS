package com.moments.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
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
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.exp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.interaction.MutableInteractionSource

private val times = listOf(30, 60, 120, 360, 1440)
fun ttlLabel(m: Int) = if (m == 0) "never" else if (m < 60) "$m min" else if (m <= 1440) "${m / 60} h" else "${m / 1440} days"

@Composable
fun NearbySettings(store: Store) {
    val ctx = LocalContext.current
    fun save(show: Boolean = store.showNearby, full: Boolean = store.fullCard, t: Int = store.ttl) { store.setNearby(show, full, t); Link.refresh(); Link.hello() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (Link.allowed(ctx)) save(show = true) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NameField(store)
        Text("My profile in Nearby", color = Color.White)
        Choices(listOf("Show me", "Don't show"), if (store.showNearby) 0 else 1) {
            if (it != 0) { save(show = false); Cloud.hide() } else if (Cloud.on || Link.allowed(ctx)) save(show = true) else ask.launch(Link.permissions())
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
    PersonRow(person.name, if (common.isEmpty()) person.interests.take(2).joinToString(" • ") else "You both like " + common.joinToString(", "), person.card, person.id, onClick)
}

@Composable
fun Nearby(store: Store, onActivity: () -> Unit, onPerson: (String) -> Unit, onChat: (String) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Person?>(null) }
    val people = Link.online.keys.mapNotNull { store.peers[it] }.filter { it.id !in store.blocked }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).padding(bottom = 90.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopBar("Orbit") {
            IconButton({ settings = true }) { Icon(Icons.Default.Settings, "Nearby settings", tint = Color.White) }
            Bell(store, onActivity)
        }
        ModePills(mode) { mode = it }
        if (mode == 0 && Cloud.on) OnlineNear(store) { picked = it }
        if (!Cloud.on) GoLive(store)
        if (mode == 1) RandomPane(store, onPerson, onChat)
        else if (!Cloud.on) {
        if (store.showNearby) {
            Orbit(true)
            Center(if (people.isEmpty()) "Scanning around you…" else "${people.size} found, still scanning")
            TextButton({ Link.restart() }, Modifier.align(Alignment.CenterHorizontally)) { Text("Scan again", color = Pop) }
        }
        people.forEach { p -> ShortCard(store, p) { picked = p } }
        }
    }
    }

    if (settings) AlertDialog(onDismissRequest = { settings = false }, containerColor = Sheet,
        confirmButton = { TextButton({ settings = false }) { Text("Done", color = Pop) } },
        title = { Text("Nearby settings") }, text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { NearbySettings(store); SilencedList(store) } })
    picked?.let { PersonDialog(store, it, onPerson, onChat) { picked = null } }
}

/**
 * The Near by / Random switch in Moments colours: a glowing blob springs to the chosen side with a
 * burst of sparks. Radar rings pulse for Near by, lights circle for Random.
 */
@Composable
private fun ModePills(mode: Int, pick: (Int) -> Unit) {
    // Both clocks are read only while drawing, so nothing is rebuilt on each frame.
    val since = rememberClock(mode)
    val time = rememberClock()
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(50)
    Box(Modifier.fillMaxWidth().height(68.dp).clip(shape).background(Color(0xE61A0A22)).border(1.dp, Color(0x66FF9EC0), shape)) {
        Canvas(Modifier.matchParentSize()) {
            val t = since.value
            val now = time.value
            // Overshoots a little and settles.
            val p = (1.0 - exp(-t / 120.0) * cos(t / 85.0)).toFloat()
            val from = (1 - mode).toFloat()
            val at = from + (mode - from) * p
            val half = size.width / 2
            val pad = 5.dp.toPx()
            val stretch = (1f - (t / 450f).coerceIn(0f, 1f)) * half * 0.2f
            val left = at * half + pad - stretch / 2
            val wide = half - 2 * pad + stretch
            val high = size.height - 2 * pad
            val round = CornerRadius(high / 2)
            val mid = size.height / 2
            val cx = at * half + half / 2

            // Little stars twinkle on the side that is not chosen.
            val other = (1 - mode) * half
            for (i in 0..6) {
                val light = 0.5f + 0.5f * sin(now / 300f + i * 1.9f)
                drawCircle(Color(0xFFFFC9A8).copy(alpha = 0.5f * light), (1f + light) * 1.2.dp.toPx(),
                    Offset(other + half * (0.1f + 0.13f * i), size.height * (if (i % 2 == 0) 0.22f else 0.78f)))
            }

            val breathe = 0.5f + 0.5f * sin(now / 420f)
            for (i in 3 downTo 1) {
                val g = i * 2.5.dp.toPx() * (0.6f + 0.4f * breathe)
                drawRoundRect(Color(0xFFFF6F91).copy(alpha = 0.13f), Offset(left - g, pad - g), Size(wide + 2 * g, high + 2 * g), CornerRadius(high / 2 + g))
            }
            drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF6F91), Color(0xFFB9A5E2)), Offset(left, 0f), Offset(left + wide, size.height)),
                Offset(left, pad), Size(wide, high), round)

            clipPath(Path().apply { addRoundRect(RoundRect(left, pad, left + wide, pad + high, round)) }) {
                // A shine sweeps across.
                val x = left - wide * 0.5f + (now % 2200) / 2200f * wide * 2f
                drawLine(Color.White.copy(alpha = 0.35f), Offset(x, pad + high + 10f), Offset(x + high * 0.7f, pad - 10f), 14.dp.toPx())
                if (mode == 0) for (k in 0..2) {
                    val q = ((now + k * 600) % 1800) / 1800f
                    drawCircle(Color.White.copy(alpha = 0.55f * (1f - q)), high * 0.2f + wide * 0.5f * q, Offset(cx, mid), style = Stroke(2.dp.toPx()))
                }
            }
            if (mode == 1) for (i in 0..2) for (k in 0..5) {
                val a = now / 520f + i * 2f * PI.toFloat() / 3f - k * 0.13f
                drawCircle(Color.White.copy(alpha = 0.95f * (1f - k / 6f)), (3.6f - k * 0.45f).dp.toPx(),
                    Offset(cx + cos(a) * wide * 0.42f, mid + sin(a) * high * 0.4f))
            }

            // Sparks fly when the blob lands.
            if (t in 110..750) {
                val q = (t - 110) / 640f
                for (i in 0..13) {
                    val a = i * 2f * PI.toFloat() / 14f
                    drawCircle(Color(0xFFFFE3C2).copy(alpha = 1f - q), (1f - q) * 4.5.dp.toPx(),
                        Offset(cx + cos(a) * (wide * 0.3f + q * wide * 0.45f), mid + sin(a) * (high * 0.2f + q * high * 0.6f)))
                }
            }
        }
        Row(Modifier.matchParentSize()) {
            listOf("✈ Near by", "✦ Random").forEachIndexed { i, label ->
                val on = mode == i
                Box(Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) {
                    if (!on) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); pick(i) }
                }, contentAlignment = Alignment.Center) {
                    Text(label, Modifier.graphicsLayer {
                        val s = if (on) 1.06f + 0.04f * sin(time.value / 300f) else 0.94f
                        scaleX = s; scaleY = s
                    }, color = if (on) Ink else Color(0xCCFFFFFF), fontSize = 19.sp, fontFamily = Serif, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

/** With location allowed all the time, people near me hear about it even while Moments is closed. */
@Composable
private fun ClosedAlerts() {
    if (Build.VERSION.SDK_INT < 29) return
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    val owner = LocalLifecycleOwner.current
    // Read again on coming back from the phone's settings.
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) allowed = ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    if (allowed) Text("✓ Nearby alerts work while Moments is closed (checked about every 15 minutes).", color = Color(0xFF5BE38B), fontSize = 12.sp)
    else if (canLocate(ctx)) {
        Text("For nearby alerts while Moments is closed, choose Location → \"Allow all the time\". Your exact place is never shown to anyone.", color = Dim, fontSize = 12.sp)
        TextButton({ ask.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) { Text("Allow all the time", color = Pop) }
    }
}

/** People from anywhere on Moments, by how far they are. Distances are approximate and places are never shown. */
@Composable
private fun OnlineNear(store: Store, onPick: (Person) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var km by rememberSaveable { mutableStateOf(Near.km(ctx)) }
    var people by remember { mutableStateOf(listOf<Person>()) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val ranges = listOf(1, 3, 5, 11)
    fun look() {
        if (busy) return
        busy = true; note = ""
        scope.launch {
            try {
                val at = whereAmI(ctx)
                if (at == null) { note = "Turn on Location and allow it, then try again."; busy = false; return@launch }
                Cloud.location(at.latitude, at.longitude)
                people = Cloud.nearby(km)
                if (people.isEmpty()) note = "Nobody within $km km right now."
                runCatching { Cloud.near() }
            } catch (e: CloudError) { note = e.message.orEmpty() }
            busy = false
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { look() }
    fun search() {
        if (canLocate(ctx)) look()
        else ask.launch(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    // Someone who chose to be shown sees the list straight away.
    LaunchedEffect(Unit) { if (store.showNearby && canLocate(ctx)) look() }
    Column(Modifier.fillMaxWidth().glass(18).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Find people online", color = Color.White, fontWeight = FontWeight.SemiBold)
        Choices(listOf("🟢 Show me", "🙈 Hide me"), if (store.showNearby) 0 else 1) {
            store.setNearby(it == 0, store.fullCard, store.ttl); Link.refresh()
            if (it == 0) search() else { people = emptyList(); note = ""; Cloud.hide() }
        }
        if (store.showNearby) {
            Choices(listOf("1 km", "3 km", "5 km", "11 km"), ranges.indexOf(km)) { km = ranges[it]; Near.save(ctx, km); people = emptyList(); note = "" }
            BigButton(if (busy) "Searching…" else "Search") { search() }
            Text("You stay on this list even after closing the app, until you choose Hide me.", color = Dim, fontSize = 12.sp)
            ClosedAlerts()
        } else Text("You are hidden: nobody can find you, and you cannot see the list.", color = Dim, fontSize = 12.sp)
        if (note.isNotEmpty()) Text(note, color = Pop, fontSize = 13.sp)
    }
    people.forEach { p -> ShortCard(store, p) { onPick(p) } }
}

@Composable
fun PersonDialog(store: Store, p: Person, onPerson: (String) -> Unit, onChat: (String) -> Unit, close: () -> Unit) {
    val open = p.openCard || p.id in store.friends
    AlertDialog(onDismissRequest = close, containerColor = Sheet,
        title = { Text(p.name) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Avatar(p.card, 96)
                Text(p.interests.joinToString(" • "), textAlign = TextAlign.Center)
                if (!open) Text("Full card opens only after you become friends.", color = Dim, textAlign = TextAlign.Center)
            }
        },
        confirmButton = { TextButton({ close(); if (p.id in store.accepted) onChat(p.id) else Link.ask(p.id, "hi") }) { Text(if (p.id in store.accepted) "Open chat" else "Send request", color = Pop) } },
        dismissButton = { if (open) TextButton({ close(); onPerson(p.id) }) { Text("View full card", color = Color.White) } })
}

/** Random is a search: pick interests, then suggestions appear. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RandomPane(store: Store, onPerson: (String) -> Unit, onChat: (String) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var word by remember { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var done by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Person?>(null) }
    val shown = (store.interests + allInterests + store.interestsExtra).distinct()
    var online by remember { mutableStateOf(listOf<Person>()) }
    var error by remember { mutableStateOf("") }
    val found = (online + Link.online.keys.mapNotNull { store.peers[it] }.filter { p -> p.interests.any { it in store.interests } })
        .distinctBy { it.id }.filter { it.id !in store.blocked }
    LaunchedEffect(searching) {
        if (searching) {
            error = ""
            if (Cloud.on) try { online = Cloud.search("", store.interests.toList()) } catch (e: CloudError) { error = e.message.orEmpty() }
            delay(1200); searching = false; done = true
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Your interests", color = Color.White)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { i ->
                FilterChip(i in store.interests, { store.toggleInterest(i); Link.hello(); done = false }, { Text(i) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Pop, selectedLabelColor = Ink))
            }
            AssistChip({ adding = true }, { Text("+ Add your own", color = Pop) })
        }
        if (store.interests.isEmpty()) Text("Pick at least one interest to use Random.", color = Pop, fontSize = 13.sp)
        else BigButton("Search") { done = false; searching = true }
        if (searching) Orbit(true)
        if (done && store.interests.isNotEmpty()) {
            Text("Suggested for you", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (error.isNotEmpty()) Text(error, color = Rose)
            else if (found.isEmpty()) Text("Nobody with these interests yet. People appear here after they turn on Show me.", color = Dim)
            found.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { p ->
                        Column(Modifier.weight(1f).glass(22).clickable { picked = p }.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Avatar(p.card, 72)
                            Text(p.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(p.interests.filter { it in store.interests }.joinToString(", "), color = Dim, fontSize = 12.sp, maxLines = 1)
                            TextButton({ store.toggleFollow(p.id) }) { Text(if (p.id in store.following) "Following" else "Follow", color = Pop) }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    if (adding) AlertDialog(onDismissRequest = { adding = false }, containerColor = Sheet,
        title = { Text("Add interest") }, text = { Field(word, "Interest") { word = it.take(20) } },
        confirmButton = { TextButton({ store.addInterest(word); word = ""; adding = false; done = false; Link.hello() }) { Text("Add", color = Pop) } })
    picked?.let { PersonDialog(store, it, onPerson, onChat) { picked = null } }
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
