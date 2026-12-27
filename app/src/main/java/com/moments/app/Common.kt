package com.moments.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import java.io.File
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF1C0B26)
val Panel = Color(0x1AFFFFFF)
val Sheet = Color(0xFF2C1433)
val Pop = Color(0xFFFFB08F)
val Rose = Color(0xFFFF7A8F)
val Dim = Color(0xFFC9B8D0)
/** The app's own typeface, so that the phone's decorative system fonts cannot change how it reads. */
val Face = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.font.Font(R.font.outfit_regular, FontWeight.Normal),
    androidx.compose.ui.text.font.Font(R.font.outfit_semi, FontWeight.SemiBold),
    androidx.compose.ui.text.font.Font(R.font.outfit_bold, FontWeight.Bold),
)
val Serif = Face

fun appTypography(): Typography {
    val t = Typography()
    fun androidx.compose.ui.text.TextStyle.own() = copy(fontFamily = Face)
    return Typography(t.displayLarge.own(), t.displayMedium.own(), t.displaySmall.own(), t.headlineLarge.own(), t.headlineMedium.own(), t.headlineSmall.own(),
        t.titleLarge.own(), t.titleMedium.own(), t.titleSmall.own(), t.bodyLarge.own(), t.bodyMedium.own(), t.bodySmall.own(), t.labelLarge.own(), t.labelMedium.own(), t.labelSmall.own())
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, color: Color = Pop, content: Color = Ink, onClick: () -> Unit) {
    val fill = if (color == Pop) Modifier.background(Brush.linearGradient(listOf(Color(0xFFFFC9A8), Color(0xFFFF7E73))), RoundedCornerShape(50)) else Modifier
    Button(onClick, modifier.fillMaxWidth().height(52.dp).then(fill), shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = if (color == Pop) Color.Transparent else color, contentColor = content)) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
        Text(title, Modifier.weight(1f).padding(start = 8.dp), color = Color.White, fontSize = 21.sp, fontFamily = Serif, fontWeight = FontWeight.SemiBold)
        actions()
    }
}

@Composable
fun Field(value: String, label: String, modifier: Modifier = Modifier, password: Boolean = false, number: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        shape = RoundedCornerShape(14.dp),
        visualTransformation = if (password) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = when {
            password -> androidx.compose.ui.text.input.KeyboardType.Password
            number -> androidx.compose.ui.text.input.KeyboardType.Number
            else -> androidx.compose.ui.text.input.KeyboardType.Text
        }))
}

@Composable
fun Choices(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, o ->
            FilterChip(selected == i, { onSelect(i) }, { Text(o) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Pop, selectedLabelColor = Ink))
        }
    }
}

/** Decodes a picture at most [max] pixels wide or tall, upright as the camera took it. */
fun loadBitmap(path: String, max: Int): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(path))) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val big = maxOf(info.size.width, info.size.height)
        if (big > max) d.setTargetSize((info.size.width * max / big).coerceAtLeast(1), (info.size.height * max / big).coerceAtLeast(1))
    } else {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / s > max) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    }
}.getOrNull()

private val photos = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Decodes away from the screen thread and remembers the result, so that lists scroll smoothly. */
@Composable
fun rememberPhoto(path: String): ImageBitmap? = produceState(if (path.isEmpty()) null else photos.get(path), path) {
    value = if (path.isEmpty()) null else photos.get(path) ?: withContext(Dispatchers.IO) { loadBitmap(path, 1200)?.asImageBitmap() }?.also { photos.put(path, it) }
}.value

/** The app wears the colours of the owner's ID card. */
fun Modifier.backdrop(c: CardStyle): Modifier = drawWithCache {
    val a = Color(c.bgColors[0]); val b = Color(c.bgColors[1]); val d = Color(c.bgColors[2])
    fun dark(x: Color, keep: Float) = lerp(Color(0xFF12071A), x, keep)
    val base = Brush.verticalGradient(listOf(dark(a, 0.8f), dark(b, 0.5f), dark(a, 0.6f)))
    val top = Brush.radialGradient(listOf(d.copy(alpha = 0.30f), Color.Transparent), Offset(0f, size.height * 0.12f), size.width * 0.9f)
    val side = Brush.radialGradient(listOf(d.copy(alpha = 0.24f), Color.Transparent), Offset(size.width, size.height * 0.62f), size.width * 0.9f)
    onDrawBehind { drawRect(base); drawRect(top); drawRect(side) }
}

fun Modifier.glass(r: Int = 24): Modifier = clip(RoundedCornerShape(r.dp)).background(Panel).border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(r.dp))

fun sharePlan(ctx: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(i, "Share my plan"))
}
