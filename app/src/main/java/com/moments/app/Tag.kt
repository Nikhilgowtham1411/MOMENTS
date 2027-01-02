package com.moments.app

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.launch
import org.json.JSONObject

/** @username and verification badge. [id] is empty for me. */
@Composable
fun Tag(id: String) {
    val mark = Cloud.badge(id)
    LaunchedEffect(id, mark == null) { if (mark == null) Cloud.loadBadge(id) }
    if (mark == null) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("@${mark.username}", color = Pop, fontSize = 12.sp, maxLines = 1)
        Badge(mark.state)
        if (mark.locked) Text("🔒 Private", color = Dim, fontSize = 11.sp, maxLines = 1)
    }
}

/** Green shines, amber breathes, red shakes its head. */
@Composable
private fun Badge(checked: Int) {
    val state = if (checked == 0) 2 else checked
    val (icon, label) = when (state) {
        1 -> "✓" to "Verified"
        2 -> "⏳" to if (checked == 2) "Processing" else "Pending"
        3 -> "✕" to "Rejected"
        else -> "?" to "Not checked"
    }
    val colors = when (state) {
        1 -> listOf(Color(0xFF12B76A), Color(0xFF3FE0C5))
        2 -> listOf(Color(0xFFFFB020), Color(0xFFFFE066))
        3 -> listOf(Color(0xFFE5264A), Color(0xFFFF6B5E))
        else -> listOf(Color(0xFF6B5B7B), Color(0xFF9A8AAB))
    }
    val ink = if (state == 2) Color(0xFF3A2400) else Color.White
    // Read only while drawing, so the text around it is not rebuilt every frame.
    val time = rememberClock()
    Row(Modifier.graphicsLayer {
            val t = time.value
            val beat = (t % 2400) / 2400f
            if (state == 1 && beat < 0.2f) { val k = 1f + 0.12f * sin(beat / 0.2f * PI.toFloat()); scaleX = k; scaleY = k }
            if (state == 2) alpha = 0.78f + 0.22f * sin(t / 300f)
            if (state == 3 && beat < 0.25f) translationX = sin(beat * 100f) * 4.dp.toPx() * (1f - beat / 0.25f)
        }
        .clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(colors))
        .drawWithContent {
            drawContent()
            // A band of light sweeps across.
            if (state != 0) {
                val x = ((time.value % 2400) / 2400f * 2.6f - 0.8f) * size.width
                drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f), Color.Transparent), Offset(x, 0f), Offset(x + size.width * 0.35f, size.height)))
            }
        }
        .padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        // The hourglass turns over now and then.
        Text(icon, Modifier.graphicsLayer { if (state == 2) rotationZ = ((time.value % 1800) / 600f).coerceAtMost(1f) * 180f }, color = ink, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(label, color = ink, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** The admin's list of selfies waiting for a decision. */
@Composable
fun ReviewQueue() {
    var open by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    suspend fun load() {
        note = "Loading…"
        runCatching { val a = Cloud.queue(); list = List(a.length()) { a.getJSONObject(it) }; note = if (list.isEmpty()) "Nothing waiting." else "" }
            .onFailure { note = it.message ?: "Could not load" }
    }
    BigButton("Review selfies (admin)") { open = true; scope.launch { load() } }
    val web = androidx.compose.ui.platform.LocalUriHandler.current
    BigButton("Open dashboard") { web.openUri("https://moments-team.pages.dev/") }
    if (open) AlertDialog(onDismissRequest = { open = false }, containerColor = Sheet, title = { Text("Waiting for review") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (note.isNotEmpty()) Text(note, color = Dim)
                list.forEach { o ->
                    val picture = remember(o) { runCatching { val d = Base64.decode(o.getString("photo"), Base64.DEFAULT); BitmapFactory.decodeByteArray(d, 0, d.size).asImageBitmap() }.getOrNull() }
                    Text("${o.getString("name")}  @${o.getString("username")}", color = Color.White, fontWeight = FontWeight.Bold)
                    picture?.let { Image(it, "Selfie", Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Crop) }
                    fun answer(yes: Boolean) { scope.launch { runCatching { Cloud.decide(o.getLong("uid"), yes) }; load() } }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton({ answer(true) }) { Text("✓ Approve", color = Color(0xFF5BE38B)) }
                        // Rejecting needs a reason, which the dashboard asks for.
                    }
                }
            }
        }, confirmButton = { TextButton({ open = false }) { Text("Close", color = Pop) } })
}
