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
import java.io.File

private val Petal = Color(0xFFFF9EC0)

@Composable
fun StoryRow(store: Store) {
    var viewing by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    Column {
        Text("Moments", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            @Composable
            fun tile(label: String, photo: String, onClick: () -> Unit) {
                // Tall leaf shaped tiles instead of the usual circles.
                val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 8.dp, bottomEnd = 30.dp, bottomStart = 8.dp)
                Box(Modifier.size(84.dp, 124.dp).border(2.dp, Brush.linearGradient(listOf(Petal, Pop)), shape).padding(4.dp).clip(shape).background(Panel).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
                    val img = rememberPhoto(photo)
                    if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Default.Add, "Add moment", tint = Pop)
                    Text(label, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99120717)).padding(4.dp), color = Color.White, fontSize = 10.sp, maxLines = 1)
                }
            }
            tile("Add moment", "") { adding = true }
            store.stories.filter { it.authorId !in store.blocked }.groupBy { it.authorId }.forEach { (author, list) ->
                key(author) { tile(if (list.first().mine) "You" else list.first().author, list.first().photo) { viewing = author } }
            }
        }
    }
    viewing?.let { MomentView(store, it) { viewing = null } }
    if (adding) NewMoment(store) { adding = false }
}

/** A five-petal blossom. */
private fun DrawScope.blossom(at: Offset, r: Float, turn: Float, alpha: Float = 1f) {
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

/** The "Bloom" filter: a glowing ring, two flowering branches and drifting petals. */
@Composable
private fun BloomFilter(modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "petals").animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "fall")
    Canvas(modifier) {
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
        for (i in 0..8) {
            val q = (t + i * 0.137f) % 1f
            val x = w * ((i * 0.29f + 0.1f) % 1f) + kotlin.math.sin((q * 6f + i).toDouble()).toFloat() * u * 6
            blossom(Offset(x, h * q), u * (1.4f + i % 3 * 0.5f), q * 360f + i * 40f, 0.75f)
        }
    }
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
    val progress = remember { Animatable(0f) }
    fun next() { if (index < list.lastIndex) index++ else close() }
    // Typing a reply or opening the menu pauses the timer.
    val paused = reply.isNotEmpty() || menu
    LaunchedEffect(story.id) { progress.snapTo(0f); note = "" }
    LaunchedEffect(story.id, paused) {
        if (!paused) { progress.animateTo(1f, tween(((1f - progress.value) * 7000).toInt(), easing = LinearEasing)); next() }
    }
    DisposableEffect(story.id) {
        val player = if (story.song.isEmpty()) null else runCatching {
            MediaPlayer().apply { setDataSource(story.song); isLooping = true; prepare(); start() }
        }.getOrNull()
        onDispose { player?.release() }
    }
    fun send(text: String) {
        note = when {
            story.mine -> "This is your own moment."
            author == "demo" -> "Demo account, so nothing is sent."
            author in Link.online && author in store.accepted -> { Link.chat(author, text, story.photo); "Sent ✓" }
            else -> "Start a chat with them in Radar first."
        }
    }

    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xFF14060F))) {
            rememberPhoto(story.photo)?.let { Image(it, "Moment", Modifier.fillMaxSize().pointerInput(story.id) {
                detectTapGestures { p -> if (p.x < size.width / 3 && index > 0) index-- else next() }
            }, contentScale = ContentScale.Crop) }
            if (story.filter == 1) BloomFilter(Modifier.fillMaxSize())
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xB314060F), Color.Transparent))).padding(14.dp)) {
                Text("✦ MOMENTS", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    list.indices.forEach { i ->
                        Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color(0x55FFFFFF))) {
                            Box(Modifier.fillMaxWidth(if (i < index) 1f else if (i == index) progress.value else 0f).fillMaxHeight().background(Petal))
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
                Column(Modifier.align(Alignment.End), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Round({ send("❤️ your moment") }) { Icon(Icons.Default.Favorite, "Love", tint = Petal) }
                    Round({ send("😍 your moment") }) { Text("☺", color = Color.White, fontSize = 26.sp) }
                    Round({ send("✦ Look at this moment") }) { Icon(Glyphs.Send, "Send", tint = Color.White) }
                }
                if (note.isNotEmpty()) Text(note, Modifier.background(Color(0x99120717), RoundedCornerShape(10.dp)).padding(8.dp), color = Color.White, fontSize = 12.sp)
                TextField(reply, { reply = it.take(200) }, Modifier.fillMaxWidth().border(1.dp, Petal, RoundedCornerShape(28.dp)), placeholder = { Text("Send a message…") },
                    shape = RoundedCornerShape(28.dp), singleLine = true,
                    trailingIcon = { if (reply.isNotBlank()) IconButton({ send(reply.trim()); reply = "" }) { Icon(Glyphs.Send, "Send", tint = Petal) } },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color(0x80200A1C), unfocusedContainerColor = Color(0x66200A1C),
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            }
        }
    }
}

@Composable
private fun NewMoment(store: Store, close: () -> Unit) {
    var photo by remember { mutableStateOf("") }
    var song by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(1) }
    var note by remember { mutableStateOf("") }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) photo = store.keep(u, "story") }
    val pickSong = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) {
            song = store.keep(u, "song")
            note = if (File(song).length() > 4_000_000) "Song is over 4 MB: it plays on your phone only." else ""
        }
    }
    AlertDialog(onDismissRequest = close, containerColor = Sheet, title = { Text("New moment") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                rememberPhoto(photo)?.let {
                    Box(Modifier.height(260.dp).aspectRatio(9f / 21f).clip(RoundedCornerShape(12.dp))) {
                        Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (filter == 1) BloomFilter(Modifier.fillMaxSize())
                    }
                }
                TextButton({ pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(if (photo.isEmpty()) "Choose photo" else "Change photo", color = Pop) }
                Choices(listOf("No filter", "🌸 Bloom"), filter) { filter = it }
                TextButton({ pickSong.launch("audio/*") }) { Text(if (song.isEmpty()) "Add song" else "Song added ✓", color = Pop) }
                if (note.isNotEmpty()) Text(note, color = Dim, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton({
                if (photo.isNotEmpty()) {
                    val s = Story(System.currentTimeMillis(), store.uid, store.card.name, photo, song, true, filter)
                    store.addStory(s); Link.shareStory(s); close()
                }
            }) { Text("Share", color = Pop) }
        },
        dismissButton = { TextButton(close) { Text("Cancel", color = Dim) } })
}
