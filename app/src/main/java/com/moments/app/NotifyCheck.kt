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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay

/** Shown only while the phone itself is stopping or delaying Moments' notifications. */
@Composable
fun NotifyCheck() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("notify", Context.MODE_PRIVATE) }
    var off by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(prefs.getBoolean("battery", false)) }
    LaunchedEffect(Unit) {
        while (true) {
            off = !NotificationManagerCompat.from(ctx).areNotificationsEnabled()
            held = !ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
            delay(2000)
        }
    }
    if (!off && (!held || hidden)) return
    Column(Modifier.fillMaxWidth().glass(24).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (off) "🔕 Notifications are off" else "🔋 Your phone may block alerts", color = Color.White, fontWeight = FontWeight.Bold)
        Text(if (off) "You will not hear about messages, calls or people near you."
            else "In the next screen allow Auto launch, and set Battery use to Unrestricted or Allow background activity.", color = Dim, fontSize = 13.sp)
        BigButton(if (off) "Turn on" else "Open settings") {
            val to = if (off) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
            runCatching { ctx.startActivity(to) }
        }
        if (!off) TextButton({ prefs.edit().putBoolean("battery", true).apply(); hidden = true }) { Text("Done, hide this", color = Dim) }
    }
}
