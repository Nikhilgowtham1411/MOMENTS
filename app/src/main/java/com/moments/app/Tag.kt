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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

/** @username and verification badge. [id] is empty for me. */
@Composable
fun Tag(id: String) {
    val mark = Cloud.badge(id)
    LaunchedEffect(id, mark == null) { if (mark == null) Cloud.loadBadge(id) }
    if (mark == null) return
    val (label, color) = when (mark.state) {
        1 -> (if (mark.woman) "✓ Verified woman" else "✓ Verified") to Color(0xFF5BE38B)
        2 -> "⏳ Verification pending" to Color(0xFFFFD45A)
        3 -> "✕ Not verified" to Color(0xFFFF6B6B)
        else -> "Not checked" to Color(0xFFBBAAC4)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("@${mark.username}", color = Pop, fontSize = 12.sp, maxLines = 1)
        Text(label, Modifier.clip(RoundedCornerShape(50)).background(Color(0xCC14060F)).padding(horizontal = 8.dp, vertical = 2.dp), color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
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
                        TextButton({ answer(false) }) { Text("✕ Reject", color = Rose) }
                    }
                }
            }
        }, confirmButton = { TextButton({ open = false }) { Text("Close", color = Pop) } })
}
