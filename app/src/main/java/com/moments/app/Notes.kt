package com.moments.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** One store for the whole app, shared by the screen and the background check. */
object Shared {
    private var store: Store? = null

    @Synchronized
    fun store(ctx: Context): Store = store ?: Store(ctx.applicationContext).also {
        store = it
        Link.attach(ctx.applicationContext, it)
        Cloud.attach(ctx.applicationContext, it)
        Calls.attach(ctx)
    }
}

/** Where a tapped notification should take me. */
object Jump {
    var route by mutableStateOf("")
    var answer by mutableStateOf(false)

    fun read(intent: Intent?) {
        val to = intent?.getStringExtra("go").orEmpty()
        if (to in listOf("chats", "nearby", "activity", "events") || to.startsWith("chat:")) route = to
        if (intent?.getBooleanExtra("answer", false) == true) answer = true
        intent?.removeExtra("go"); intent?.removeExtra("answer")
    }

    fun intent(ctx: Context, to: String): Intent = Intent(ctx, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("go", to)
}

/** Phone notifications for things that happen while Moments is not on screen. */
object Notes {
    fun show(ctx: Context, text: String, route: String = "activity", title: String = "Moments") {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val (channel, label, mark) = when {
            route.startsWith("chat") -> Triple("messages", "Messages", "💬")
            route == "nearby" -> Triple("orbit", "Requests and people near you", "✈")
            else -> Triple("social", "Likes, comments and more", "✦")
        }
        manager.createNotificationChannel(NotificationChannel(channel, label, NotificationManager.IMPORTANCE_HIGH))
        // A chat keeps one line per person; other lines replace themselves when repeated.
        val id = if (route.startsWith("chat:")) route.hashCode() else text.hashCode()
        val tap = PendingIntent.getActivity(ctx, id, Jump.intent(ctx, route), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(id, NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.ic_note).setColor(0xFFFF6F91.toInt())
            .setContentTitle("$mark $title").setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap).setAutoCancel(true).build())
    }

    fun clear(ctx: Context, route: String) = ctx.getSystemService(NotificationManager::class.java).cancel(route.hashCode())

    fun schedule(ctx: Context) {
        val job = PeriodicWorkRequestBuilder<SocialWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("social", ExistingPeriodicWorkPolicy.KEEP, job)
    }
}

/** Looks for new messages, requests, likes, comments and people nearby about every 15 minutes. Shows nothing by itself. */
class SocialWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main) {
        Shared.store(applicationContext)
        if (Cloud.on && !Link.inFront) {
            runCatching { Calls.check() }
            runCatching { Cloud.sync(); Cloud.refresh(); Cloud.beat() }
            runCatching { lookAround() }
        }
        Result.success()
    }

    /** Tells me once about each new person within 2 km, if I chose to be shown. */
    private suspend fun lookAround() {
        val store = Link.current()
        if (!store.showNearby) return
        val prefs = applicationContext.getSharedPreferences("near", Context.MODE_PRIVATE)
        val told = prefs.getStringSet("told", emptySet())!!
        val fresh = Cloud.nearby(2).filter { it.id !in told && it.id !in store.blocked && it.id !in store.accepted }
        if (fresh.isEmpty()) return
        prefs.edit().putStringSet("told", told + fresh.map { it.id }).apply()
        val more = if (fresh.size > 1) " and ${fresh.size - 1} more are" else " is"
        store.notify("${fresh[0].name}$more near you", "nearby")
    }
}
