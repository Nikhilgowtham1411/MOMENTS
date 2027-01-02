package com.moments.app

import kotlinx.coroutines.launch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun Tile(title: String, sub: String, icon: ImageVector, a: Color, b: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(topStart = 40.dp, topEnd = 14.dp, bottomEnd = 40.dp, bottomStart = 14.dp)).background(Brush.linearGradient(listOf(a, b))).clickable(onClick = onClick).padding(16.dp)) {
        Icon(icon, null, tint = Color.White)
        Spacer(Modifier.height(14.dp))
        Text(title, color = Color.White, fontSize = 22.sp, fontFamily = Serif, fontWeight = FontWeight.SemiBold)
        Text(sub, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
    }
}

@Composable
fun Bell(store: Store, onClick: () -> Unit) {
    IconButton(onClick) {
        BadgedBox(badge = { if (store.unread > 0) Badge { Text("${store.unread}") } }) { Icon(Icons.Default.Notifications, "Notifications", tint = Color.White) }
    }
}

@Composable
fun Hub(store: Store, onMovie: () -> Unit, onActivity: () -> Unit, onEvents: () -> Unit) {
    var building by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TopBar("Outings") { Bell(store, onActivity) }
        Text("What's the plan today?", color = Pop, fontSize = 18.sp)
        Tile("Movie", "Find company for today's show", Icons.Default.Movie, Color(0xFFD9704A), Color(0xFF8E2C63), Modifier.fillMaxWidth(), onMovie)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Tile("Events", "Voice, video & meet up", Icons.Default.Celebration, Color(0xFF7A3FB0), Color(0xFF34205E), Modifier.weight(1f).rotate(-2f), onEvents)
            Tile("Travel", "Coming soon", Icons.Default.Train, Color(0xFF2C7D86), Color(0xFF1B2E5C), Modifier.weight(1f).rotate(2f)) { building = "Travel" }
        }
        Tile("＋", "Start a group call or meet up", Icons.Default.Add, Color(0xFFB03F6E), Color(0xFF3A1D55), Modifier.fillMaxWidth(), onEvents)
    }
    building?.let { title ->
        AlertDialog(onDismissRequest = { building = null }, containerColor = Sheet,
            confirmButton = { TextButton({ building = null }) { Text("Got it", color = Pop) } },
            title = { Text("$title is still being built") },
            text = { Text("Under process. Safety precautions when meeting people:\n\n• Meet only in public places\n• Tell a friend where you are going\n• Never share OTP, ticket QR, PNR or home address\n• Don't send money to anyone\n• Leave and report if you feel unsafe") })
    }
}

/** The shape of a post, breathing while the real one is on its way. */
@Composable
private fun Ghost() {
    val t by rememberClock()
    val soft = Color.White.copy(alpha = 0.08f + 0.07f * kotlin.math.sin(t / 260f))
    Column(Modifier.fillMaxWidth().glass(30).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(soft))
            Box(Modifier.padding(start = 10.dp).width(120.dp).height(14.dp).clip(CircleShape).background(soft))
        }
        Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(22.dp)).background(soft))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Feed(store: Store, onActivity: () -> Unit, onPerson: (String) -> Unit, onCreate: () -> Unit, onExplore: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pulling by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(Cloud.on) }
    LaunchedEffect(Unit) { if (Cloud.on) runCatching { Cloud.refresh() }; loading = false }
    PullToRefreshBox(pulling, {
        pulling = true
        scope.launch {
            runCatching { if (Cloud.on) { Cloud.sync(); Cloud.refresh() } else Link.refresh() }
            pulling = false
        }
    }, Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { TopBar("✦ Moments") {
            IconButton(onExplore) { Icon(Glyphs.Explore, "Explore and search", tint = Color.White) }
            Bell(store, onActivity)
        } }
        item { StoryRow(store, onCreate) }
        item { NotifyCheck(onlyProblems = true) }
        if (!Cloud.on) item { BigButton("Go online: log in or create account") { store.logout() } }
        else if (Cloud.problem.isNotEmpty()) item { Text(Cloud.problem, color = Rose, fontSize = 12.sp) }
        if (store.posts.any { it.authorId == "sample" }) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sample posts are shown below.", Modifier.weight(1f), color = Dim, fontSize = 12.sp)
                TextButton({ store.removeSamples() }) { Text("Remove samples", color = Pop, fontSize = 12.sp) }
            }
        }
        if (store.posts.isEmpty() && loading) items(2) { Ghost() }
        else if (store.posts.isEmpty()) item {
            Column(Modifier.fillMaxWidth().glass(30).padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("✿", color = Pop, fontSize = 48.sp)
                Text("Nothing has bloomed yet", color = Color.White, fontSize = 18.sp)
                Text("Tap + to share the first moment, or pull down to look again.", color = Dim, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
        }
        items(store.posts.filter { it.authorId !in store.blocked }, key = { "${it.authorId}:${it.id}" }) { PostCard(store, it, onPerson) }
    }
    // Always in reach, however far the feed is scrolled.
    Box(Modifier.align(Alignment.BottomEnd).padding(18.dp).size(56.dp).clip(CircleShape)
        .background(Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF6F91)))).clickable(onClick = onCreate), contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Add, "New post", Modifier.size(30.dp), tint = Ink)
    }
    }
}
