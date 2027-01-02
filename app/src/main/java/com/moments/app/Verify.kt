package com.moments.app

import android.Manifest
import java.io.ByteArrayOutputStream
import android.util.Base64
import android.graphics.Matrix
import android.graphics.Bitmap
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Act(val ask: String) {
    Blink("Blink your eyes 👁"), Smile("Smile 😄"), Turn("Turn your head fully to one side ↔"), Up("Lift your chin up ⬆")
}

/**
 * Checks that a living person is in front of the camera by asking for actions in a random order.
 * A printed or on-screen picture cannot do them. Frames are looked at and thrown away.
 */
private class Liveness {
    var hint by mutableStateOf("")
    var done by mutableStateOf(0)
    var passed by mutableStateOf(false)
    var failed by mutableStateOf("")
    var seen by mutableStateOf(false)
    /** A small picture taken as the check begins; only sent if a review is needed. */
    var selfie = ""
    var wantSelfie = false

    // Blink is always asked, since no still picture can do it.
    private var acts = listOf<Act>()
    val total get() = acts.size + 1
    private var step = 0
    private var person: Int? = null
    private var since = 0L
    private var deadline = 0L
    private var lost = 0L
    private var ready = false
    private var closed = false
    private var side = 0f

    init { restart() }

    fun restart() {
        acts = (Act.entries.filter { it != Act.Blink }.shuffled().take(2) + Act.Blink).shuffled()
        step = 0; done = 0; person = null; since = 0; lost = 0; failed = ""; passed = false; selfie = ""
        fresh()
        hint = "Put your face in the circle"
    }

    private fun fresh() { ready = false; closed = false; side = 0f; since = 0 }

    private fun stop(why: String) { failed = why }

    /** True once, when the face is straight and steady. */
    val posing get() = wantSelfie && selfie.isEmpty() && step == 1

    fun look(faces: List<Face>, width: Int, height: Int) {
        if (passed || failed.isNotEmpty()) return
        val now = SystemClock.elapsedRealtime()
        seen = faces.size == 1
        if (faces.size > 1) { if (step > 0) stop("Only one person should be in the picture.") else hint = "Only one person, please"; return }
        val f = faces.firstOrNull()
        if (f == null) {
            if (lost == 0L) lost = now
            if (step > 0 && now - lost > 1500) stop("Your face left the circle.")
            else if (step == 0) { hint = "Put your face in the circle"; since = 0 }
            return
        }
        lost = 0
        // The same face has to do every action.
        if (step > 0 && person != null && f.trackingId != person) return stop("The face changed. Stay in front of the camera.")
        val left = f.leftEyeOpenProbability ?: return
        val right = f.rightEyeOpenProbability ?: return
        val smile = f.smilingProbability ?: return
        val yaw = f.headEulerAngleY
        val pitch = f.headEulerAngleX
        val open = left > 0.6f && right > 0.6f
        val straight = abs(yaw) < 10 && abs(pitch) < 12

        if (step == 0) {
            val share = f.boundingBox.width().toFloat() / minOf(width, height)
            hint = when {
                share < 0.35f -> "Come a little closer"
                share > 0.95f -> "Move a little back"
                !straight -> "Look straight at the camera"
                !open -> "Keep your eyes open"
                else -> "Hold still…"
            }
            if (hint != "Hold still…") { since = 0; return }
            if (since == 0L) since = now
            if (now - since > 1000) { person = f.trackingId; next(now) }
            return
        }

        if (now > deadline) return stop("That took too long.")
        val act = acts[step - 1]
        // Each action has to start from a plain face, so a fixed smile or tilt does not count.
        if (!ready) {
            ready = straight && open && smile < 0.4f
            hint = if (ready) act.ask else "Look straight, relax your face"
            return
        }
        hint = act.ask
        when (act) {
            Act.Blink -> if (left < 0.25f && right < 0.25f) closed = true else if (closed && open) next(now)
            Act.Smile -> if (smile > 0.8f) next(now)
            Act.Up -> if (pitch > 18) next(now)
            Act.Turn -> if (abs(yaw) > 30) next(now)
        }
    }

    private fun next(now: Long) {
        done = ++step
        fresh()
        if (step > acts.size) { passed = true; hint = "That's really you ✓"; return }
        deadline = now + 9000
        hint = "Look straight, relax your face"
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun Camera(check: Liveness, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    val ctx = LocalContext.current
    val main = remember { ContextCompat.getMainExecutor(ctx) }
    val detector = remember {
        FaceDetection.getClient(FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL).setMinFaceSize(0.2f).enableTracking().build())
    }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) { onDispose { provider?.unbindAll(); detector.close() } }
    AndroidView(modifier = modifier, factory = { c ->
        val view = PreviewView(c).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        val future = ProcessCameraProvider.getInstance(c)
        future.addListener({
            runCatching {
                val p = future.get()
                val show = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val read = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                read.setAnalyzer(main) { frame: ImageProxy ->
                    val picture = frame.image
                    if (picture == null) { frame.close(); return@setAnalyzer }
                    val turn = frame.imageInfo.rotationDegrees
                    val w = if (turn % 180 == 0) frame.width else frame.height
                    val h = if (turn % 180 == 0) frame.height else frame.width
                    detector.process(InputImage.fromMediaImage(picture, turn))
                        .addOnFailureListener { check.hint = "Getting the face checker ready. Keep the internet on…" }
                        .addOnSuccessListener { check.look(it, w, h); if (check.posing) check.selfie = runCatching { small(frame.toBitmap(), turn) }.getOrDefault("") }
                        .addOnCompleteListener { frame.close() }
                }
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, show, read)
                provider = p
            }.onFailure { check.failed = "The front camera could not be opened." }
        }, main)
        view
    })
}

/** An upright copy no wider than 320 dots, as base64 text. */
private fun small(full: Bitmap, turn: Int): String {
    val scale = 320f / maxOf(full.width, full.height)
    val m = Matrix().apply { postRotate(turn.toFloat()); postScale(scale, scale) }
    val out = ByteArrayOutputStream()
    Bitmap.createBitmap(full, 0, 0, full.width, full.height, m, true).compress(Bitmap.CompressFormat.JPEG, 60, out)
    return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}

/** Stands between a new account and the rest of the app. */
@Composable
fun VerifyScreen(store: Store, done: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(true) }
    var started by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf("") }
    var tries by remember { mutableStateOf(0) }
    var fails by remember { mutableStateOf(0) }
    val check = remember { Liveness() }
    var allowed by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; started = it }

    // Already verified on another phone?
    LaunchedEffect(Unit) { runCatching { Cloud.checkReal() }; check.wantSelfie = true; checking = false }
    suspend fun save() {
        // Without a picture the team has nothing to look at, so the check is done again.
        if (check.selfie.isEmpty()) { tries++; check.restart(); check.failed = "The selfie was not captured. Please try again."; return }
        saving = "Sending your selfie…"
        runCatching { Cloud.markReal(check.selfie) }.onSuccess { done() }.onFailure { saving = "Could not save. Check your internet and tap to retry." }
    }
    LaunchedEffect(check.passed) { if (check.passed) { delay(900); save() } }
    // Twice in a row means this is not a live face: the account shows as not verified.
    LaunchedEffect(check.failed) { if (check.failed.isNotEmpty() && !check.failed.startsWith("The front camera") && ++fails >= 2) runCatching { Cloud.markFail() } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Text("Are you real?", color = Color.White, fontSize = 30.sp, fontFamily = Serif, fontWeight = FontWeight.Bold)
        Text("A live check, then the Moments team looks at one selfie and gives your badge.", color = Dim, textAlign = TextAlign.Center, fontSize = 13.sp)
        if (checking) CircularProgressIndicator(color = Pop)
        else {
            Box(Modifier.size(290.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(270.dp).clip(CircleShape).background(Color.Black), contentAlignment = Alignment.Center) {
                    if (started && allowed && !check.passed && check.failed.isEmpty()) key(tries) { Camera(check, Modifier.fillMaxSize()) }
                    else Text(if (check.passed) "✓" else if (check.failed.isNotEmpty()) "✕" else "🙂", color = if (check.passed) Color(0xFF5BE38B) else Rose, fontSize = 80.sp)
                }
                Canvas(Modifier.fillMaxSize()) {
                    val line = Stroke(7.dp.toPx())
                    drawCircle(if (check.seen) Color(0x66FF9EC0) else Color(0x33FFFFFF), size.minDimension / 2 - line.width / 2, style = line)
                    drawArc(Color(0xFF5BE38B), -90f, 360f * check.done / check.total, false, style = line,
                        topLeft = androidx.compose.ui.geometry.Offset(line.width / 2, line.width / 2),
                        size = androidx.compose.ui.geometry.Size(size.width - line.width, size.height - line.width))
                }
            }
            Text(if (check.failed.isNotEmpty()) check.failed else if (started) check.hint else "Good light, no mask or sunglasses.",
                color = if (check.failed.isNotEmpty()) Rose else Color.White, fontSize = 20.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
            Text("The selfie is deleted when you are approved. A rejected one is kept for up to 30 days.",
                color = Color(0xFFFFD45A), fontSize = 12.sp, textAlign = TextAlign.Center)
            if (check.passed) { if (saving.isNotEmpty()) TextButton({ scope.launch { save() } }) { Text(saving, color = Pop) } }
            else if (!started || check.failed.isNotEmpty()) BigButton(if (check.failed.isNotEmpty()) "Try again" else "Start check") {
                if (check.failed.isNotEmpty()) { tries++; check.restart() }
                if (allowed) started = true else ask.launch(Manifest.permission.CAMERA)
            }
        }
        TextButton(done) { Text("Do it later", color = Dim) }
    }
}

/** Sits above my own ID card until the account is verified, then goes away. */
@Composable
fun VerifyStrip(verify: () -> Unit) {
    if (!Cloud.on) return
    LaunchedEffect(Unit) { runCatching { Cloud.checkReal() } }
    val state = Cloud.verifyState
    if (state == 1 || state < 0) return
    val rejected = state == 3
    val tint = if (rejected) Color(0xFFFF4D5E) else Color(0xFFFFC34D)
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(tint.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(10.dp).background(tint, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(if (rejected) "Rejected" else if (state == 2) "Processing" else "Pending verification", color = tint, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(when {
                rejected -> Cloud.whyRejected.ifEmpty { "The check could not confirm you." } + " You can try again."
                state == 2 -> "The Moments team is checking your selfie."
                else -> "Send a live selfie for the team to approve."
            }, color = Dim, fontSize = 12.sp)
        }
        if (state != 2) TextButton(verify) { Text(if (rejected) "Try again" else "Verify now", color = Color.White, fontWeight = FontWeight.Bold) }
    }
}

/** Public or private, and what the badges mean. */
@Composable
fun PrivacyRow() {
    if (!Cloud.on) return
    val scope = rememberCoroutineScope()
    var about by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { runCatching { Cloud.privacy() } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(18.dp)).background(Color(0x22FFFFFF)).padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(if (Cloud.isPrivate) "🔒 Private" else "🌍 Public", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(note.ifEmpty { if (Cloud.isPrivate) "Only people you accept see your posts and moments." else "Everyone on Moments can see your posts and moments." }, color = Dim, fontSize = 11.sp)
        }
        TextButton({ about = true }) { Text("ⓘ", color = Color.White, fontSize = 18.sp) }
        Switch(Cloud.isPrivate, { wanted -> scope.launch { note = runCatching { Cloud.privacy(wanted) }.fold({ "" }, { "Could not change it. Check your internet." }) } })
    }
    if (about) AlertDialog(onDismissRequest = { about = false }, containerColor = Sheet, title = { Text("Verification badges") },
        text = { Text("Verified: the team looked at your selfie and approved it. Changing your name or ID needs a new selfie.\n\nProcessing: your selfie is waiting for the team.\n\nRejected: the team or the check could not confirm you. The reason is shown, and you can try again.\n\nPending: no selfie sent yet.") },
        confirmButton = { TextButton({ about = false }) { Text("OK", color = Pop) } })
}
