package com.moments.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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

/** Phone notifications for things that happen while Moments is not on screen. */
object Notes {
    fun show(ctx: Context, text: String) {
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = ctx.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("social", "Messages and activity", NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        // The same line again replaces itself instead of piling up.
        manager.notify(text.hashCode(), NotificationCompat.Builder(ctx, "social").setSmallIcon(R.drawable.ic_note)
            .setContentTitle("Moments").setContentText(text).setContentIntent(tap).setAutoCancel(true).build())
    }

    fun schedule(ctx: Context) {
        val job = PeriodicWorkRequestBuilder<SocialWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("social", ExistingPeriodicWorkPolicy.KEEP, job)
    }
}

/** Looks for new messages, requests, likes and comments about every 15 minutes. */
class SocialWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main) {
        Shared.store(applicationContext)
        if (Cloud.on && !Link.inFront) runCatching { Cloud.sync(); Cloud.refresh() }
        Result.success()
    }
}
