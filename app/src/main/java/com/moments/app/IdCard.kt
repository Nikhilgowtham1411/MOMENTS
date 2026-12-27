package com.moments.app

import android.media.MediaPlayer
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

private val fonts = listOf(FontFamily.Default, FontFamily.Serif, FontFamily.Monospace, FontFamily.Cursive)

fun cardBrush(c: CardStyle): Brush {
    val cols = c.bgColors.take(c.bgCount.coerceIn(1, 3)).map { Color(it) }
    if (cols.size == 1) return androidx.compose.ui.graphics.SolidColor(cols[0])
    return object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val a = c.angle * PI.toFloat() / 180f
            val dx = cos(a); val dy = sin(a)
            val half = (abs(dx) * size.width + abs(dy) * size.height) / 2f
            val mid = Offset(size.width / 2, size.height / 2)
            return LinearGradientShader(mid - Offset(dx * half, dy * half), mid + Offset(dx * half, dy * half), cols)
        }
    }
}

@Composable
fun Avatar(c: CardStyle, size: Int) {
    val shape = when (c.shape) { 1 -> RoundedCornerShape((size / 4).dp); 2 -> CutCornerShape((size / 4).dp); else -> CircleShape }
    var m: Modifier = Modifier.size(size.dp)
    if (c.ring) m = m.border((size / 30).coerceAtLeast(2).dp, Color(c.accent), shape).padding((size / 18).coerceAtLeast(3).dp)
    Box(m.clip(shape).background(Color(c.accent).copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        val img = rememberPhoto(c.photo)
        if (img != null) Image(img, "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(c.name.take(1).uppercase(), color = Color(c.textColor), fontSize = (size / 2.6f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MusicPill(c: CardStyle) {
    var player by remember(c.music) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(c.music) { mutableStateOf(false) }
    DisposableEffect(c.music) { onDispose { player?.release(); player = null } }
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.28f)).clickable {
        val p = player ?: runCatching { MediaPlayer().apply { setDataSource(c.music); prepare(); isLooping = true } }.getOrNull()
        if (p != null) {
            player = p
            if (p.isPlaying) p.pause() else p.start()
            playing = p.isPlaying
        }
    }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = Color(c.accent))
        Text(c.musicTitle.ifEmpty { "My vibe" }, Modifier.padding(start = 8.dp), color = Color(c.textColor), maxLines = 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IdCard(c: CardStyle, met: Int) {
    val tc = Color(c.textColor)
    val f = fonts[c.font.coerceIn(0, 3)]
    val glass = Color.White.copy(alpha = c.glass)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(c.corner.dp)).background(cardBrush(c)).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Avatar(c, 140)
        Text(c.name, color = tc, fontFamily = f, fontSize = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (c.stickers.isNotBlank()) Text(c.stickers, fontSize = 28.sp)
        if (c.showVibe && c.vibe.isNotBlank()) Text(c.vibe, Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(glass).padding(14.dp), color = tc, fontFamily = f, textAlign = TextAlign.Center)
        if (c.showQuote && c.quote.isNotBlank()) Text(c.quote, color = Color(c.accent), fontFamily = FontFamily.Cursive, fontStyle = FontStyle.Italic, fontSize = 22.sp, textAlign = TextAlign.Center)
        if (c.showTags) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            c.tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(5).forEach {
                Text(it, Modifier.clip(RoundedCornerShape(50)).background(glass).padding(horizontal = 14.dp, vertical = 7.dp), color = tc, fontFamily = f, fontSize = 13.sp)
            }
        }
        if (c.showMusic && c.music.isNotEmpty()) MusicPill(c)
        if (c.showMet) Text("Met $met buddies", color = tc.copy(alpha = 0.8f), fontSize = 13.sp)
    }
}

private val swatches = listOf(0xFF100E16, 0xFFFFFFFF, 0xFFF0606A, 0xFFFF8A3D, 0xFFFFD45A, 0xFF4CC38A, 0xFF2BB3C0, 0xFF3D7BFF, 0xFF8B5CF6, 0xFFEC4899, 0xFF2A1B3D, 0xFF0F2027)

@Composable
private fun ColorPick(label: String, value: Long, onChange: (Long) -> Unit) {
    var fine by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Color.White)
        TextButton({ fine = !fine }) { Text(if (fine) "Hide mixer" else "Any colour", color = Pop) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        swatches.forEach { s ->
            Box(Modifier.size(36.dp).clip(CircleShape).background(Color(s)).border(if (s == value) 3.dp else 1.dp, if (s == value) Pop else Dim, CircleShape).clickable { onChange(s) })
        }
    }
    if (fine) {
        val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(value.toInt(), it) } }
        var h by remember { mutableStateOf(hsv[0]) }
        var s by remember { mutableStateOf(hsv[1]) }
        var v by remember { mutableStateOf(hsv[2]) }
        fun push() = onChange(Color.hsv(h.coerceIn(0f, 360f), s, v).toArgb().toLong() and 0xFFFFFFFFL)
        Box(Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(12.dp)).background(Color(value)))
        Text("Hue", color = Dim, fontSize = 12.sp); Slider(h, { h = it; push() }, valueRange = 0f..360f)
        Text("Strength", color = Dim, fontSize = 12.sp); Slider(s, { s = it; push() })
        Text("Brightness", color = Dim, fontSize = 12.sp); Slider(v, { v = it; push() })
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f), color = Color.White); Switch(on, change) }
}

@Composable
fun MyCard(store: Store) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(0) }
    val ctx = LocalContext.current
    val c = store.card
    fun set(n: CardStyle) = store.saveCard(n)
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) store.keep(u, "photo").let { if (it.isNotEmpty()) set(store.card.copy(photo = it)) }
    }
    val music = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) {
            val title = runCatching { ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { q -> if (q.moveToFirst()) q.getString(0) else null } }.getOrNull()
            val path = store.keep(u, "music")
            if (path.isNotEmpty()) set(store.card.copy(music = path, musicTitle = (title ?: "My vibe").substringBeforeLast('.'), showMusic = true))
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TopBar("My ID") {
            TextButton({ editing = !editing }) { Text(if (editing) "Done" else "Customize", color = Pop) }
        }
        // While editing, the preview keeps the top half so that every change is visible at once.
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { IdCard(c, store.met) }
        if (!editing) TextButton({ store.logout() }, Modifier.align(Alignment.CenterHorizontally)) { Text("Log out", color = Dim) }
        else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Choices(listOf("Background", "Text", "Photo", "Music", "Layout"), tab) { tab = it }
            when (tab) {
                0 -> {
                    Choices(listOf("Single", "2 shades", "3 shades"), c.bgCount - 1) { set(c.copy(bgCount = it + 1)) }
                    for (i in 0 until c.bgCount) key(i) {
                        ColorPick("Colour ${i + 1}", c.bgColors[i]) { v -> set(store.card.copy(bgColors = store.card.bgColors.toMutableList().also { l -> l[i] = v })) }
                    }
                    if (c.bgCount > 1) { Text("Direction", color = Dim); Slider(c.angle, { set(c.copy(angle = it)) }, valueRange = 0f..360f) }
                }
                1 -> {
                    Field(c.name, "Nickname") { set(c.copy(name = it.take(20))) }
                    Field(c.vibe, "My vibe") { set(c.copy(vibe = it.take(80))) }
                    Field(c.quote, "Signature line") { set(c.copy(quote = it.take(60))) }
                    Field(c.tags, "Tags (comma separated, max 5)") { set(c.copy(tags = it.take(80))) }
                    Field(c.stickers, "Stickers (type any emoji)") { set(c.copy(stickers = it.take(24))) }
                    Text("Font", color = Dim)
                    Choices(listOf("Clean", "Classic", "Typewriter", "Handwriting"), c.font) { set(c.copy(font = it)) }
                    ColorPick("Text colour", c.textColor) { set(store.card.copy(textColor = it)) }
                    ColorPick("Accent colour", c.accent) { set(store.card.copy(accent = it)) }
                }
                2 -> {
                    BigButton("Choose photo") { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    Choices(listOf("Circle", "Rounded", "Diamond cut"), c.shape) { set(c.copy(shape = it)) }
                    Toggle("Photo ring", c.ring) { set(c.copy(ring = it)) }
                    if (c.photo.isNotEmpty()) TextButton({ set(c.copy(photo = "")) }) { Text("Remove photo", color = Rose) }
                }
                3 -> {
                    BigButton("Choose song from phone") { music.launch("audio/*") }
                    if (c.music.isNotEmpty()) {
                        Field(c.musicTitle, "Song title on card") { set(c.copy(musicTitle = it.take(40))) }
                        TextButton({ set(c.copy(music = "", musicTitle = "")) }) { Text("Remove song", color = Rose) }
                    }
                    Text("The song stays on your phone. Tap it on the card to play.", color = Dim, fontSize = 12.sp)
                }
                else -> {
                    Text("Corner roundness", color = Dim); Slider(c.corner, { set(c.copy(corner = it)) }, valueRange = 0f..48f)
                    Text("Glass strength", color = Dim); Slider(c.glass, { set(c.copy(glass = it)) }, valueRange = 0f..0.5f)
                    Toggle("Show vibe", c.showVibe) { set(c.copy(showVibe = it)) }
                    Toggle("Show signature line", c.showQuote) { set(c.copy(showQuote = it)) }
                    Toggle("Show tags", c.showTags) { set(c.copy(showTags = it)) }
                    Toggle("Show song", c.showMusic) { set(c.copy(showMusic = it)) }
                    Toggle("Show met count", c.showMet) { set(c.copy(showMet = it)) }
                    TextButton({ set(CardStyle(name = c.name, photo = c.photo)) }) { Text("Reset design", color = Rose) }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
