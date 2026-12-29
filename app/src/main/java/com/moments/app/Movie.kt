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
import androidx.compose.ui.text.style.TextAlign

@Composable
fun Movie(store: Store, onBack: () -> Unit, onPerson: (String) -> Unit, onChat: (String) -> Unit) {
    var tab by rememberSaveable { mutableStateOf(0) }
    var movie by rememberSaveable { mutableStateOf(store.plan?.movie ?: "") }
    var theatre by rememberSaveable { mutableStateOf(store.plan?.theatre ?: "") }
    var time by rememberSaveable { mutableStateOf(store.plan?.time ?: "") }
    var who by rememberSaveable { mutableStateOf(0) }
    var searched by rememberSaveable { mutableStateOf(false) }
    val mine = store.plan

    fun matches(gender: String, pick: Int) = pick == 0 || (pick == 1 && gender == "Woman") || (pick == 2 && gender == "Man")
    val found = Link.online.keys.mapNotNull { store.peers[it] }.filter {
        val plan = it.plan
        plan != null && it.id !in store.blocked && matches(it.gender, who) && matches(store.gender, plan.who)
    }.sortedByDescending { it.plan?.movie.equals(movie.trim(), true) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TopBar("Movie", onBack)
        GoLive(store)
        Choices(listOf("Find Open", "I'm Open"), tab) { tab = it; searched = false }
        if (tab == 0) {
            Field(movie, "Movie (to sort matches)") { movie = it.take(60) }
            Text("Show me", color = Dim)
            Choices(listOf("Anyone", "Women only", "Men only"), who) { who = it }
            if (!searched) BigButton("Find nearby") { searched = true }
            else {
                if (found.isEmpty()) { Radar(); Text("Nobody nearby is open for a show yet.", Modifier.fillMaxWidth(), color = Dim, textAlign = TextAlign.Center) }
                found.forEach { person ->
                    val plan = person.plan ?: return@forEach
                    PersonRow(person.name, "${plan.movie} • ${plan.theatre} • ${plan.time}", person.card, person.id) { if (person.openCard) onPerson(person.id) }
                    BigButton(if (person.id in store.accepted) "Open chat" else if (person.id in Link.asked) "Popcorn sent…" else "🍿 Offer popcorn") {
                        if (person.id in store.accepted) onChat(person.id) else Link.ask(person.id, "movie")
                    }
                }
            }
        } else if (mine == null) {
            Field(movie, "Movie") { movie = it.take(60) }
            Field(theatre, "Theatre") { theatre = it.take(60) }
            Text("Show time", color = Dim)
            ShowTime(time) { time = it }
            Text("Who can invite me", color = Dim)
            Choices(listOf("Anyone", "Women only", "Men only"), who) { who = it }
            BigButton("Go Open 🍿") {
                if (movie.isNotBlank() && theatre.isNotBlank() && time.isNotBlank()) { store.plan = Plan(movie.trim(), theatre.trim(), time.trim(), who); Link.hello() }
            }
        } else {
            PersonRow("${store.card.name} (you)", "${mine.movie} • ${mine.theatre} • ${mine.time}", store.card) { onPerson("") }
            Text(if (Link.running) "Your card is open for this show. Invites pop up here." else "Go live above so that people can see this.", color = Color.White)
            TextButton({ store.plan = null; Link.hello() }) { Text("Close my card", color = Rose) }
        }
    }
}

private fun ampm(hour: Int, minute: Int): String {
    val h = if (hour % 12 == 0) 12 else hour % 12
    return (if (minute == 0) "$h" else "$h:%02d".format(minute)) + if (hour < 12) " am" else " pm"
}

/** The usual show times, or any other from the phone's clock. */
@Composable
private fun ShowTime(picked: String, onPick: (String) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val usual = listOf("11 am", "2 pm", "6 pm", "9 pm")
    Choices(usual + if (picked.isNotEmpty() && picked !in usual) picked else "Other…", if (picked.isEmpty()) -1 else usual.indexOf(picked).let { if (it < 0) usual.size else it }) { i ->
        if (i < usual.size) onPick(usual[i])
        else android.app.TimePickerDialog(ctx, { _, h, m -> onPick(ampm(h, m)) }, 18, 0, false).show()
    }
}

@Composable
fun PersonRow(title: String, sub: String, card: CardStyle, id: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cardBrush(card)).clickable(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(card, 54)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, color = Color(card.textColor), fontWeight = FontWeight.Bold)
            Text(sub, color = Color(card.textColor).copy(alpha = 0.8f), fontSize = 13.sp)
            if (id.isNotEmpty()) Tag(id)
        }
    }
}

@Composable
private fun Radar() {
    val pulse by rememberInfiniteTransition(label = "radar").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "pulse")
    Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(200.dp)) {
            for (i in 0..2) {
                val q = (pulse + i / 3f) % 1f
                drawCircle(Pop.copy(alpha = 1f - q), size.minDimension / 2 * q, style = Stroke(2.dp.toPx()))
            }
        }
        Text("🍿", fontSize = 42.sp)
    }
}
