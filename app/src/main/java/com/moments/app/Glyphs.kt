package com.moments.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The app's own line icons. */
object Glyphs {
    private fun glyph(name: String, d: String): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()

    val Bloom = glyph("bloom", "M12 10C9 7 10 3 12 3C14 3 15 7 12 10ZM14 12C17 9 21 10 21 12C21 14 17 15 14 12ZM12 14C15 17 14 21 12 21C10 21 9 17 12 14ZM10 12C7 15 3 14 3 12C3 10 7 9 10 12Z")
    val Whisper = glyph("whisper", "M4 5H15A5 5 0 0 1 15 15H10L5 20V15A4 4 0 0 1 3 12V7C3 6 3 5 4 5ZM8 10H8.1M12 10H12.1M16 10H16.1")
    val Radar = glyph("radar", "M12 3A9 9 0 1 0 21 12M12 7A5 5 0 1 0 17 12M12 12L19 5M12 12H12.1")
    val Adda = glyph("adda", "M5 9H16V14A5 5 0 0 1 11 19H10A5 5 0 0 1 5 14ZM16 10H18A2.5 2.5 0 0 1 18 15H16M8 3C7 4.5 9 5 8 6.5M12 3C11 4.5 13 5 12 6.5M4 21H18")
    val Id = glyph("id", "M6 3H18A2 2 0 0 1 20 5V19A2 2 0 0 1 18 21H6A2 2 0 0 1 4 19V5A2 2 0 0 1 6 3ZM12 8A2.5 2.5 0 1 0 12.01 8M8 17C8 13 16 13 16 17")
    val Explore = glyph("explore", "M10.5 4A6.5 6.5 0 1 0 10.51 4M15.5 15.5L20 20M18 3V7M16 5H20")
    val Talk = glyph("talk", "M12 4A8 8 0 1 0 8 19L4 20L5 16A8 8 0 0 0 12 4Z")
    val Send = glyph("send", "M21 4L3 11L10 13L13 20ZM10 13L21 4")
    val Keep = glyph("keep", "M7 3H17V21L12 17L7 21Z")
    val Full = glyph("full", "M4 8V4H8M16 4H20V8M20 16V20H16M8 20H4V16M9 12H15")
}
