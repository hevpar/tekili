package chat.simplex.common.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * Têkilî: own design language "Kilîm".
 * Three signs run through the app: the diamond (kilim pattern) for everything you tap,
 * the woven band as divider, and the sun with 21 rays for the radio.
 * Colours: green (brand), gold (accent), plus a warm paper white and a dark fir green.
 */

val TekiliGreen = Color(0xFF0FA369)
val TekiliGreenDeep = Color(0xFF0B7A50)
val TekiliGreenNight = Color(0xFF0A1F18)
val TekiliGreenNightSoft = Color(0xFF123328)
val TekiliGold = Color(0xFFF5B301)
val TekiliGoldDeep = Color(0xFFC98F00)
val TekiliPaper = Color(0xFFFAF7F0)
val TekiliInk = Color(0xFF14201B)
val TekiliRed = Color(0xFFD9423B)

/** Rounded diamond: a square rotated by 45°. The content stays upright. */
@Composable
fun TekiliDiamond(
  size: Dp,
  color: Color,
  modifier: Modifier = Modifier,
  corner: Dp = size * 0.22f,
  content: @Composable BoxScope.() -> Unit = {}
) {
  Box(modifier.size(size), contentAlignment = Alignment.Center) {
    Box(
      Modifier
        .size(size * 0.74f)
        .rotate(45f)
        .clip(RoundedCornerShape(corner))
        .background(color)
    )
    content()
  }
}

/** Woven band: a row of small diamonds, like the edge of a kilim. */
fun Modifier.kilimBand(color: Color, height: Dp = 10.dp, second: Color? = null): Modifier = drawBehind {
  drawKilimBand(color, second ?: color.copy(alpha = color.alpha * 0.45f), height.toPx(), size.height - height.toPx())
}

fun DrawScope.drawKilimBand(color: Color, second: Color, h: Float, top: Float) {
  val step = h * 1.6f
  var x = -step / 2
  var i = 0
  while (x < size.width + step) {
    val cx = x + step / 2
    val cy = top + h / 2
    val p = Path().apply {
      moveTo(cx, cy - h / 2)
      lineTo(cx + step / 2, cy)
      lineTo(cx, cy + h / 2)
      lineTo(cx - step / 2, cy)
      close()
    }
    drawPath(p, if (i % 2 == 0) color else second)
    x += step
    i++
  }
}

/** Woven divider as a separate element. */
@Composable
fun KilimDivider(modifier: Modifier = Modifier, color: Color = TekiliGold, height: Dp = 6.dp) {
  Canvas(modifier.fillMaxWidth().height(height)) {
    drawKilimBand(color.copy(alpha = 0.55f), color.copy(alpha = 0.18f), size.height, 0f)
  }
}

/**
 * Sun with 21 rays around a circle. [level] 0..1 lets the rays grow (volume),
 * [phase] rotates a glow around the circle (waiting, receiving).
 */
fun DrawScope.drawSunRays(color: Color, inner: Float, level: Float, phase: Float = -1f, rays: Int = 21, base: Float = 0.10f) {
  val c = Offset(size.width / 2, size.height / 2)
  val maxLen = (size.minDimension / 2 - inner).coerceAtLeast(1f)
  for (i in 0 until rays) {
    val a = (2 * PI * i / rays - PI / 2).toFloat()
    // every ray gets a slightly different amplitude, so it lives instead of pumping
    val wobble = 0.65f + 0.35f * sin(i * 2.4f + level * 9f)
    var len = maxLen * (base + (1f - base) * level.coerceIn(0f, 1f) * wobble)
    var alpha = 0.55f + 0.45f * level.coerceIn(0f, 1f)
    if (phase >= 0f) {
      val d = ((i.toFloat() / rays - phase + 1f) % 1f)
      val glow = (1f - d * 3f).coerceIn(0f, 1f)
      len = maxLen * (base + 0.55f * glow)
      alpha = 0.35f + 0.65f * glow
    }
    val s = Offset(c.x + cos(a) * inner, c.y + sin(a) * inner)
    val e = Offset(c.x + cos(a) * (inner + len), c.y + sin(a) * (inner + len))
    drawLine(color.copy(alpha = alpha), s, e, strokeWidth = (size.minDimension * 0.022f).coerceAtLeast(3f), cap = StrokeCap.Round)
  }
}

/** Thin ring. */
fun DrawScope.drawRing(color: Color, radius: Float, width: Float) {
  drawCircle(color, radius, style = Stroke(width))
}

/** Kilim surface as a calm background (for radio and empty states): offset, hairline diamonds. */
fun DrawScope.drawKilimField(color: Color, cell: Float) {
  val w = cell
  val h = cell * 1.25f
  var row = 0
  var y = -h
  while (y < size.height + h) {
    var x = if (row % 2 == 0) -w else -w / 2
    while (x < size.width + w) {
      val p = Path().apply {
        moveTo(x + w / 2, y)
        lineTo(x + w, y + h / 2)
        lineTo(x + w / 2, y + h)
        lineTo(x, y + h / 2)
        close()
      }
      drawPath(p, color, style = Stroke(1.2f))
      // small core in every second diamond
      if ((row + (x / w).toInt()) % 3 == 0) {
        drawRect(color, Offset(x + w / 2 - 2f, y + h / 2 - 2f), Size(4f, 4f))
      }
      x += w
    }
    y += h / 2
    row++
  }
}

/** Stepped diamond as in the background pattern: the Têkilî sign in large (empty states, greeting). */
@Composable
fun KilimEmblem(size: Dp, modifier: Modifier = Modifier, outer: Color = TekiliGreen, inner: Color = TekiliGold) {
  Canvas(modifier.size(size)) {
    val n = 17
    val cell = this.size.minDimension / n
    val m = n / 2
    for (y in 0 until n) {
      for (x in 0 until n) {
        val d = kotlin.math.abs(x - m) + kotlin.math.abs(y - m)
        val color = when {
          d == 8 || d == 7 -> outer
          d == 5 -> inner
          d == 3 -> outer.copy(alpha = 0.55f)
          d <= 1 -> inner
          else -> null
        }
        if (color != null) drawRect(color, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
      }
    }
  }
}

/** Green for text and signs: in the light theme the darker green (contrast 5.4:1 on white), in the dark theme the light theme green. */
@Composable
fun tekiliTextGreen(): Color = if (androidx.compose.material.MaterialTheme.colors.isLight) TekiliGreenDeep else androidx.compose.material.MaterialTheme.colors.primary

/** Explanatory text: darker than the usual grey so it stays readable on paper white. */
@Composable
fun tekiliTextSoft(): Color = androidx.compose.material.MaterialTheme.colors.onBackground.copy(alpha = 0.72f)
