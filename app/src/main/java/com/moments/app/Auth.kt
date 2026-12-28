package com.moments.app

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

@Composable
fun Auth(store: Store) {
    var register by rememberSaveable { mutableStateOf(false) }
    var id by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var dob by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf(-1) }
    var error by remember { mutableStateOf("") }
    val genders = listOf("Woman", "Man", "Other")

    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (busy) return
        val age = ageFrom(dob)
        error = when {
            !id.trim().lowercase().matches(Regex("[a-z0-9_.]{3,20}")) -> "Username: 3-20 letters, numbers, _ or ."
            pass.length < 6 -> "Password needs 6+ characters"
            !register -> ""
            name.isBlank() -> "Enter a nickname"
            age == null -> "Date of birth: DD/MM/YYYY"
            age < 18 -> "Moments is only for 18+"
            gender < 0 -> "Select gender"
            else -> ""
        }
        if (error.isNotEmpty()) return
        busy = true
        scope.launch {
            try { if (register) Cloud.register(id, pass, name, genders[gender]) else Cloud.login(id, pass) }
            catch (e: CloudError) { error = e.message.orEmpty() }
            busy = false
        }
    }

    var skip by remember { mutableStateOf(false) }
    if (skip) AlertDialog(onDismissRequest = { skip = false }, containerColor = Sheet,
        title = { Text("Are you 18 or older?") }, text = { Text("Moments lets you chat with strangers, so it is only for adults.") },
        confirmButton = { TextButton({ store.skipLogin() }) { Text("Yes, I am 18+", color = Pop) } },
        dismissButton = { TextButton({ skip = false }) { Text("No", color = Dim) } })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(48.dp))
        Text("Moments", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
        Text(if (register) "Create your account" else "Welcome back", color = Dim)
        Spacer(Modifier.height(12.dp))
        if (register) Field(name, "Nickname") { name = it.take(20) }
        Field(id, "Username") { id = it.take(20) }
        Field(pass, "Password", password = true) { pass = it }
        if (register) {
            Field(dob, "Date of birth (DD/MM/YYYY)") { dob = it.take(10) }
            Choices(genders, gender) { gender = it }
        }
        if (error.isNotEmpty()) Text(error, color = Rose)
        BigButton(if (busy) "Please wait…" else if (register) "Register" else "Log in") { submit() }
        TextButton({ register = !register; error = "" }) { Text(if (register) "I already have an account" else "Create new account", color = Pop) }
        TextButton({ skip = true }) { Text("Skip for now", color = Color.White) }
        Text("Skip keeps you offline: only people right next to you.", color = Dim, fontSize = 12.sp)
    }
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
