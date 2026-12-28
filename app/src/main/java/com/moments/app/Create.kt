package com.moments.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private class Look(val name: String, val dot: Color, val matrix: FloatArray?, val petals: Boolean = false)

private fun tint(r: Float, g: Float, b: Float, lift: Float) = floatArrayOf(r, 0f, 0f, 0f, lift, 0f, g, 0f, 0f, lift, 0f, 0f, b, 0f, lift, 0f, 0f, 0f, 1f, 0f)

private val looks = listOf(
    Look("Natural", Color(0xFFEDE4F0), null),
    Look("Bloom", Color(0xFFFF9EC0), tint(1.06f, 0.98f, 1.02f, 8f), true),
    Look("Peach", Color(0xFFFFB08F), tint(1.12f, 1.0f, 0.9f, 6f)),
    Look("Dusk", Color(0xFF9B7BD8), tint(0.95f, 0.88f, 1.15f, 2f)),
    Look("Mint", Color(0xFF7FE0C2), tint(0.9f, 1.07f, 1.02f, 4f)),
    Look("Ink", Color(0xFF777777), floatArrayOf(.33f, .59f, .11f, 0f, 0f, .33f, .59f, .11f, 0f, 0f, .33f, .59f, .11f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)),
)

private fun paintOf(m: FloatArray?) = Paint().apply { if (m != null) colorFilter = ColorMatrixColorFilter(ColorMatrix(m)) }

/** Draws the chosen look into the picture itself, so that saved and shared copies keep it. */
private fun render(source: Bitmap, look: Look, petals: Boolean): Bitmap {
    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawBitmap(source, 0f, 0f, paintOf(look.matrix))
    if (petals && look.petals) CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas),
        Size(out.width.toFloat(), out.height.toFloat())) { bloom(0.3f) }
    return out
}

/** A piece of text or an emoji placed on the picture; [x] and [y] are fractions of the frame. */
private data class Sticker(val text: String, val x: Float, val y: Float, val color: Long, val size: Float)

/** Puts the picture, whatever its shape, on a tall black frame and draws the stickers on it. */
private fun frame(source: Bitmap, stickers: List<Sticker>): Bitmap {
    val out = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(android.graphics.Color.BLACK)
    val k = minOf(1080f / source.width, 1920f / source.height)
    val w = source.width * k; val h = source.height * k
    canvas.drawBitmap(source, null, android.graphics.RectF((1080 - w) / 2, (1920 - h) / 2, (1080 + w) / 2, (1920 + h) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD }
    stickers.forEach {
        paint.textSize = it.size * 1080; paint.color = it.color.toInt()
        paint.setShadowLayer(8f, 0f, 3f, android.graphics.Color.BLACK)
        canvas.drawText(it.text, it.x * 1080, it.y * 1920 - (paint.ascent() + paint.descent()) / 2, paint)
    }
    return out
}

private val inks = listOf(0xFFFFFFFF, 0xFF000000, 0xFFFF6F91, 0xFFFFD45A, 0xFF5BE38B, 0xFF6FC3FF)
private val emojis = listOf("❤️", "🔥", "✨", "🌸", "🍿", "🎬", "🎧", "☕", "🚆", "😎", "😂", "🥳")

private fun write(ctx: Context, b: Bitmap, prefix: String): String {
    val f = File(ctx.filesDir, "$prefix${System.currentTimeMillis()}")
    f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    return f.absolutePath
}

private fun toGallery(ctx: Context, b: Bitmap): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "Moments_${System.currentTimeMillis()}.jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Moments")
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
    ctx.contentResolver.openOutputStream(uri)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
}.isSuccess

private fun ImageProxy.upright(mirror: Boolean): Bitmap {
    val raw = toBitmap()
    val m = Matrix().apply { postRotate(imageInfo.rotationDegrees.toFloat()); if (mirror) postScale(-1f, 1f) }
    val turned = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
    val big = maxOf(turned.width, turned.height)
    return if (big <= 1600) turned else Bitmap.createScaledBitmap(turned, turned.width * 1600 / big, turned.height * 1600 / big, true)
}

/** Camera and gallery in one screen: pick a look, then post, share as a moment or save. */
@Composable
fun Create(store: Store, onBack: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var extra by remember { mutableStateOf(listOf<String>()) }
    var look by remember { mutableStateOf(0) }
    var front by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var caption by remember { mutableStateOf("") }
    var song by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val stickers = remember { mutableStateListOf<Sticker>() }
    var gif by remember { mutableStateOf("") }
    var gifX by remember { mutableFloatStateOf(0.5f) }
    var gifY by remember { mutableFloatStateOf(0.7f) }
    var typing by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var songName by remember { mutableStateOf("") }
    fun discard() { shot = null; extra = emptyList(); note = ""; stickers.clear(); gif = "" }
    val gifs = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) {
            gif = store.keep(u, "gif")
            if (File(gif).length() > 700_000) note = "GIF is over 700 KB: others will not see it." else note = "Drag the GIF to place it."
        }
    }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }

    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val askStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { note = if (it) "Now tap Save again." else "Cannot save without that permission." }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(3)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val kept = withContext(Dispatchers.IO) { uris.take(3).mapIndexed { i, u -> store.keep(u, "pick${i}_") }.filter { it.isNotEmpty() } }
            shot = withContext(Dispatchers.IO) { kept.firstOrNull()?.let { loadBitmap(it, 1600) } }
            extra = kept.drop(1)
        }
    }
    val music = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) { song = store.keep(u, "song"); songName = "My song"; note = if (File(song).length() > 4_000_000) "Song is over 4 MB: it plays on your phone only." else "" }
    }
    LaunchedEffect(Unit) { if (!allowed) askCamera.launch(Manifest.permission.CAMERA) }
    BackHandler(shot != null) { discard() }

    fun take() {
        if (busy) return
        busy = true
        capture.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                shot = runCatching { image.upright(front) }.getOrNull(); image.close(); busy = false
            }
            override fun onError(e: ImageCaptureException) { note = "Could not take the photo."; busy = false }
        })
    }

    fun publish(asMoment: Boolean) {
        val source = shot ?: return
        if (busy) return
        busy = true
        scope.launch {
            val chosen = looks[look]
            // A moment keeps its petals moving, so they are not painted into the picture.
            val placed = stickers.toList()
            val path = withContext(Dispatchers.IO) {
                val looked = render(source, chosen, !asMoment)
                write(ctx, if (asMoment || placed.isNotEmpty()) frame(looked, placed) else looked, if (asMoment) "story" else "post")
            }
            if (asMoment) {
                val s = Story(System.currentTimeMillis(), store.uid, store.card.name, path, song, true, if (chosen.petals) 1 else 0, gif, gifX, gifY)
                store.addStory(s); Link.shareStory(s)
            } else {
                val post = Post(System.currentTimeMillis(), store.card.name, caption.trim(), (listOf(path) + extra).joinToString("|"), mine = true)
                store.posts.add(0, post); store.savePosts(); Link.share(post)
            }
            onDone()
        }
    }

    fun save() {
        val source = shot ?: return
        if (Build.VERSION.SDK_INT < 29 && ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            askStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE); return
        }
        scope.launch {
            val placed = stickers.toList()
            val ok = withContext(Dispatchers.IO) {
                val looked = render(source, looks[look], true)
                toGallery(ctx, if (placed.isEmpty()) looked else frame(looked, placed))
            }
            note = if (ok) "Saved to your gallery ✓" else "Could not save."
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ if (shot != null) discard() else onBack() }) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
            Text("✦ Create", Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (shot == null && allowed) IconButton({ front = !front }) { Icon(Icons.Default.Cameraswitch, "Flip camera", tint = Color.White) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(topStart = 46.dp, topEnd = 16.dp, bottomEnd = 46.dp, bottomStart = 16.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            val picture = shot
            if (picture != null) {
                val filtered = remember(picture, look) { render(picture, looks[look], false).asImageBitmap() }
                // The same tall frame that will be posted, so things stay where they are put.
                BoxWithConstraints(Modifier.aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)) {
                    val density = LocalDensity.current
                    val w = with(density) { maxWidth.toPx() }; val h = with(density) { maxHeight.toPx() }
                    Image(filtered, "Preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    if (looks[look].petals) BloomFilter(Modifier.fillMaxSize())
                    if (gif.isNotEmpty()) PlacedGif(gif, gifX, gifY, Modifier.pointerInput(gif, w, h) {
                        detectDragGestures { change, d -> change.consume(); gifX = (gifX + d.x / w).coerceIn(0f, 1f); gifY = (gifY + d.y / h).coerceIn(0f, 1f) }
                    })
                    stickers.forEachIndexed { i, st ->
                        var box by remember { mutableStateOf(IntSize.Zero) }
                        Text(st.text, Modifier.onSizeChanged { box = it }
                            .offset { IntOffset((st.x * w - box.width / 2).toInt(), (st.y * h - box.height / 2).toInt()) }
                            .pointerInput(i, w, h) {
                                detectDragGestures { change, d ->
                                    change.consume()
                                    stickers.getOrNull(i)?.let { now -> stickers[i] = now.copy(x = (now.x + d.x / w).coerceIn(0f, 1f), y = (now.y + d.y / h).coerceIn(0f, 1f)) }
                                }
                            }.pointerInput(i) { detectTapGestures(onLongPress = { if (i < stickers.size) stickers.removeAt(i) }) },
                            color = Color(st.color), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                            fontSize = with(density) { (st.size * w).toSp() })
                    }
                }
            } else if (allowed) {
                val view = remember { PreviewView(ctx).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
                DisposableEffect(front) {
                    val future = ProcessCameraProvider.getInstance(ctx)
                    var provider: ProcessCameraProvider? = null
                    var gone = false
                    future.addListener({
                        if (!gone) runCatching {
                            val p = future.get(); provider = p; p.unbindAll()
                            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                            p.bindToLifecycle(owner, if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                        }.onFailure { note = "Camera is not available." }
                    }, ContextCompat.getMainExecutor(ctx))
                    onDispose { gone = true; provider?.unbindAll() }
                }
                AndroidView(modifier = Modifier.fillMaxSize(), factory = { view }, update = { it.setLayerType(View.LAYER_TYPE_HARDWARE, paintOf(looks[look].matrix)) })
            } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Allow the camera to take photos here.", color = Color.White)
                TextButton({ askCamera.launch(Manifest.permission.CAMERA) }) { Text("Allow camera", color = Pop) }
            }
            if (picture == null && looks[look].petals) BloomFilter(Modifier.fillMaxSize())
        }
        Row(Modifier.padding(vertical = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            looks.forEachIndexed { i, l ->
                Column(Modifier.clickable { look = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(38.dp).border(2.dp, if (look == i) Color.White else Color.Transparent, CircleShape).padding(4.dp).background(l.dot, CircleShape))
                    Text(l.name, color = if (look == i) Color.White else Dim, fontSize = 11.sp)
                }
            }
        }
        if (note.isNotEmpty()) Text(note, color = Pop, fontSize = 12.sp)
        if (shot == null) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            IconButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Default.PhotoLibrary, "Gallery", Modifier.size(30.dp), tint = Color.White) }
            // Shutter: a white pearl inside a turning ring.
            val time by rememberClock()
            androidx.compose.foundation.Canvas(Modifier.size(78.dp).clip(CircleShape).clickable(enabled = allowed, onClickLabel = "Take photo") { take() }) {
                val r = size.minDimension / 2
                rotate(time % 4000 / 4000f * 360f) {
                    drawCircle(Brush.sweepGradient(listOf(Color(0xFFFF9EC0), Color(0xFFFFD45A), Color(0xFF9B7BD8), Color(0xFFFF9EC0))), r - 4.dp.toPx(), style = Stroke(5.dp.toPx()))
                }
                drawCircle(if (busy) Pop else Color.White, r - 13.dp.toPx())
                drawCircle(Color(0x33FF6F91), (r - 22.dp.toPx()) * (1f + 0.12f * kotlin.math.sin(time / 350f)))
            }
            Spacer(Modifier.size(48.dp))
        } else {
            TextField(caption, { caption = it.take(280) }, Modifier.fillMaxWidth(), placeholder = { Text(if (extra.isEmpty()) "Write a caption" else "Caption (+${extra.size} more photos)") },
                shape = RoundedCornerShape(22.dp), maxLines = 2,
                colors = TextFieldDefaults.colors(focusedContainerColor = Panel, unfocusedContainerColor = Panel, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ typing = true }) { Text("Aa Text", color = Color.White) }
                TextButton({ gifs.launch("image/gif") }) { Text(if (gif.isEmpty()) "GIF" else "GIF ✓", color = Color.White) }
                TextButton({ picking = true }) { Text(if (song.startsWith("https://")) "♪ $songName" else "♪ Online song", color = Color.White, maxLines = 1) }
                TextButton({ music.launch("audio/*") }) { Text(if (song.isNotEmpty() && !song.startsWith("https://")) "♫ Added" else "♫ My files", color = Color.White) }
                TextButton({ save() }) { Text("⤓ Save", color = Color.White) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                emojis.forEach { e -> Text(e, Modifier.clickable { if (stickers.size < 12) stickers.add(Sticker(e, 0.5f, 0.4f, 0xFFFFFFFF, 0.13f)) }.padding(8.dp), fontSize = 22.sp) }
            }
            Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Moment", Modifier.weight(1f), Panel, Color.White) { publish(true) }
                BigButton("Post", Modifier.weight(1f)) { publish(false) }
            }
        }
    }
    if (picking) SongSearch({ song = it.url; songName = it.title.take(18); picking = false; note = "Online songs play on moments." }) { picking = false }
    if (typing) {
        var words by remember { mutableStateOf("") }
        var ink by remember { mutableStateOf(0) }
        AlertDialog(onDismissRequest = { typing = false }, containerColor = Sheet, title = { Text("Add text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Field(words, "Your words") { words = it.take(40) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        inks.forEachIndexed { i, c -> Box(Modifier.size(30.dp).border(2.dp, if (ink == i) Pop else Color.Gray, CircleShape).padding(4.dp).background(Color(c), CircleShape).clickable { ink = i }) }
                    }
                    Text("Drag to move. Press and hold to remove.", color = Dim, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton({ if (words.isNotBlank() && stickers.size < 12) stickers.add(Sticker(words.trim(), 0.5f, 0.3f, inks[ink], 0.075f)); typing = false }) { Text("Add", color = Pop) } })
    }
}
