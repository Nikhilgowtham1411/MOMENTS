package com.moments.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val radii = listOf(2, 5, 10)

@Composable
fun Movie(store: Store, onBack: () -> Unit, onPerson: (String) -> Unit, onChat: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var movie by rememberSaveable { mutableStateOf("Starlight Highway") }
    var theatre by rememberSaveable { mutableStateOf("Arcadia Cinemas") }
    var time by rememberSaveable { mutableStateOf("6 PM today") }
    var who by rememberSaveable { mutableStateOf(0) }
    // 0 = form, 1 = searching, 2 = results
    var stage by rememberSaveable { mutableStateOf(0) }
    var radius by rememberSaveable { mutableStateOf(0) }
    var open by rememberSaveable { mutableStateOf(false) }
    var invite by rememberSaveable { mutableStateOf<String?>(null) }
    var notify by rememberSaveable { mutableStateOf(false) }

    val wanted = samplePeople.filter { it.name !in store.blocked && (who == 0 || (who == 1 && it.gender == "Woman") || (who == 2 && it.gender == "Man")) }
    val found = wanted.filter { it.km <= radii[radius] }

    LaunchedEffect(stage) {
        if (stage == 1) {
            while (true) {
                delay(1800)
                if (wanted.any { it.km <= radii[radius] } || radius == radii.lastIndex) break
                radius++
            }
            stage = 2
        }
    }
    LaunchedEffect(open) {
        if (open && invite == null) { delay(5000); invite = wanted.firstOrNull()?.name; invite?.let { store.notify("$it (sample) sent you a popcorn invite") } }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopBar("Movie", onBack)
        Text("Test mode: people shown here are sample profiles, not real users.", color = Dim, fontSize = 12.sp)
        Choices(listOf("Find Open", "I'm Open"), tab) { tab = it; stage = 0; radius = 0 }
        if (!(tab == 1 && open) && stage == 0) {
            Field(movie, "Movie") { movie = it }
            Field(theatre, "Theatre") { theatre = it }
            Field(time, "Show time") { time = it }
            Text(if (tab == 0) "Show me" else "Who can invite me", color = Dim)
            Choices(listOf("Anyone", "Women only", "Men only"), who) { who = it }
            val ready = movie.isNotBlank() && theatre.isNotBlank() && time.isNotBlank()
            if (tab == 0) BigButton("Find nearby") { if (ready) { radius = 0; notify = false; stage = 1 } }
            else BigButton("Go Open 🍿") { if (ready) { invite = null; open = true } }
        }
        if (tab == 1 && open) {
            PersonRow("${store.card.name} (you)", "$movie • $theatre • $time", store.card) { onPerson("") }
            Text("Your card is open for this show.", color = Color.White)
            val who2 = samplePeople.firstOrNull { it.name == invite && it.name !in store.blocked }
            if (who2 == null) Text("Waiting for invites…", color = Dim)
            else {
                Text("New invite", color = Pop, fontWeight = FontWeight.Bold)
                PersonRow(who2.name, "${who2.theatre} • ~${who2.km} km", who2.card) { onPerson(who2.name) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton("Accept", Modifier.weight(1f)) { open = false; invite = null; store.openChat(who2.name); onChat(who2.name) }
                    BigButton("Decline", Modifier.weight(1f), Panel, Color.White) { invite = "" }
                }
            }
            TextButton({ open = false; invite = null }) { Text("Close my card", color = Rose) }
        }
        if (tab == 0 && stage == 1) Radar(radii[radius])
        if (tab == 0 && stage == 2) {
            Text(if (found.isEmpty()) "No one yet within ${radii[radius]} km" else "${found.size} open within ${radii[radius]} km", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (found.isEmpty()) {
                if (notify) Text("Saved on this phone. Real notifications need the server (not added yet).", color = Dim)
                else BigButton("Notify me") { notify = true }
            }
            found.forEach { person ->
                var offered by rememberSaveable(person.name) { mutableStateOf(false) }
                LaunchedEffect(offered) { if (offered) { delay(2000); store.openChat(person.name); offered = false; onChat(person.name) } }
                PersonRow(person.name, "${person.theatre} • ~${person.km} km", person.card) { onPerson(person.name) }
                if (!person.theatre.equals(theatre.trim(), true)) Text("Different theatre: plan to meet before or after the show.", color = Rose, fontSize = 12.sp)
                BigButton(if (offered) "Popcorn sent…" else "🍿 Offer popcorn") { offered = true }
            }
            TextButton({ stage = 0; radius = 0 }) { Text("Search again", color = Pop) }
        }
    }
}

@Composable
fun PersonRow(title: String, sub: String, card: CardStyle, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cardBrush(card)).clickable(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(card, 54)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, color = Color(card.textColor), fontWeight = FontWeight.Bold)
            Text(sub, color = Color(card.textColor).copy(alpha = 0.8f), fontSize = 13.sp)
        }
    }
}

@Composable
private fun Radar(km: Int) {
    val pulse by rememberInfiniteTransition(label = "radar").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "pulse")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                for (i in 0..2) {
                    val q = (pulse + i / 3f) % 1f
                    drawCircle(Pop.copy(alpha = 1f - q), size.minDimension / 2 * q, style = Stroke(2.dp.toPx()))
                }
            }
            Text("🍿", fontSize = 42.sp)
        }
        Text("Searching within $km km", color = Color.White, fontSize = 18.sp)
        if (km > 2) Text("No one yet, widening search", color = Dim)
    }
}
