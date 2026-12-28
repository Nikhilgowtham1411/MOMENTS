package com.moments.app

import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

private val Petal = Color(0xFFFF9EC0)

@Composable
fun StoryRow(store: Store, onCreate: () -> Unit) {
    var viewing by remember { mutableStateOf<String?>(null) }
    Column {
        Text("Moments", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            @Composable
            fun tile(label: String, photo: String, onClick: () -> Unit) {
                // Tall leaf shaped tiles instead of the usual circles.
                val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 8.dp, bottomEnd = 30.dp, bottomStart = 8.dp)
                Box(Modifier.size(70.dp, 102.dp).border(2.dp, Brush.linearGradient(listOf(Petal, Pop)), shape).padding(4.dp).clip(shape).background(Panel).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
                    val img = rememberPhoto(photo)
                    if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Default.Add, "Add moment", tint = Pop)
                    Text(label, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99120717)).padding(4.dp), color = Color.White, fontSize = 10.sp, maxLines = 1)
                }
            }
            tile("New", "", onCreate)
            store.stories.filter { it.authorId !in store.blocked }.groupBy { it.authorId }.forEach { (author, list) ->
                key(author) { tile(if (list.first().mine) "You" else list.first().author, list.first().photo) { viewing = author } }
            }
        }
    }
    viewing?.let { MomentView(store, it) { viewing = null } }
}

/** A five-petal blossom. */
fun DrawScope.blossom(at: Offset, r: Float, turn: Float, alpha: Float = 1f) {
    translate(at.x, at.y) {
        for (i in 0..4) rotate(turn + i * 72f, Offset.Zero) {
            val petal = Path().apply {
                moveTo(0f, 0f)
                cubicTo(-r * 0.75f, -r * 0.35f, -r * 0.55f, -r * 1.1f, -r * 0.16f, -r)
                lineTo(0f, -r * 0.84f); lineTo(r * 0.16f, -r)
                cubicTo(r * 0.55f, -r * 1.1f, r * 0.75f, -r * 0.35f, 0f, 0f)
            }
            drawPath(petal, Brush.radialGradient(listOf(Color(0xFFFF5F93), Color(0xFFFFC4DA)), Offset.Zero, r), alpha = alpha)
        }
        drawCircle(Color(0xFFFFE08A), r * 0.12f, Offset.Zero, alpha)
    }
}

/** The "Bloom" filter: a glowing ring, two flowering branches and drifting petals. [t] runs 0..1. */
fun DrawScope.bloom(t: Float) {
    val w = size.width; val h = size.height; val u = w / 100f
    for ((width, alpha) in listOf(5f to 0.10f, 2.4f to 0.25f, 0.6f to 0.9f))
        drawArc(Petal.copy(alpha = alpha), 130f, 130f, false, Offset(-u * 4, h * 0.08f), Size(w + u * 8, w * 1.35f), style = Stroke(width * u, cap = StrokeCap.Round))
    val wood = Color(0xFF6B3A3F)
    drawLine(wood, Offset(w + u, h * 0.03f), Offset(w * 0.72f, 0f), u * 1.2f, StrokeCap.Round)
    drawLine(wood, Offset(w * 0.93f, h * 0.02f), Offset(w * 0.91f, h * 0.16f), u * 0.8f, StrokeCap.Round)
    drawLine(wood, Offset(-u, h * 0.90f), Offset(w * 0.09f, h * 0.83f), u, StrokeCap.Round)
    listOf(floatArrayOf(0.95f, 0.035f, 7f), floatArrayOf(0.82f, 0.012f, 5.5f), floatArrayOf(0.90f, 0.15f, 6.5f), floatArrayOf(0.985f, 0.11f, 4.5f),
        floatArrayOf(0.04f, 0.855f, 6.5f), floatArrayOf(0.10f, 0.825f, 4f), floatArrayOf(0.015f, 0.79f, 3.5f))
        .forEachIndexed { i, f -> blossom(Offset(w * f[0], h * f[1]), u * f[2], i * 31f) }
    val turn = t * 6.2831855f
    // Falling petals, a few light sparks and a breathing flower in the corner.
    for (i in 0..17) {
        val q = (t * (2 + i % 3) + i * 0.137f) % 1f
        val x = w * ((i * 0.29f + 0.1f) % 1f) + kotlin.math.sin((q * 6f + i).toDouble()).toFloat() * u * 8
        blossom(Offset(x, h * q), u * (1.3f + i % 4 * 0.55f), q * 360f * (1 + i % 2) + i * 40f, 0.8f)
    }
    for (i in 0..13) {
        val glow = (kotlin.math.sin((turn * 6 + i * 1.7f).toDouble()).toFloat() + 1f) / 2f
        drawCircle(Color(0xFFFFF0C8), u * (0.25f + glow * 0.7f), Offset(w * ((i * 0.41f + 0.05f) % 1f), h * ((i * 0.23f + 0.08f) % 1f)), glow * 0.8f)
    }
    val breathe = 1f + 0.18f * kotlin.math.sin((turn * 3).toDouble()).toFloat()
    blossom(Offset(w * 0.93f, h * 0.90f), u * 8f * breathe, t * 360f)
}

@Composable
fun BloomFilter(modifier: Modifier) {
    val time by rememberClock()
    Canvas(modifier) { bloom(time % 12_000 / 12_000f) }
}

/** An animated GIF from a file. */
@Composable
fun Gif(path: String, modifier: Modifier) {
    AndroidView(modifier = modifier, factory = { android.widget.ImageView(it).apply { adjustViewBounds = true } }, update = { view ->
        if (view.tag == path) return@AndroidView
        view.tag = path
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                val d = android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(File(path)))
                view.setImageDrawable(d)
                (d as? android.graphics.drawable.AnimatedImageDrawable)?.start()
            } else view.setImageBitmap(loadBitmap(path, 600))
        }
    })
}

/** The GIF of a moment, a little under half the frame wide, centred on ([x], [y]). */
@Composable
fun BoxWithConstraintsScope.PlacedGif(path: String, x: Float, y: Float, modifier: Modifier = Modifier) {
    val side = maxWidth * 0.42f
    Gif(path, Modifier.offset(maxWidth * x - side / 2, maxHeight * y - side / 2).size(side).then(modifier))
}

@Composable
private fun Round(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(50.dp).clip(CircleShape).background(Color(0x66200A1C)).border(1.dp, Color(0x55FF9EC0), CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun MomentView(store: Store, author: String, close: () -> Unit) {
    val list = store.stories.filter { it.authorId == author }
    var index by remember { mutableStateOf(0) }
    val story = list.getOrNull(index)
    if (story == null) { LaunchedEffect(Unit) { close() }; return }
    var reply by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var viewers by remember(story.id) { mutableStateOf(listOf<Pair<String, String>>()) }
    var showViewers by remember(story.id) { mutableStateOf(false) }
    var progress by remember(story.id) { mutableFloatStateOf(0f) }
    fun next() { if (index < list.lastIndex) index++ else close() }
    // Typing a reply, the menu or the viewer list pauses the timer.
    val paused by rememberUpdatedState(reply.isNotEmpty() || menu || showViewers)
    LaunchedEffect(story.id) {
        note = ""
        val length = if (story.song.isEmpty()) 7000f else 15000f
        var last = withFrameMillis { it }
        while (progress < 1f) withFrameMillis {
            if (!paused) progress = (progress + (it - last) / length).coerceAtMost(1f)
            last = it
        }
        next()
    }
    val cloud = Cloud.isCloud(author)
    LaunchedEffect(story.id) {
        if (story.mine && Cloud.on) while (true) { runCatching { viewers = Cloud.views(story.id) }; kotlinx.coroutines.delay(6000) }
        else if (cloud) Cloud.seen(story)
    }
    PlaySong(story.song)
    fun send(text: String, react: String = "") {
        if (cloud && react.isNotEmpty()) Cloud.seen(story, react)
        note = when {
            story.mine -> "This is your own moment."
            author.startsWith("sample") -> "Sample account, so nothing is sent."
            Link.reachable(author) && author in store.accepted -> { Link.chat(author, text, story.photo); "Sent ✓" }
            cloud && react.isNotEmpty() -> "Sent $react"
            else -> "Start a chat with them in Orbit first."
        }
    }

    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // Every picture keeps its own shape; what it does not cover stays black.
            BoxWithConstraints(Modifier.align(Alignment.Center).aspectRatio(9f / 16f)) {
                rememberPhoto(story.photo)?.let { Image(it, "Moment", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                if (story.gif.isNotEmpty()) PlacedGif(story.gif, story.gx, story.gy)
                if (story.filter == 1) BloomFilter(Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxSize().pointerInput(story.id) {
                detectTapGestures { p -> if (p.x < size.width / 3 && index > 0) index-- else next() }
            })
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xB314060F), Color.Transparent))).padding(14.dp)) {
                Text("✦ MOMENTS", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    list.indices.forEach { i ->
                        Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color(0x55FFFFFF))) {
                            Box(Modifier.fillMaxWidth(if (i < index) 1f else if (i == index) progress else 0f).fillMaxHeight().background(Petal))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).border(2.dp, Petal, CircleShape).padding(3.dp).clip(CircleShape)) {
                        rememberPhoto(story.photo)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Text("  ${if (story.mine) "You" else story.author}  ", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(ago(story.id) + if (story.song.isNotEmpty()) "  ♪" else "", Modifier.weight(1f), color = Dim, fontSize = 12.sp)
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreHoriz, "More", tint = Color.White) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(if (story.mine) "Delete moment" else "Remove from my list") }, { menu = false; store.removeStory(story) })
                        }
                    }
                    IconButton(close) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (story.mine) {
                    if (Cloud.on) Text("👁 Seen by ${viewers.size}", Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0x99200A1C))
                        .clickable { showViewers = true }.padding(horizontal = 16.dp, vertical = 10.dp), color = Color.White, fontSize = 13.sp)
                } else Column(Modifier.align(Alignment.End), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Round({ send("❤️ your moment", "❤️") }) { Icon(Icons.Default.Favorite, "Love", tint = Petal) }
                    Round({ send("😍 your moment", "😍") }) { Text("☺", color = Color.White, fontSize = 26.sp) }
                    Round({ send("✦ Look at this moment") }) { Icon(Glyphs.Send, "Send", tint = Color.White) }
                }
                if (note.isNotEmpty()) Text(note, Modifier.background(Color(0x99120717), RoundedCornerShape(10.dp)).padding(8.dp), color = Color.White, fontSize = 12.sp)
                if (!story.mine) TextField(reply, { reply = it.take(200) }, Modifier.fillMaxWidth().border(1.dp, Petal, RoundedCornerShape(28.dp)), placeholder = { Text("Send a message…") },
                    shape = RoundedCornerShape(28.dp), singleLine = true,
                    trailingIcon = { if (reply.isNotBlank()) IconButton({ send(reply.trim()); reply = "" }) { Icon(Glyphs.Send, "Send", tint = Petal) } },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color(0x80200A1C), unfocusedContainerColor = Color(0x66200A1C),
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            }
        }
    }
    if (showViewers) AlertDialog(onDismissRequest = { showViewers = false }, containerColor = Sheet, title = { Text("Seen by ${viewers.size}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (viewers.isEmpty()) Text("Nobody yet.", color = Dim)
                viewers.forEach { (name, react) -> Text("$name  $react", color = Color.White) }
            }
        },
        confirmButton = { TextButton({ showViewers = false }) { Text("Close", color = Dim) } })
}
