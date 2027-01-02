package com.moments.app

import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.sin
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Auth(store: Store) {
    var register by rememberSaveable { mutableStateOf(false) }
    var step by rememberSaveable { mutableStateOf(0) }
    var id by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var dob by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf(-1) }
    var error by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var wrong by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val genders = listOf("Woman", "Man", "Other")
    val moved = rememberClock(if (register) "r$step" else "l")
    val shaking = rememberClock(wrong)

    fun fail(why: String) { error = why; if (why.isNotEmpty()) wrong++ }
    fun goTo(n: Int) { step = n; error = "" }

    fun submit() {
        if (busy) return
        val age = ageFrom(dob)
        val account = when {
            !id.trim().lowercase().matches(Regex("[a-z0-9_.]{3,20}")) -> "Username: 3-20 letters, numbers, _ or ."
            pass.length < 6 -> "Password needs 6+ characters"
            else -> ""
        }
        if (register && step == 0) {
            if (name.isBlank()) fail("Tell us what to call you") else if (gender < 0) fail("Pick one") else goTo(1)
            return
        }
        if (register && step == 1) {
            if (age == null) fail("Pick your birthday") else if (age < 18) fail("Moments is only for 18+") else goTo(2)
            return
        }
        fail(account)
        if (account.isNotEmpty()) return
        busy = true; error = ""
        scope.launch {
            try { if (register) Cloud.register(id, pass, name, genders[gender]) else Cloud.login(id, pass) }
            catch (e: CloudError) { fail(e.message.orEmpty()) }
            busy = false
        }
    }

    androidx.activity.compose.BackHandler(register && step > 0) { goTo(step - 1) }

    var forgot by remember { mutableStateOf(false) }
    if (forgot) Forgot(id) { forgot = false }

    var skip by remember { mutableStateOf(false) }
    if (skip) AlertDialog(onDismissRequest = { skip = false }, containerColor = Sheet,
        title = { Text("Are you 18 or older?") }, text = { Text("Moments lets you chat with strangers, so it is only for adults. Skipping keeps you offline, with only the people right next to you.") },
        confirmButton = { TextButton({ store.skipLogin() }) { Text("Yes, I am 18+", color = Pop) } },
        dismissButton = { TextButton({ skip = false }) { Text("No", color = Dim) } })

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        RocketHero(Modifier.fillMaxWidth().height(140.dp))
        Text("Moments", color = Color.White, fontSize = 40.sp, fontFamily = Serif, fontWeight = FontWeight.Bold)
        Text(if (!register) "Good to see you again" else listOf("First, who are you?", "When were you born?", "Last step: your key")[step], color = Dim)

        Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x22FFFFFF)).padding(4.dp)) {
            listOf("Log in", "Join").forEachIndexed { i, label ->
                val on = register == (i == 1)
                Text(label, Modifier.clip(RoundedCornerShape(50)).background(if (on) Pop else Color.Transparent)
                    .clickable { register = i == 1; goTo(0) }.padding(horizontal = 34.dp, vertical = 9.dp), color = if (on) Ink else Color.White, fontWeight = FontWeight.Bold)
            }
        }

        // The clocks are read while drawing, so the form is not rebuilt on every frame.
        Column(Modifier.fillMaxWidth().graphicsLayer {
            val q = (moved.value / 260f).coerceIn(0f, 1f)
            val s = shaking.value
            alpha = q; translationX = (1f - q) * 90f + if (wrong > 0 && s < 420) sin(s / 22f) * (1f - s / 420f) * 26f else 0f
        }.glass(30).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (register) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(if (it <= step) Pop else Color(0x33FFFFFF))) }
            }
            if (register && step == 0) {
                Entry(name, "Nickname", ImeAction.Done, {}) { name = it.take(20) }
                Choices(genders, gender) { gender = it }
            } else if (register && step == 1) {
                val age = ageFrom(dob)
                Birthday(dob) { dob = it; error = "" }
                Text(if (age == null) "Spin to your birthday. It is not shown to anyone." else "You are $age", color = Dim, fontSize = 12.sp)
            } else {
                Entry(id, "Username", ImeAction.Next, {}) { id = it.take(20).replace(" ", "") }
                Entry(pass, "Password", ImeAction.Go, ::submit, hidden = !show, trailing = {
                    IconButton({ show = !show }) { Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Show password", tint = Dim) }
                }) { pass = it }
                if (register && pass.isNotEmpty()) {
                    val strength = listOf(pass.length >= 6, pass.length >= 10, pass.any { it.isDigit() } && pass.any { it.isLetter() }, pass.any { !it.isLetterOrDigit() }).count { it }
                    val tone = listOf(Rose, Rose, Color(0xFFFFD45A), Color(0xFF9FE6D0), Color(0xFF5BE38B))[strength]
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(4) { Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(if (it < strength) tone else Color(0x33FFFFFF))) }
                    }
                }
            }
            if (error.isNotEmpty()) Text(error, color = Rose, fontSize = 13.sp)
            BigButton(if (busy) "Please wait…" else if (!register) "Log in" else if (step < 2) "Next →" else "Create my account") { submit() }
            if (register && step > 0) TextButton({ goTo(step - 1) }, Modifier.align(Alignment.CenterHorizontally)) { Text("← Back", color = Dim) }
        }
        if (register) { Text("By creating an account you agree to the terms.", color = Dim, fontSize = 12.sp); TermsLink() }
        if (!register) TextButton({ forgot = true }) { Text("Forgot password?", color = Pop) }
        TextButton({ skip = true }) { Text("Skip for now", color = Dim) }
    }
}

/** Username, then the code from the confirmed email with a new password. */
@Composable
private fun Forgot(typed: String, close: () -> Unit) {
    var user by remember { mutableStateOf(typed) }
    var code by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun go() {
        if (busy) return
        if (user.isBlank()) { note = "Type your username"; return }
        if (sent && (code.length != 6 || pass.length < 6)) { note = "Enter the 6 digit code and a new password of 6+ characters"; return }
        busy = true; note = ""
        scope.launch {
            try {
                if (!sent) { Cloud.forgot(user); sent = true } else { Cloud.forgot(user, code, pass); done = true }
            } catch (e: CloudError) { note = e.message.orEmpty() }
            busy = false
        }
    }
    AlertDialog(onDismissRequest = close, containerColor = Sheet, title = { Text("Forgot password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (done) Text("Password changed. Log in with the new one.")
                else {
                    Entry(user, "Username", ImeAction.Done, {}) { if (!sent) user = it.take(20).replace(" ", "") }
                    if (sent) {
                        Text("If that account has a confirmed email, a code is on its way. Check Spam too.", color = Dim, fontSize = 12.sp)
                        Entry(code, "6 digit code", ImeAction.Next, {}) { code = it.filter { c -> c.isDigit() }.take(6) }
                        Entry(pass, "New password", ImeAction.Go, ::go, hidden = true) { pass = it }
                    }
                }
                if (note.isNotEmpty()) Text(note, color = Rose, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton({ if (done) close() else go() }) { Text(if (done) "OK" else if (busy) "Please wait…" else if (sent) "Change password" else "Send code", color = Pop) } },
        dismissButton = { if (!done) TextButton(close) { Text("Cancel", color = Dim) } })
}

/** Three spinning wheels for day, month and year. */
@Composable
private fun Birthday(value: String, change: (String) -> Unit) {
    val now = remember { Calendar.getInstance().get(Calendar.YEAR) }
    val start = remember { value.split("/").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 } ?: listOf(1, 1, 2000) }
    var day by remember { mutableStateOf(start[0]) }
    var month by remember { mutableStateOf(start[1]) }
    var year by remember { mutableStateOf(start[2]) }
    val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    val last = Calendar.getInstance().run { clear(); set(year, month - 1, 1); getActualMaximum(Calendar.DAY_OF_MONTH) }
    fun send() = change("${minOf(day, Calendar.getInstance().run { clear(); set(year, month - 1, 1); getActualMaximum(Calendar.DAY_OF_MONTH) })}/$month/$year")
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0x1AFFFFFF)).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
        // The glowing band marks what is picked.
        Box(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Color(0x66FFC9A8), Color(0x66FF6F91)))))
        Row(Modifier.fillMaxWidth()) {
            Wheel((1..last).map { "$it" }, day - 1, Modifier.weight(1f)) { day = it + 1; send() }
            Wheel(months, month - 1, Modifier.weight(1f)) { month = it + 1; send() }
            Wheel((1930..now).map { "$it" }, year - 1930, Modifier.weight(1.2f)) { year = 1930 + it; send() }
        }
    }
}

@Composable
private fun Wheel(items: List<String>, from: Int, modifier: Modifier, pick: (Int) -> Unit) {
    val state = rememberLazyListState(from)
    val scope = rememberCoroutineScope()
    val half = with(LocalDensity.current) { 23.dp.toPx() }
    val middle by remember { derivedStateOf { state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > half) 1 else 0 } }
    var touched by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(pick)
    LaunchedEffect(state.isScrollInProgress) { if (state.isScrollInProgress) touched = true }
    LaunchedEffect(middle, touched) { if (touched) latest(middle.coerceIn(0, items.lastIndex)) }
    LazyColumn(modifier.height(138.dp), state, contentPadding = PaddingValues(vertical = 46.dp), flingBehavior = rememberSnapFlingBehavior(state)) {
        items(items.size) { i ->
            val on = i == middle
            Box(Modifier.fillMaxWidth().height(46.dp).clickable { touched = true; scope.launch { state.animateScrollToItem(i) } }, contentAlignment = Alignment.Center) {
                Text(items[i], color = if (on) Color.White else Dim.copy(alpha = 0.55f), fontSize = if (on) 22.sp else 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun Entry(value: String, label: String, action: ImeAction, done: () -> Unit, hidden: Boolean = false, trailing: (@Composable () -> Unit)? = null, change: (String) -> Unit) {
    TextField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(20.dp), trailingIcon = trailing,
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = action, keyboardType = if (label == "Password") KeyboardType.Password else KeyboardType.Text),
        keyboardActions = KeyboardActions(onGo = { done() }),
        colors = TextFieldDefaults.colors(focusedContainerColor = Color(0x26FFFFFF), unfocusedContainerColor = Color(0x1AFFFFFF),
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
}

fun ageFrom(s: String): Int? = runCatching {
    val (d, m, y) = s.trim().split("/", "-").map { it.toInt() }
    require(y > 1900)
    val dob = Calendar.getInstance().apply { isLenient = false; clear(); set(y, m - 1, d) }
    dob.timeInMillis
    val now = Calendar.getInstance()
    var age = now.get(Calendar.YEAR) - y
    if (now.get(Calendar.MONTH) < m - 1 || (now.get(Calendar.MONTH) == m - 1 && now.get(Calendar.DAY_OF_MONTH) < d)) age--
    age
}.getOrNull()
