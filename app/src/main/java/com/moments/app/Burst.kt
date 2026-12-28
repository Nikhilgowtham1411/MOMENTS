package com.moments.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** A like, made loud: a heart slams in, rings blast outwards and small hearts explode across the screen. */
object Burst {
    var count by mutableStateOf(0)
    fun fire() { count++ }
}

private fun DrawScope.heart(at: Offset, w: Float, turn: Float, color: Brush, alpha: Float) {
    val path = Path().apply {
        moveTo(0f, w * 0.42f)
        cubicTo(-w * 0.75f, -w * 0.05f, -w * 0.42f, -w * 0.62f, 0f, -w * 0.22f)
        cubicTo(w * 0.42f, -w * 0.62f, w * 0.75f, -w * 0.05f, 0f, w * 0.42f)
        close()
    }
    translate(at.x, at.y) { rotate(turn, Offset.Zero) { drawPath(path, color, alpha = alpha.coerceIn(0f, 1f)) } }
}

private val reds = listOf(Color(0xFFFF4F7B), Color(0xFFFF9EC0), Color(0xFFFFD45A), Color(0xFFFF7A59), Color(0xFFC77DFF))

@Composable
fun BurstLayer() {
    var seen by remember { mutableStateOf(Burst.count) }
    val now = Burst.count
    if (now == seen) return
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(now) { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    val t by rememberClock(now)
    val q = (t / 1600f).coerceAtMost(1f)
    Canvas(Modifier.fillMaxSize()) {
        val mid = Offset(size.width / 2, size.height * 0.45f)
        val fade = ((1f - q) / 0.3f).coerceIn(0f, 1f)
        drawRect(Brush.radialGradient(listOf(Color(0xFFFF4F7B).copy(alpha = 0.55f * (1f - q)), Color.Transparent), mid, size.height * 0.6f))
        for (i in 0..2) {
            val r = ((q - i * 0.09f) / 0.55f).coerceIn(0f, 1f)
            if (r > 0f && r < 1f) drawCircle(reds[i].copy(alpha = 1f - r), size.width * (0.15f + 0.8f * r), mid, style = Stroke(size.width * 0.04f * (1f - r)))
        }
        val out = 1f - (1f - q).pow(3)
        for (i in 0 until 46) {
            val a = i * 2.399963f
            val far = size.width * (0.28f + (i * 37 % 100) / 130f) * out
            val drop = size.height * 0.28f * q * q
            heart(mid + Offset(cos(a) * far, sin(a) * far * 1.25f + drop), size.width * (0.035f + (i % 5) * 0.012f), a * 57f + q * 300f,
                Brush.linearGradient(listOf(reds[i % reds.size], reds[(i + 1) % reds.size])), fade)
        }
        // The big one overshoots, beats twice and flies up.
        val pop = (t / 260f).coerceAtMost(1f)
        val over = 1f + 2.7f * (pop - 1f).pow(3) + 1.7f * (pop - 1f).pow(2)
        val beat = if (t in 350..900) 1f + 0.14f * sin((t - 350) / 550f * 12.566f).coerceAtLeast(0f) else 1f
        val lift = ((q - 0.68f) / 0.32f).coerceIn(0f, 1f)
        val big = size.width * 0.62f * over * beat * (1f - lift * 0.55f)
        val spot = mid - Offset(0f, size.height * 0.55f * lift * lift)
        heart(spot, big * 1.14f, -10f * (1f - pop), Brush.linearGradient(listOf(Color.White, Color.White)), fade * 0.9f)
        heart(spot, big, -10f * (1f - pop), Brush.radialGradient(listOf(Color(0xFFFF9EC0), Color(0xFFFF2E63)), Offset.Zero, (big * 0.6f).coerceAtLeast(1f)), fade)
    }
    if (q >= 1f) seen = now
}
