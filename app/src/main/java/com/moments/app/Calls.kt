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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.ContentScale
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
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
        // Fetched while it rings, so that picking up is quicker.
        if (told != call) CoroutineScope(Dispatchers.Main).launch { runCatching { Cloud.ice() } }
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
        Notes.channels(app)
        val manager = app.getSystemService(NotificationManager::class.java)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val tap = PendingIntent.getActivity(app, 1, Jump.intent(app, ""), flags)
        val yes = PendingIntent.getActivity(app, 3, Jump.intent(app, "").putExtra("answer", true), flags)
        val no = PendingIntent.getBroadcast(app, 4, Intent(app, CallNo::class.java), flags)
        val n = NotificationCompat.Builder(app, "calls2").setSmallIcon(R.drawable.ic_note).setContentTitle("📞 ${c.name} is calling")
            .setContentText(if (c.video) "Video call • tap to answer" else "Voice call • tap to answer").setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX).setFullScreenIntent(tap, true)
            .setContentIntent(tap).setAutoCancel(true).setTimeoutAfter(30_000).setColor(0xFFFF6F91.toInt())
            .addAction(0, "✓ Pick up", yes).addAction(0, "✕ Not now", no).build()
        n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
        // The same name the server uses, so this replaces the plainer line the phone already drew.
        manager.notify("call", 0, n)
    }

    fun quiet() { if (::app.isInitialized) app.getSystemService(NotificationManager::class.java).cancel("call", 0) }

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
    // "Pick up" pressed before the app knew who was calling: find out right away.
    LaunchedEffect(Jump.answer) {
        if (Jump.answer && Calls.ringing == null) {
            runCatching { Calls.check() }
            if (Calls.ringing == null) Jump.answer = false
        }
    }
    // A call may show over the lock screen; nothing else in the app does.
    val calling = Calls.ringing != null || Calls.active != null
    LaunchedEffect(calling) {
        var c: Context? = ctx
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        if (Build.VERSION.SDK_INT >= 27) (c as? android.app.Activity)?.let { it.setShowWhenLocked(calling); it.setTurnScreenOn(calling) }
    }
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

/** The whole screen rings: drifting lights, rising sparks, a beating picture and a rocket circling it. */
@Composable
private fun Incoming(c: CallInfo, accept: () -> Unit, decline: () -> Unit) {
    Dialog({}, DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        val time = rememberClock(c.id)
        val tones = listOf(Color(0xFFFFD45A), Color(0xFFFF9EC0), Color.White, Color(0xFFB99CFF))
        Box(Modifier.fillMaxSize().background(Color(0xFF14060F))) {
            Canvas(Modifier.fillMaxSize()) {
                val s = time.value / 1000f
                fun glow(x: Float, y: Float, r: Float, color: Color) = drawCircle(Brush.radialGradient(listOf(color, Color.Transparent), Offset(x, y), r), r, Offset(x, y))
                glow(size.width * (0.5f + 0.4f * sin(s * 0.7f)), size.height * (0.18f + 0.05f * cos(s * 0.9f)), size.width * 0.85f, Color(0x8C9628AA))
                glow(size.width * (0.5f + 0.45f * cos(s * 0.5f)), size.height * (0.62f + 0.08f * sin(s * 0.8f)), size.width * 0.9f, Color(0x73FF5082))
                glow(size.width * (0.5f + 0.35f * sin(s * 1.1f + 2f)), size.height * 0.92f, size.width * 0.75f, Color(0x59FFAA5A))
                for (i in 0 until 40) {
                    val x = (i * 0.618f % 1f) * size.width + sin(s + i) * 14.dp.toPx()
                    val y = (((i * 0.377f - s * (0.02f + (i % 7) * 0.009f)) % 1f + 1f) % 1f) * size.height
                    drawCircle(tones[i % 4].copy(alpha = 0.3f + 0.6f * abs(sin(s * 2f + i))), (1 + i % 3).dp.toPx(), Offset(x, y))
                }
            }
            Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(20.dp))
                Text("✦ MOMENTS CALL", Modifier.graphicsLayer { alpha = 0.55f + 0.45f * abs(sin(time.value / 350f)) },
                    color = Color(0xFFFFC9A8), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                Spacer(Modifier.height(10.dp))
                // The name drops in one letter at a time.
                Row {
                    c.name.take(18).forEachIndexed { i, ch ->
                        Text("$ch", Modifier.graphicsLayer {
                            val q = ((time.value - i * 60f) / 450f).coerceIn(0f, 1f)
                            alpha = q; translationY = (1f - q) * -36.dp.toPx() + if (q >= 1f) sin(time.value / 260f - i * 0.5f) * 3.dp.toPx() else 0f
                            val k = 1f + (1f - q) * 0.8f; scaleX = k; scaleY = k
                        }, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(if (c.video) "wants to see you 🎥" else "wants to hear your voice 🎧", Modifier.clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(Color(0x3DFFC9A8), Color(0x4DFF6F91), Color(0x3D9A5CFF)))).padding(horizontal = 18.dp, vertical = 7.dp),
                    color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val s = time.value / 1000f
                        val r = 82.dp.toPx()
                        // Light rushing out from behind the picture.
                        for (i in 0 until 80) {
                            val f = (i * 0.618f + s * (0.3f + (i % 7) * 0.08f)) % 1f
                            val a = i * 2.399f
                            val d = Offset(cos(a), sin(a))
                            val from = r + f * f * size.height * 0.75f
                            drawLine(tones[i % 4].copy(alpha = (f * 2f).coerceAtMost(1f) * 0.75f), center + d * from, center + d * (from + 6.dp.toPx() + f * f * 64.dp.toPx()), 1.dp.toPx() + f * 3.dp.toPx(), StrokeCap.Round)
                        }
                        // Every beat throws out a great turning star.
                        for (i in 0..2) {
                            val f = (s / 1.15f + i) % 3f / 3f
                            val k = r * 2f + f * size.width * 0.8f
                            val x = center.x
                            val y = center.y
                            val n = k * 0.17f
                            val star = Path().apply {
                                moveTo(x, y - k)
                                quadraticTo(x + n, y - n, x + k, y)
                                quadraticTo(x + n, y + n, x, y + k)
                                quadraticTo(x - n, y + n, x - k, y)
                                quadraticTo(x - n, y - n, x, y - k)
                                close()
                            }
                            rotate(f * 90f) { drawPath(star, (if (f < 0.5f) Color(0xFFFF6F91) else Color(0xFFB99CFF)).copy(alpha = (1f - f) * 0.85f), style = Stroke(9.dp.toPx() * (1f - f) + 1f)) }
                        }
                        drawCircle(Brush.radialGradient(listOf(Color(0x99FF6F91), Color.Transparent), center, r * 2.1f), r * 2.1f)
                        // Broken neon rings turning against each other.
                        for ((gap, turn, color) in listOf(Triple(14f, 140f, Color(0xFFFFD45A)), Triple(28f, -100f, Color(0xFFFF6F91)), Triple(43f, 65f, Color(0xFF9A5CFF)))) {
                            val d = r + gap.dp.toPx()
                            val parts = if (gap < 20f) 3 else if (gap < 35f) 4 else 6
                            for (i in 0 until parts) drawArc(color, s * turn + i * 360f / parts, 360f / parts * 0.55f, false, center - Offset(d, d),
                                androidx.compose.ui.geometry.Size(d * 2, d * 2), style = Stroke(4.5.dp.toPx(), cap = StrokeCap.Round))
                        }
                    }
                    // Spins in like a coin, then thumps twice.
                    val photo = rememberPhoto(Link.current().peers["c_${c.peer}"]?.card?.photo.orEmpty())
                    Box(Modifier.size(164.dp).graphicsLayer {
                            val q = (time.value / 900f).coerceIn(0f, 1f)
                            val p = (time.value % 1150) / 1150f
                            val beat = if (p < 0.12f) sin(p / 0.12f * PI.toFloat()) else if (p > 0.18f && p < 0.3f) 0.65f * sin((p - 0.18f) / 0.12f * PI.toFloat()) else 0f
                            val k = q * (1f + beat * 0.14f)
                            scaleX = k; scaleY = k; rotationY = (1f - q) * 540f
                        }.clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF6F91)))).border(3.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                        if (photo != null) Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Text(c.name.take(1).uppercase(), color = Color(0xFF2A0F14), fontSize = 70.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Not now shivers; Pick up throws rings.
                    Box(Modifier.weight(1f).height(66.dp).graphicsLayer { val p = (time.value % 1600) / 1600f; rotationZ = if (p < 0.3f) 5f * sin(p * 70f) else 0f }.clip(RoundedCornerShape(50)).background(Color(0x2EFFFFFF)).border(1.dp, Color(0x55FF9EC0), RoundedCornerShape(50))
                        .clickable(onClick = decline), contentAlignment = Alignment.Center) {
                        Text("✕  Not now", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                    // Pick up keeps beating, with a shine running across it.
                    Box(Modifier.weight(1.4f).height(66.dp).drawBehind {
                            for (i in 0..1) {
                                val f = (time.value / 1200f + i / 2f) % 1f
                                val grow = f * 14.dp.toPx()
                                drawRoundRect(Color(0xFFFF6F91).copy(alpha = 1f - f), Offset(-grow, -grow), androidx.compose.ui.geometry.Size(size.width + grow * 2, size.height + grow * 2),
                                    androidx.compose.ui.geometry.CornerRadius(size.height), style = Stroke(3.dp.toPx()))
                            }
                        }.graphicsLayer { val k = 1f + 0.06f * abs(sin(time.value / 260f)); scaleX = k; scaleY = k }
                        .clip(RoundedCornerShape(50)).background(Brush.horizontalGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF6F91), Color(0xFFB07CFF))))
                        .drawWithContent {
                            drawContent()
                            val x = (time.value % 1600) / 1600f * size.width * 2f - size.width * 0.5f
                            drawRect(Brush.linearGradient(listOf(Color.Transparent, Color(0x8CFFFFFF), Color.Transparent), Offset(x, 0f), Offset(x + size.width * 0.25f, size.height)))
                        }.clickable(onClick = accept), contentAlignment = Alignment.Center) {
                        Text("✦  Pick up", Modifier.graphicsLayer { translationY = -abs(sin(time.value / 200f)) * 5.dp.toPx() }, color = Color(0xFF2A0F14), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                }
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
    // The page has its own End button; this screen's is only for when the page never appears.
    var drawn by remember(c.id) { mutableStateOf(false) }
    val audio = remember { ctx.getSystemService(AudioManager::class.java) }
    // Their picture, handed to the page so that it can be the middle of the call.
    val face = remember(c.id) {
        val path = Link.current().peers["c_${c.peer}"]?.card?.photo.orEmpty()
        if (path.isEmpty()) "" else runCatching { "data:image/*;base64," + android.util.Base64.encodeToString(java.io.File(path).readBytes(), android.util.Base64.NO_WRAP) }.getOrDefault("")
    }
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
                        @JavascriptInterface fun photo(): String = face
                        @JavascriptInterface fun ready() { post { ready = true } }
                        @JavascriptInterface fun up() { post { drawn = true } }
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
            if (!drawn) {
                Round("✕", "End call", Color(0xFFE8455F), Modifier) { end(true) }
                Spacer(Modifier.height(20.dp))
            }
            }
        }
    }
}
