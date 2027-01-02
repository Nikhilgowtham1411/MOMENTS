package com.moments.team

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** Asks every 20 seconds whether a new selfie is waiting, also while the app is closed. */
class Watch : Service() {
    private var timer: ScheduledExecutorService? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("watch", "Watching for selfies", NotificationManager.IMPORTANCE_MIN))
        manager.createNotificationChannel(NotificationChannel("selfies", "New selfies", NotificationManager.IMPORTANCE_HIGH))
        val quiet = note("watch", "Moments Team is on", "You will be told about new selfies.")
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, quiet, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, quiet)
        if (timer == null) timer = Executors.newSingleThreadScheduledExecutor().also { it.scheduleWithFixedDelay({ runCatching { look() } }, 0, 20, TimeUnit.SECONDS) }
        return START_STICKY
    }

    override fun onDestroy() { timer?.shutdownNow(); timer = null; super.onDestroy() }

    private fun note(channel: String, title: String, text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel).setSmallIcon(R.drawable.ic_team).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(channel == "selfies").build()
    }

    private fun look() {
        val prefs = getSharedPreferences("team", Context.MODE_PRIVATE)
        val token = prefs.getString("token", "").orEmpty()
        if (token.isEmpty()) return stopSelf()
        val c = URL(HOME + "queue").openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 15_000
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("authorization", "Bearer $token")
        c.outputStream.use { it.write("{\"count\":true}".toByteArray()) }
        // Logged out or removed from the team.
        if (c.responseCode == 401 || c.responseCode == 403) { prefs.edit().remove("token").apply(); return stopSelf() }
        if (c.responseCode != 200) return
        val reply = JSONObject(c.inputStream.use { it.readBytes().decodeToString() })
        val waiting = reply.optInt("n"); val newest = reply.optLong("at")
        val manager = getSystemService(NotificationManager::class.java)
        if (waiting == 0) manager.cancel(2)
        else if (newest > prefs.getLong("told", 0)) {
            manager.notify(2, note("selfies", "New selfie to check", if (waiting == 1) "1 person is waiting for approval" else "$waiting people are waiting for approval"))
            prefs.edit().putLong("told", newest).apply()
        }
    }
}
