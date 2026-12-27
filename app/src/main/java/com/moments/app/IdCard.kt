package com.moments.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

fun cardBrush(c: CardStyle): Brush {
    val cols = c.bgColors.take(c.bgCount.coerceIn(1, 3)).map { Color(it) }
    if (cols.size == 1) return androidx.compose.ui.graphics.SolidColor(cols[0])
    return object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val a = c.angle * PI.toFloat() / 180f
            val dx = cos(a); val dy = sin(a)
            val half = (abs(dx) * size.width + abs(dy) * size.height) / 2f
            val mid = Offset(size.width / 2, size.height / 2)
            return LinearGradientShader(mid - Offset(dx * half, dy * half), mid + Offset(dx * half, dy * half), cols)
        }
    }
}

@Composable
fun Avatar(c: CardStyle, size: Int) {
    val shape = when (c.shape) { 1 -> RoundedCornerShape((size / 4).dp); 2 -> CutCornerShape((size / 4).dp); else -> CircleShape }
    var m: Modifier = Modifier.size(size.dp)
    if (c.ring) m = m.border((size / 30).coerceAtLeast(2).dp, Color(c.accent), shape).padding((size / 18).coerceAtLeast(3).dp)
    Box(m.clip(shape).background(Color(c.accent).copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
        val img = rememberPhoto(c.photo)
        if (img != null) Image(img, "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(c.name.take(1).uppercase(), color = Color(c.textColor), fontSize = (size / 2.6f).sp, fontWeight = FontWeight.Bold)
    }
}

