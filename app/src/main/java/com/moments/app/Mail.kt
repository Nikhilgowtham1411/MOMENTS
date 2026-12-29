package com.moments.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Confirms an email address with a 6 digit code before the rest of the app opens. */
@Composable
fun MailScreen(store: Store) {
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    var wait by rememberSaveable { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait-- } }

    fun run(work: suspend () -> Unit) {
        if (busy) return
        busy = true; error = ""
        scope.launch {
            try { work() } catch (e: CloudError) { error = e.message.orEmpty() }
            busy = false
        }
    }
    fun send() = run { Cloud.mail(email = email.trim()); sent = true; code = ""; wait = 60 }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        RocketHero(Modifier.fillMaxWidth().height(150.dp))
        Text(if (sent) "Check your mail" else "Your email", color = Color.White, fontSize = 30.sp, fontFamily = Serif, fontWeight = FontWeight.Bold)
        Text(if (sent) "We sent a 6 digit code to $email. Look in Spam too, and mark it Not spam." else "One code, once. Your email is never shown to anyone.",
            color = Dim, fontSize = 13.sp, textAlign = TextAlign.Center)
        Column(Modifier.fillMaxWidth().glass(30).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!sent) {
                TextField(email, { email = it.take(120).trim() }, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
                BigButton(if (busy) "Sending…" else "Send code") { send() }
            } else {
                TextField(code, { code = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), label = { Text("Code") }, singleLine = true,
                    textStyle = TextStyle(fontSize = 28.sp, letterSpacing = 10.sp, textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                BigButton(if (busy) "Please wait…" else "Confirm") { if (code.length == 6) run { Cloud.mail(code = code) } else error = "Enter all 6 digits" }
                TextButton({ if (wait == 0) send() }, Modifier.align(Alignment.CenterHorizontally)) { Text(if (wait > 0) "Send again in $wait s" else "Send again", color = if (wait > 0) Dim else Pop) }
                TextButton({ sent = false; error = "" }, Modifier.align(Alignment.CenterHorizontally)) { Text("Change email", color = Dim) }
            }
            if (error.isNotEmpty()) Text(error, color = Rose, fontSize = 13.sp)
        }
        TextButton({ Cloud.logout(); store.logout(); Link.refresh() }) { Text("Log out", color = Dim) }
    }
}
