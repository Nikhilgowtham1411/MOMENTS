package com.moments.app

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        val store = Shared.store(applicationContext)
        // No screenshots or screen recordings of people's posts, cards and chats.
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        Notes.channels(applicationContext)
        Notes.schedule(applicationContext)
        getSystemService(android.app.NotificationManager::class.java).deleteNotificationChannel("pulse")
        Updates.schedule(applicationContext)
        if (savedInstanceState == null) { Inbox.read(this, intent, store); Jump.read(intent) }
        setContent {
            MaterialTheme(darkColorScheme(primary = Pop, onPrimary = Ink, background = Ink, surface = Panel, onSurface = Color.White), typography = appTypography()) {
                Surface(Modifier.fillMaxSize(), color = Ink, contentColor = Color.White) {
                    Box(Modifier.fillMaxSize().backdrop(store.card)) { App(store) }
                    LaunchLayer()
                    BurstLayer()
                    CallLayer()
                    UpdatePrompt()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Inbox.read(this, intent, Link.current())
        Jump.read(intent)
    }

    override fun onStart() { super.onStart(); Rocket.opens++; Link.visible(true); }
    override fun onStop() { Link.visible(false); super.onStop() }
}

/** Routes: home, chats, nearby, moments, me, activity, movie, chat:<name>, card:<name> */
@Composable
private fun App(store: Store) {
    var splash by rememberSaveable { mutableStateOf(true) }
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var stack by rememberSaveable { mutableStateOf(listOf("home")) }
    val holder = rememberSaveableStateHolder()
    val route = stack.last()
    fun go(r: String) { if (r != route) stack = stack + r }
    fun back() { if (stack.size > 1) { holder.removeState(route); stack = stack.dropLast(1) } }
    fun tab(r: String) { stack = if (r == "home") listOf("home") else listOf("home", r) }
    fun person(n: String) = if (n.isEmpty()) tab("me") else go("card:$n")
    val tabs = listOf(Triple("home", "Bloom", Glyphs.Bloom), Triple("chats", "Whisper", Glyphs.Whisper), Triple("nearby", "Orbit", Glyphs.Radar),
        Triple("moments", "Outings", Glyphs.Adda), Triple("me", "My ID", Glyphs.Id))

    LaunchedEffect(Cloud.on, store.loggedIn) { if (Cloud.on && store.loggedIn) runCatching { Cloud.mail() }.onFailure { Cloud.skipMail() } }
    val phase = when { splash -> 0; !store.loggedIn || Cloud.entering -> 1; Cloud.on && Cloud.mailNeeded -> 4; Cloud.on && !Cloud.mailKnown -> 5; else -> 2 }
    AnimatedContent(phase, transitionSpec = { (fadeIn(tween(450)) + slideInVertically(tween(450)) { it / 8 }) togetherWith fadeOut(tween(250)) }, label = "phase") { p ->
        when (p) {
            0 -> Splash { splash = false }
            1 -> Box(Modifier.safeDrawingPadding()) { Auth(store) }
            4 -> Box(Modifier.safeDrawingPadding()) { MailScreen(store) }
            5 -> Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { RocketHero(Modifier.fillMaxWidth().height(220.dp)) }
            else -> {
                BackHandler(stack.size > 1) { back() }
                SharedIn(store) { go(it) }
                LaunchedEffect(Unit) { Link.refresh() }
                LaunchedEffect(Unit) { Cloud.keepUp() }
                LaunchedEffect(Cloud.on, store.showNearby) { runCatching { Near.arrive(context) } }
                LaunchedEffect(Jump.route) {
                    val to = Jump.route
                    if (to == "review") {
                        Jump.route = ""
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://moments-team.pages.dev/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    } else if (to.isNotEmpty()) { Jump.route = ""; if (to in tabs.map { it.first }) tab(to) else go(to) }
                }
                LaunchedEffect(Link.openNow) { Link.openNow?.let { Link.openNow = null; go("chat:$it") } }
                // Phone to phone requests have no rocket to wait in, so they still ask straight away.
                Link.incoming.firstOrNull { !Cloud.isCloud(it.id) }?.let { ask -> Invite(store, ask) }
                Scaffold(containerColor = Color.Transparent, contentColor = Color.White, bottomBar = {
                    if (route in tabs.map { it.first }) Dock(tabs, route, waitingRequests(store).size, ::tab)
                }) { pad ->
                    AnimatedContent(route, Modifier.padding(pad).consumeWindowInsets(pad).imePadding(), transitionSpec = {
                        fadeIn(tween(160)) togetherWith fadeOut(tween(90))
                    }, label = "route") { r ->
                        Box(Modifier.fillMaxSize()) {
                        holder.SaveableStateProvider(r) {
                            when {
                                r == "home" -> Feed(store, { go("activity") }, ::person, { go("create") }) { go("explore") }
                                r == "create" -> Create(store, ::back) { tab("home") }
                                r == "chats" -> Chats(store, { go("activity") }) { go("chat:$it") }
                                r == "nearby" -> Nearby(store, { go("activity") }, ::person) { go("chat:$it") }
                                r == "moments" -> Hub(store, { go("movie") }, { go("activity") }, { go("events") })
                                r == "events" -> Events(store, ::back)
                                r == "explore" -> Explore(store, ::back, ::person) { go("chat:$it") }
                                r == "me" -> Column(Modifier.fillMaxSize()) {
                                    VerifyStrip { go("verify") }
                                    PrivacyRow()
                                    Box(Modifier.weight(1f)) { CardWeb(store, null, { go("create") }) { go("activity") } }
                                }
                                r == "verify" -> VerifyScreen(store, ::back)
                                r == "activity" -> ActivityScreen(store, ::back, ::person)
                                r == "movie" -> Movie(store, ::back, ::person) { go("chat:$it") }
                                r.startsWith("chat:") -> r.removePrefix("chat:").let { n -> ChatThread(store, n, ::back) { person(n) } }
                                else -> PersonCard(store, r.removePrefix("card:"), ::back) { go("chat:$it") }
                            }
                        }
                        // Waiting requests follow me around the main screens.
                        if (r == "nearby") RequestRocket(store, ::person)
                        }
                    }
                }
            }
        }
    }
}

/** Floating glass dock with Nearby raised in the middle. */
@Composable
private fun Dock(tabs: List<Triple<String, String, androidx.compose.ui.graphics.vector.ImageVector>>, route: String, requests: Int, onTab: (String) -> Unit) {
    Row(Modifier.navigationBarsPadding().padding(horizontal = 18.dp, vertical = 6.dp).fillMaxWidth()
        .background(Color(0xE61A0A22), RoundedCornerShape(36.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(36.dp)).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        tabs.forEach { (r, label, icon) ->
            val on = route == r
            Column(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, null) { onTab(r) }, horizontalAlignment = Alignment.CenterHorizontally) {
                val big = r == "nearby"
                Box(Modifier.size(if (big) 40.dp else 28.dp).clip(CircleShape)
                    .background(if (big) Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF6F91))) else SolidColor(if (on) Color(0x33FFB08F) else Color.Transparent)),
                    contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(20.dp), tint = if (big) Ink else if (on) Pop else Dim) }
                if (big && requests > 0) Text("✈ $requests", color = Pop, fontSize = 9.sp, maxLines = 1)
                Text(label, color = if (on) Pop else Dim, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

/** Someone nearby wants to chat; shown on whichever screen is open. */
@Composable
private fun Invite(store: Store, ask: Ask) {
    val person = store.peers[ask.id] ?: return
    AlertDialog(onDismissRequest = {}, containerColor = Sheet,
        title = { Text(if (ask.kind == "movie") "🍿 Popcorn invite" else "A stranger wants to chat") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PersonRow(person.name, person.interests.joinToString(" • "), person.card) {}
                Text("Chat opens only if you accept.", color = Dim)
            }
        },
        confirmButton = { TextButton({ Link.answer(ask.id, true) }) { Text("Accept", color = Pop) } },
        dismissButton = { TextButton({ Link.answer(ask.id, false) }) { Text("No", color = Dim) } })
}
