package com.moments.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*

/** Keeps a light connection while Moments is closed, so that messages and calls still arrive. */
class Pulse : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("pulse", "Waiting for messages", NotificationManager.IMPORTANCE_MIN))
        val tap = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val note = NotificationCompat.Builder(this, "pulse").setSmallIcon(R.drawable.ic_note).setContentTitle("Moments is on")
            .setContentText("Waiting for messages and calls").setContentIntent(tap).setOngoing(true).build()
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= 34) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, note)
        }
        if (started.isFailure) { stopSelf(); return START_NOT_STICKY }
        Shared.store(applicationContext)
        if (job?.isActive != true) job = scope.launch {
            val power = getSystemService(PowerManager::class.java)
            var tick = 0
            while (isActive) {
                if (!Cloud.on) { stopSelf(); break }
                if (!Link.inFront) {
                    runCatching { Calls.check() }
                    runCatching { Cloud.sync() }
                    if (tick % 30 == 29) runCatching { Cloud.refresh() }
                    if (tick % 30 == 0) runCatching { Cloud.beat() }
                    if (tick % 40 == 5) runCatching { lookAround() }
                    tick++
                }
                // Short enough that a 30 second ring is not missed.
                delay(if (power.isInteractive) 6_000 else 12_000)
            }
        }
        return START_STICKY
    }

    /** Tells me once about each new person within 2 km, if I chose to be shown. */
    private suspend fun lookAround() {
        val store = Link.current()
        if (!store.showNearby) return
        val prefs = getSharedPreferences("near", Context.MODE_PRIVATE)
        val told = prefs.getStringSet("told", emptySet())!!
        val fresh = Cloud.nearby(2).filter { it.id !in told && it.id !in store.blocked && it.id !in store.accepted }
        if (fresh.isEmpty()) return
        prefs.edit().putStringSet("told", told + fresh.map { it.id }).apply()
        val more = if (fresh.size > 1) " and ${fresh.size - 1} more are" else " is"
        store.notify("${fresh[0].name}$more near you", "nearby")
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        fun start(ctx: Context) {
            Shared.store(ctx)
            if (Cloud.on) runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, Pulse::class.java)) }
        }
    }
}

class Boot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Pulse.start(context.applicationContext)
    }
}
