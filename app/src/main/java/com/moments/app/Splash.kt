package com.moments.app

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

private fun span(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

/** Two lights orbit, spiral together, burst into one moment; then the name rises letter by letter. */
@Composable
fun Splash(onDone: () -> Unit) {
    val t = remember { Animatable(0f) }
    var done by remember { mutableStateOf(false) }
    fun finish() { if (!done) { done = true; onDone() } }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(2600, easing = LinearEasing)); finish() }
    Box(Modifier.fillMaxSize().background(Ink).clickable(remember { MutableInteractionSource() }, null) { finish() }) {
        Canvas(Modifier.fillMaxSize()) {
            val v = t.value
            val c = Offset(size.width / 2, size.height * 0.42f)
            val unit = size.width
            val join = FastOutSlowInEasing.transform(span(v, 0f, 0.45f))
            fun orb(p: Float, phase: Float): Offset {
                val r = unit * 0.42f * (1f - p)
                val a = phase + p * 2.6f * PI.toFloat()
                return c + Offset(cos(a) * r, sin(a) * r * 0.75f)
            }
            fun glow(o: Offset, color: Color, r: Float, alpha: Float) = drawCircle(
                Brush.radialGradient(listOf(color.copy(alpha = alpha), Color.Transparent), o, r), r, o)
            if (v < 0.47f) {
                listOf(Pop to 0f, Rose to PI.toFloat()).forEach { (col, ph) ->
                    for (i in 14 downTo 1) {
                        val p = (join - i * 0.022f).coerceAtLeast(0f)
                        drawCircle(col.copy(alpha = 0.35f * (1f - i / 15f)), unit * 0.028f * (1f - i / 18f), orb(p, ph))
                    }
                    glow(orb(join, ph), col, unit * 0.14f, 0.8f)
                    drawCircle(col, unit * 0.032f, orb(join, ph))
                }
            }
            val burst = FastOutSlowInEasing.transform(span(v, 0.45f, 0.80f))
            if (v >= 0.45f) {
                glow(c, Color(0xFFFF9D5C), unit * (0.2f + 0.45f * burst), 0.55f * (1f - burst * 0.6f))
                for (k in 0..2) {
                    val q = span(v, 0.45f + k * 0.05f, 0.75f + k * 0.06f)
                    if (q > 0f && q < 1f) drawCircle(if (k % 2 == 0) Pop else Rose, unit * 0.5f * q, c, 1f - q, Stroke(3.dp.toPx() * (1f - q) + 1f))
                }
                for (i in 0 until 36) {
                    val a = i * 2.399f
                    val d = unit * (0.12f + (i % 5) * 0.07f) * burst
                    val o = c + Offset(cos(a) * d, sin(a) * d + unit * 0.12f * burst * burst)
                    drawCircle(listOf(Pop, Rose, Color.White)[i % 3].copy(alpha = 1f - span(v, 0.6f, 0.85f)), unit * (0.006f + (i % 3) * 0.003f), o)
                }
                val s = unit * 0.11f * spring(span(v, 0.45f, 0.72f))
                drawCircle(Pop, s * 0.75f, c - Offset(s * 0.38f, 0f))
                drawCircle(Rose.copy(alpha = 0.85f), s * 0.75f, c + Offset(s * 0.38f, 0f))
                val star = Path().apply {
                    moveTo(c.x, c.y - s * 0.55f); quadraticBezierTo(c.x, c.y, c.x + s * 0.55f, c.y)
                    quadraticBezierTo(c.x, c.y, c.x, c.y + s * 0.55f); quadraticBezierTo(c.x, c.y, c.x - s * 0.55f, c.y)
                    quadraticBezierTo(c.x, c.y, c.x, c.y - s * 0.55f); close()
                }
                drawPath(star, Color.White)
            }
        }
        Column(Modifier.fillMaxWidth().align(Alignment.Center).padding(top = 110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row {
                "Moments".forEachIndexed { i, ch ->
                    val q = FastOutSlowInEasing.transform(span(t.value, 0.56f + i * 0.028f, 0.72f + i * 0.028f))
                    Text(ch.toString(), color = Color.White.copy(alpha = q), fontSize = 42.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.offset(y = (22 * (1f - q)).dp))
                }
            }
            Text("find your company", color = Dim.copy(alpha = span(t.value, 0.8f, 0.95f)), fontSize = 14.sp, letterSpacing = 3.sp)
        }
    }
}

private fun spring(x: Float): Float = if (x >= 1f) 1f else 1f - exp(-6f * x) * cos(9f * x)
