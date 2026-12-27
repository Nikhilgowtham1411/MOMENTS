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

@Composable
fun Auth(store: Store) {
    var register by rememberSaveable { mutableStateOf(true) }
    var id by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var dob by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf(-1) }
    var error by remember { mutableStateOf("") }
    val genders = listOf("Woman", "Man", "Other")

    fun submit() {
        error = ""
        if (!register) { if (!store.login(id, pass)) error = "Wrong ID or password (or not registered on this phone)"; return }
        val age = ageFrom(dob)
        error = when {
            name.isBlank() -> "Enter a nickname"
            id.isBlank() -> "Enter phone or email"
            pass.length < 6 -> "Password needs 6+ characters"
            age == null -> "Date of birth: DD/MM/YYYY"
            age < 18 -> "Moments is only for 18+"
            gender < 0 -> "Select gender"
            else -> ""
        }
        if (error.isEmpty()) store.register(id, pass, name, genders[gender])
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
        Field(id, "Phone or email") { id = it }
        Field(pass, "Password", password = true) { pass = it }
        if (register) {
            Field(dob, "Date of birth (DD/MM/YYYY)") { dob = it.take(10) }
            Choices(genders, gender) { gender = it }
        }
        if (error.isNotEmpty()) Text(error, color = Rose)
        BigButton(if (register) "Register" else "Log in") { submit() }
        TextButton({ register = !register; error = "" }) { Text(if (register) "I already have an account" else "Create new account", color = Pop) }
        TextButton({ skip = true }) { Text("Skip for now", color = Color.White) }
        Text("Test build: your account is saved only on this phone.", color = Dim, fontSize = 12.sp)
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
