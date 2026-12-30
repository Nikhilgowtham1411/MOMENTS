package com.moments.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.webkit.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationCompat
import androidx.webkit.WebViewAssetLoader
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.sin

data class CallInfo(val peer: Long, val name: String, val id: String, val video: Boolean, val outgoing: Boolean)

/** One to one voice and video calls inside the app, over WebRTC. The server only passes the first handshake. */
object Calls {
    var active by mutableStateOf<CallInfo?>(null)
    var ringing by mutableStateOf<CallInfo?>(null)
    private lateinit var app: Context
    private var told = ""
    private val refused = HashSet<String>()

    fun start(store: Store, id: String, video: Boolean) {
        if (active != null) return
        val abc = "abcdefghijklmnopqrstuvwxyz0123456789"
        val call = String(CharArray(16) { abc[java.security.SecureRandom().nextInt(abc.length)] })
        active = CallInfo(id.removePrefix("c_").toLong(), store.nameOf(id), call, video, true)
    }

    /** Looks for someone calling. */
    suspend fun check() {
        if (active != null || !Cloud.on) return
        val r = Cloud.ring()
        val call = r.optString("call")
        if (call.isEmpty()) { if (ringing != null) { ringing = null; quiet() }; return }
        val from = r.getLong("from")
        val store = Link.current()
        if (call in refused || "c_$from" in store.blocked || "c_$from" in store.silenced) return
        val info = CallInfo(from, r.getString("name"), call, r.getBoolean("video"), false)
        ringing = info
        if (told != call) {
            told = call
            if (!Link.inFront) notifyRing(info)
            // Rings for 30 seconds, then gives up like any phone.
            CoroutineScope(Dispatchers.Main).launch {
                delay(30_000)
                if (ringing?.id == call) { decline(); store.notify("Missed call from ${info.name}", "chat:c_$from", info.name) }
            }
        }
    }

    fun attach(ctx: Context) { app = ctx.applicationContext }

    private fun notifyRing(c: CallInfo) {
        if (!::app.isInitialized) return
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = app.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel("calls", "Calls", NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build())
        channel.enableVibration(true)
        manager.createNotificationChannel(channel)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val tap = PendingIntent.getActivity(app, 1, Jump.intent(app, ""), flags)
        val yes = PendingIntent.getActivity(app, 3, Jump.intent(app, "").putExtra("answer", true), flags)
        val no = PendingIntent.getBroadcast(app, 4, Intent(app, CallNo::class.java), flags)
        val n = NotificationCompat.Builder(app, "calls").setSmallIcon(R.drawable.ic_note).setContentTitle("${c.name} is calling")
            .setContentText(if (c.video) "Video call • tap to answer" else "Voice call • tap to answer").setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(tap).setAutoCancel(true).setTimeoutAfter(30_000).setColor(0xFFFF6F91.toInt())
            .addAction(0, "✓ Accept", yes).addAction(0, "✕ Decline", no).build()
        n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
        manager.notify(2, n)
    }

    fun quiet() { if (::app.isInitialized) app.getSystemService(NotificationManager::class.java).cancel(2) }

    fun decline() {
        val c = ringing ?: return
        refused.add(c.id); ringing = null; quiet()
        CoroutineScope(Dispatchers.Main).launch { runCatching { Cloud.signal(c.peer, c.id, "end", c.video, "") } }
    }
}

/** "Decline" pressed on the ringing notification. */
class CallNo : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { Calls.decline() }
}

private fun needed(video: Boolean) = if (video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else arrayOf(Manifest.permission.RECORD_AUDIO)

/** The incoming call question and the call screen itself, above whatever is open. */
@Composable
fun CallLayer() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Calls.attach(ctx) }
    Calls.ringing?.let { c ->
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
            if (r.values.all { it }) { Calls.ringing = null; Calls.quiet(); Calls.active = c } else Calls.decline()
        }
        DisposableEffect(c.id) {
            val tone = runCatching { RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)).apply { play() } }.getOrNull()
            Calls.quiet()
            onDispose { tone?.stop() }
        }
        LaunchedEffect(c.id, Jump.answer) { if (Jump.answer) { Jump.answer = false; ask.launch(needed(c.video)) } }
        // Notices quickly when the caller gives up.
        LaunchedEffect(c.id) { while (true) { delay(1500); runCatching { Calls.check() } } }
        Incoming(c, { ask.launch(needed(c.video)) }, { Calls.decline() })
    }
    Calls.active?.let { CallScreen(it) }
}

/** The whole screen rings: waves spread from the caller while a rocket circles. */
@Composable
private fun Incoming(c: CallInfo, accept: () -> Unit, decline: () -> Unit) {
    Dialog({}, DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        val time = rememberClock(c.id)
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3A1240), Color(0xFF14060F)))).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            RocketHero(Modifier.fillMaxWidth().height(130.dp))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    for (i in 0..3) {
                        val q = (time.value % 2000) / 2000f + i * 0.25f
                        val f = q % 1f
                        drawCircle(Color(0xFFFF6F91).copy(alpha = (1f - f) * 0.6f), 60.dp.toPx() + 110.dp.toPx() * f, style = Stroke(4.dp.toPx() * (1f - f) + 1f))
                    }
                }
                Box(Modifier.size(124.dp).graphicsLayer { val k = 1f + 0.07f * sin(time.value / 140f); scaleX = k; scaleY = k }
                    .clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF6F91)))), contentAlignment = Alignment.Center) {
                    Text(c.name.take(1).uppercase(), color = Color(0xFF2A0F14), fontSize = 52.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(c.name, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text(if (c.video) "Video call" else "Voice call", color = Dim)
            Spacer(Modifier.height(36.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                Round("✕", "Decline", Color(0xFFE8455F), Modifier, decline)
                // The accept button keeps hopping.
                Round("✓", "Accept", Color(0xFF2FBF71), Modifier.graphicsLayer { translationY = -abs(sin(time.value / 220f)) * 12.dp.toPx() }, accept)
            }
        }
    }
}

@Composable
private fun Round(mark: String, label: String, color: Color, modifier: Modifier, tap: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier.size(76.dp).clip(CircleShape).background(color).clickable(onClick = tap), contentAlignment = Alignment.Center) {
            Text(mark, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        }
        Text(label, color = Color.White, fontSize = 13.sp)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CallScreen(c: CallInfo) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var allowed by remember(c.id) { mutableStateOf(needed(c.video).all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) }
    var ice by remember(c.id) { mutableStateOf<String?>(null) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var ready by remember(c.id) { mutableStateOf(false) }
    val audio = remember { ctx.getSystemService(AudioManager::class.java) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) allowed = true else Calls.active = null
    }
    fun end(tell: Boolean) {
        if (Calls.active?.id != c.id) return
        Calls.active = null
        if (tell) CoroutineScope(Dispatchers.Main).launch { runCatching { Cloud.signal(c.peer, c.id, "end", c.video, "") } }
    }
    LaunchedEffect(c.id) {
        if (!allowed) ask.launch(needed(c.video))
        ice = runCatching { Cloud.ice() }.getOrDefault("[{\"urls\":\"stun:stun.cloudflare.com:3478\"}]")
    }
    DisposableEffect(c.id) {
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        @Suppress("DEPRECATION") run { audio.isSpeakerphoneOn = c.video }
        onDispose {
            @Suppress("DEPRECATION") run { audio.isSpeakerphoneOn = false }
            audio.mode = AudioManager.MODE_NORMAL
            web?.destroy(); web = null
        }
    }
    // Passes the other side's handshake to the page, each step once.
    LaunchedEffect(c.id, ready) {
        if (!ready) return@LaunchedEffect
        val done = HashSet<String>()
        val began = System.currentTimeMillis()
        while (true) {
            runCatching {
                val list = Cloud.take(c.id)
                for (i in 0 until list.length()) {
                    val s = list.getJSONObject(i)
                    val type = s.getString("type")
                    if (!done.add(type)) continue
                    if (type == "end") end(false)
                    else web?.evaluateJavascript("window.onSignal(${org.json.JSONObject.quote(type)},${org.json.JSONObject.quote(s.getString("data"))})", null)
                }
            }
            // Nobody picked up.
            if (c.outgoing && "answer" !in done && System.currentTimeMillis() - began > 32_000) end(true)
            delay(if ("answer" in done || "offer" in done) 2000 else 600)
        }
    }
    Dialog({ end(true) }, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xFF14060F))) {
            val servers = ice
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
            if (allowed && servers != null) AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context)).build()
                WebView(context).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                    keepScreenOn = true
                    settings.javaScriptEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = loader.shouldInterceptRequest(request.url)
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onPermissionRequest(request: PermissionRequest) {
                            post { request.grant(request.resources) }
                        }
                    }
                    addJavascriptInterface(object {
                        @JavascriptInterface fun ice(): String = servers
                        @JavascriptInterface fun name(): String = c.name
                        @JavascriptInterface fun ready() { post { ready = true } }
                        @JavascriptInterface fun signal(type: String, data: String) {
                            scope.launch { runCatching { Cloud.signal(c.peer, c.id, type, c.video, data) }.onFailure { end(false) } }
                        }
                        @JavascriptInterface fun speaker(on: Boolean) { post { @Suppress("DEPRECATION") run { audio.isSpeakerphoneOn = on } } }
                        @JavascriptInterface fun end() { post { end(true) } }
                    }, "Call")
                    loadUrl("https://appassets.androidplatform.net/assets/call.html?video=${if (c.video) 1 else 0}&caller=${if (c.outgoing) 1 else 0}")
                    web = this
                }
            })
            }
            Round("✕", "End call", Color(0xFFE8455F), Modifier) { end(true) }
            Spacer(Modifier.height(20.dp))
            }
        }
    }
}
