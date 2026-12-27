package com.moments.app

import android.os.Bundle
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        val store = Store(applicationContext)
        setContent {
            MaterialTheme(darkColorScheme(primary = Pop, onPrimary = Ink, background = Ink, surface = Panel, onSurface = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = Ink, contentColor = Color.White) { App(store) }
            }
        }
    }
}

/** Routes: home, chats, nearby, moments, me, activity, movie, chat:<name>, card:<name> */
@Composable
private fun App(store: Store) {
    var splash by rememberSaveable { mutableStateOf(true) }
    var stack by rememberSaveable { mutableStateOf(listOf("home")) }
    val holder = rememberSaveableStateHolder()
    val route = stack.last()
    fun go(r: String) { if (r != route) stack = stack + r }
    fun back() { if (stack.size > 1) { holder.removeState(route); stack = stack.dropLast(1) } }
    fun tab(r: String) { stack = if (r == "home") listOf("home") else listOf("home", r) }
    fun person(n: String) = if (n.isEmpty()) tab("me") else go("card:$n")
    val tabs = listOf(Triple("home", "Home", Icons.Default.Home), Triple("chats", "Chat", Icons.Default.ChatBubble), Triple("nearby", "Nearby", Icons.Default.NearMe),
        Triple("moments", "Moments", Icons.Default.AutoAwesome), Triple("me", "My Card", Icons.Default.Badge))

    val phase = when { splash -> 0; !store.loggedIn -> 1; else -> 2 }
    AnimatedContent(phase, transitionSpec = { (fadeIn(tween(450)) + slideInVertically(tween(450)) { it / 8 }) togetherWith fadeOut(tween(250)) }, label = "phase") { p ->
        when (p) {
            0 -> Splash { splash = false }
            1 -> Box(Modifier.safeDrawingPadding()) { Auth(store) }
            else -> {
                BackHandler(stack.size > 1) { back() }
                Scaffold(containerColor = Ink, bottomBar = {
                    if (route in tabs.map { it.first }) NavigationBar(containerColor = Panel) {
                        tabs.forEach { (r, label, icon) ->
                            NavigationBarItem(route == r, { tab(r) },
                                { Icon(icon, null) }, label = { Text(label, maxLines = 1, fontSize = 11.sp) },
                                colors = NavigationBarItemDefaults.colors(selectedIconColor = Ink, indicatorColor = Pop, selectedTextColor = Pop, unselectedIconColor = Dim, unselectedTextColor = Dim))
                        }
                    }
                }) { pad ->
                    AnimatedContent(route, Modifier.padding(pad).consumeWindowInsets(pad).imePadding(), transitionSpec = {
                        (slideInHorizontally(tween(280)) { it / 5 } + fadeIn(tween(280))) togetherWith fadeOut(tween(180))
                    }, label = "route") { r ->
                        holder.SaveableStateProvider(r) {
                            when {
                                r == "home" -> Home(store, { go("movie") }, { tab("nearby") }, { go("activity") }, ::person)
                                r == "chats" -> Chats(store, { go("activity") }) { go("chat:$it") }
                                r == "nearby" -> Nearby(store, { go("activity") }, ::person) { go("chat:$it") }
                                r == "moments" -> Feed(store, { go("activity") }, ::person)
                                r == "me" -> CardWeb(store, null) { go("activity") }
                                r == "activity" -> ActivityScreen(store, ::back, ::person)
                                r == "movie" -> Movie(store, ::back, ::person) { go("chat:$it") }
                                r.startsWith("chat:") -> r.removePrefix("chat:").let { n -> ChatThread(store, n, ::back) { person(n) } }
                                else -> PersonCard(store, r.removePrefix("card:"), ::back) { go("chat:$it") }
                            }
                        }
                    }
                }
            }
        }
    }
}
