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
        if (to in listOf("chats", "nearby", "activity", "events", "review") || to.startsWith("chat:")) route = to
        if (intent?.getBooleanExtra("answer", false) == true) answer = true
        intent?.removeExtra("go"); intent?.removeExtra("answer")
    }

    fun intent(ctx: Context, to: String): Intent = Intent(ctx, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("go", to)
}

/** Phone notifications for things that happen while Moments is not on screen. */
object Notes {
    private val kinds = mapOf("messages" to "Messages", "orbit" to "Requests and people near you", "social" to "Likes, comments and more")

    /** Made as soon as the app runs, so that notifications sent while it is closed have their place. */
    fun channels(ctx: Context) {
        val manager = ctx.getSystemService(NotificationManager::class.java)
        kinds.forEach { (id, label) -> manager.createNotificationChannel(NotificationChannel(id, label, NotificationManager.IMPORTANCE_HIGH)) }
        // Calls ring with the phone's ringtone, also when the phone draws the line itself while Moments is closed.
        manager.deleteNotificationChannel("calls")
        manager.createNotificationChannel(NotificationChannel("calls2", "Calls", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE),
                android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 900, 600, 900, 600, 900)
        })
    }

    /** The same names the server uses, so the app's line replaces the one the phone already drew. */
    private fun tagOf(route: String, text: String) = when {
        route.startsWith("chat:") -> route
        " commented" in text -> "comment:" + text.substringBefore(" commented")
        else -> text
    }

    fun show(ctx: Context, text: String, route: String = "activity", title: String = "Moments") {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val (channel, mark) = when {
            route.startsWith("chat") -> "messages" to "💬"
            route == "nearby" -> "orbit" to "✈"
            else -> "social" to "✦"
        }
        channels(ctx)
        // A chat keeps one line per person; other lines replace themselves when repeated.
        val id = if (route.startsWith("chat:")) route.hashCode() else text.hashCode()
        val tap = PendingIntent.getActivity(ctx, id, Jump.intent(ctx, route), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(tagOf(route, text), 0, NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.ic_note).setColor(0xFFFF6F91.toInt())
            .setContentTitle("$mark $title").setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap).setAutoCancel(true).setOnlyAlertOnce(true).build())
    }

    fun clear(ctx: Context, route: String) = ctx.getSystemService(NotificationManager::class.java).cancel(route, 0)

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
            // My place is refreshed, so that people close by hear about me and I about them.
            runCatching { Near.arrive(applicationContext) }
            runCatching { Near.look(applicationContext) }
        }
        Result.success()
    }
}

/** People close to me, within the distance I picked. */
object Near {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("near", Context.MODE_PRIVATE)
    fun km(ctx: Context) = prefs(ctx).getInt("km", 3).let { if (it in listOf(1, 3, 5, 11)) it else 3 }
    fun save(ctx: Context, km: Int) = prefs(ctx).edit().putInt("km", km).apply()

    /** Shares where I am (if I chose to be shown) and lets phones close by know to look. */
    suspend fun arrive(ctx: Context) {
        if (!Cloud.on || !Link.current().showNearby) return
        val at = whereAmI(ctx) ?: return
        Cloud.location(at.latitude, at.longitude)
        Cloud.near()
    }

    /** Tells me about each new person in range, at most once a day. */
    suspend fun look(ctx: Context) {
        val store = Link.current()
        if (!store.showNearby) return
        val day = System.currentTimeMillis() / 86_400_000
        val told = if (prefs(ctx).getLong("day", 0) == day) prefs(ctx).getStringSet("told", emptySet())!! else emptySet()
        val fresh = Cloud.nearby(km(ctx)).filter { it.id !in told && it.id !in store.blocked }
        if (fresh.isEmpty()) return
        prefs(ctx).edit().putLong("day", day).putStringSet("told", told + fresh.map { it.id }).apply()
        val more = if (fresh.size > 1) " and ${fresh.size - 1} more are" else " is"
        store.notify("${fresh[0].name}$more near you", "nearby")
    }
}
