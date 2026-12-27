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
        val ctx = applicationContext
        val r = withContext(Dispatchers.IO) { Updates.newer(ctx) } ?: return Result.success()
        val seen = ctx.getSharedPreferences("updates", Context.MODE_PRIVATE)
        if (seen.getLong("told", 0) >= r.code) return Result.success()
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return Result.success()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("updates", "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        val tap = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(1, NotificationCompat.Builder(ctx, "updates").setSmallIcon(R.drawable.ic_note)
            .setContentTitle("Moments update is ready").setContentText("Tap to update").setContentIntent(tap).setAutoCancel(true).build())
        seen.edit().putLong("told", r.code).apply()
        return Result.success()
    }
}

/** Checks each time the app opens and offers the new version. */
@Composable
fun UpdatePrompt() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Updates.Release?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var status by remember { mutableStateOf("") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        release = withContext(Dispatchers.IO) { Updates.newer(ctx) }
    }
    val r = release ?: return
    AlertDialog(onDismissRequest = { release = null }, containerColor = Sheet,
        title = { Text("New update ready") },
        text = { Text(status.ifEmpty { "Update Moments now? Your card and chats stay." }) },
        confirmButton = {
            TextButton({
                val ready = file
                if (ready != null) Updates.install(ctx, ready)
                else if (status != "Downloading…") {
                    status = "Downloading…"
                    scope.launch {
                        val f = withContext(Dispatchers.IO) { Updates.download(ctx, r) }
                        file = f
                        status = if (f == null) "Download failed. Check internet and tap Update again." else "Downloaded. Tap Update to install."
                        if (f != null) Updates.install(ctx, f)
                    }
                }
            }) { Text("Update", color = Pop) }
        },
        dismissButton = { TextButton({ release = null }) { Text("Later", color = Dim) } })
}
