package com.moments.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.launch

private fun settings(ctx: Context, intent: Intent) {
    runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

/** Shows what stops notifications on this phone, and sends a real one to prove they arrive. */
@Composable
fun NotifyCheck(onlyProblems: Boolean = false) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(true) }
    var battery by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf("") }
    fun read() {
        allowed = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        battery = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
    }
    // Read again on coming back from the phone's settings.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        read()
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) read() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    // The home screen shows this only when something stops notifications.
    if (onlyProblems && allowed && battery) return
    Column(Modifier.fillMaxWidth().glass(18).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!allowed) {
            Text("Notifications are turned off for Moments.", color = Rose)
            TextButton({ settings(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }) { Text("Turn on", color = Pop) }
        }
        if (!battery) {
            Text("Your phone stops Moments to save battery, so notifications come late. Tap Allow. On OnePlus, Oppo and Realme also turn on Auto launch in the app's settings.", color = Dim, fontSize = 13.sp)
            Row {
                TextButton({ settings(ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))) }) { Text("Allow", color = Pop) }
                TextButton({ settings(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) }) { Text("App settings", color = Pop) }
            }
        }
        if (Cloud.on && !onlyProblems) TextButton({
            result = "Sending…"
            val failed = { result = "This phone could not register with Google. Check the internet and Google Play services." }
            runCatching {
                FirebaseMessaging.getInstance().token.addOnFailureListener { failed() }.addOnSuccessListener { token ->
                    scope.launch {
                        result = runCatching { Cloud.testPush(token) }.fold(
                            { (phones, status) -> if (status == 200) "Sent. It should appear in a few seconds." else "Not sent (phones $phones, code $status)." },
                            { it.message ?: "Could not send" })
                    }
                }
            }.onFailure { failed() }
        }) { Text("Send a test notification", color = Pop) }
        if (result.isNotEmpty()) Text(result, color = Dim, fontSize = 13.sp)
    }
}
