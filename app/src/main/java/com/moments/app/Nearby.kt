package com.moments.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private val ranges = listOf(2, 5, 10)

@Composable
fun Nearby(store: Store, onActivity: () -> Unit, onPerson: (String) -> Unit, onChat: (String) -> Unit) {
    var range by rememberSaveable { mutableStateOf(0) }
    var auto by rememberSaveable { mutableStateOf(true) }
    val people = samplePeople.filter { it.name !in store.blocked }
    val found = people.filter { it.km <= ranges[range] }
    // Starts close and widens until somebody shows up.
    LaunchedEffect(range, auto) {
        if (auto && found.isEmpty() && range < ranges.lastIndex) { delay(1800); range++ }
    }
    val sweep by rememberInfiniteTransition(label = "sweep").animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "s")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TopBar("Nearby") { Bell(store, onActivity) }
        Box(Modifier.fillMaxWidth().height(230.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val max = size.height / 2
                for (i in 1..3) drawCircle(Color.White.copy(alpha = if (i == range + 1) 0.35f else 0.1f), max * i / 3, style = Stroke(1.dp.toPx()))
                drawCircle(Pop.copy(alpha = 1f - sweep), max * (range + 1) / 3 * sweep, style = Stroke(3.dp.toPx()))
                drawCircle(Pop, 8.dp.toPx())
                found.forEachIndexed { i, person ->
                    val r = max * (ranges.indexOfFirst { person.km <= it } + 0.6f) / 3
                    val a = i * 2.4f + 0.7f
                    drawCircle(Color(person.card.bgColors[2]), 10.dp.toPx(), center + Offset(cos(a) * r, sin(a) * r))
                }
            }
        }
        Choices(ranges.map { "$it km" }, range) { range = it; auto = false }
        Text(if (found.isEmpty()) (if (auto && range < ranges.lastIndex) "No one within ${ranges[range]} km, widening…" else "No one within ${ranges[range]} km yet")
            else "${found.size} within ${ranges[range]} km", color = Color.White, fontSize = 17.sp)
        Text("Test mode: sample profiles. Your real location is not used.", color = Dim, fontSize = 12.sp)
        found.forEach { person ->
            PersonRow(person.name, "~${person.km} km", person.card) { onPerson(person.name) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val on = person.name in store.following
                BigButton(if (on) "Following" else "Follow", Modifier.weight(1f), if (on) Panel else Pop, if (on) Color.White else Ink) { store.toggleFollow(person.name) }
                BigButton("Say hi", Modifier.weight(1f), Panel, Color.White) { store.openChat(person.name); onChat(person.name) }
            }
        }
    }
}
