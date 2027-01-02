package com.moments.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Updates come from this project's GitHub releases; release tag v0.1.N has versionCode N. */
object Updates {
    private const val LATEST = "https://api.github.com/repos/Nikhilgowtham1411/MOMENTS/releases/latest"
    private const val TRUSTED = "https://github.com/Nikhilgowtham1411/MOMENTS/releases/download/"

    data class Release(val code: Long, val url: String)

    /** A newer version, once one has been seen. Updating is always my choice. */
    var available by mutableStateOf<Release?>(null)
    var status by mutableStateOf("")
    private var file: File? = null

    /** Looks for a newer version and says so once, in the phone's notifications. */
    suspend fun check(ctx: Context) {
        val r = withContext(Dispatchers.IO) { newer(ctx) } ?: return
        available = r
        val seen = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)
        if (seen.getLong("told", 0) >= r.code) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("updates", "App updates", NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(ctx, 1, Jump.intent(ctx, "activity"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify("update", 0, NotificationCompat.Builder(ctx, "updates").setSmallIcon(R.drawable.ic_note).setColor(0xFFFF6F91.toInt())
            .setContentTitle("✦ New update available").setContentText("Update when you like. Tap to see.").setContentIntent(tap).setAutoCancel(true).build())
        seen.edit().putLong("told", r.code).apply()
    }

    suspend fun update(ctx: Context) {
        val r = available ?: return
        file?.takeIf { it.exists() && it.name == "Moments-${r.code}.apk" }?.let { install(ctx, it); return }
        if (status == "Downloading…") return
        status = "Downloading…"
        val f = withContext(Dispatchers.IO) { download(ctx, r) }
        file = f
        status = if (f == null) "Download failed. Check internet and try again." else "Downloaded. Tap Update to install."
        if (f != null) install(ctx, f)
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 30_000 }

    fun newer(ctx: Context): Release? = runCatching {
        val o = JSONObject(open(LATEST).inputStream.bufferedReader().use { it.readText() })
        val code = o.getString("tag_name").substringAfterLast('.').toLong()
        val url = o.getJSONArray("assets").getJSONObject(0).getString("browser_download_url")
        @Suppress("DEPRECATION")
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val mine = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        if (code > mine && url.startsWith(TRUSTED)) Release(code, url) else null
    }.getOrNull()

    fun download(ctx: Context, r: Release): File? = runCatching {
        val dir = File(ctx.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val f = File(dir, "Moments-${r.code}.apk")
        val c = open(r.url)
        c.inputStream.use { i -> f.outputStream().use { i.copyTo(it) } }
        require(c.contentLengthLong < 0 || f.length() == c.contentLengthLong)
        f
    }.getOrNull()

    fun install(ctx: Context, f: File) {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))
            return
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun schedule(ctx: Context) {
        val job = PeriodicWorkRequestBuilder<UpdateWorker>(3, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("updates", ExistingPeriodicWorkPolicy.KEEP, job)
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Updates.check(applicationContext)
        return Result.success()
    }
}

/** Checks each time the app opens. Nothing covers the screen. */
@Composable
fun UpdatePrompt() {
    val ctx = LocalContext.current.applicationContext
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        Updates.check(ctx)
    }
}

/** Pinned above the notifications while a newer version exists. */
@Composable
fun UpdateCard() {
    val r = Updates.available ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.horizontalGradient(listOf(Color(0x40FFC9A8), Color(0x40FF6F91)))).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text("✦ New update available", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(Updates.status.ifEmpty { "Version 0.1.${r.code}. Your card and chats stay." }, color = Color(0xFFF3DDEA), fontSize = 12.sp)
        }
        TextButton({ scope.launch { Updates.update(ctx) } }) { Text("Update", color = Color.White, fontWeight = FontWeight.Bold) }
    }
}
