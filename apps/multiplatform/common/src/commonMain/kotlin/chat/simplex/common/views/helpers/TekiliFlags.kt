package chat.simplex.common.views.helpers

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.em
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Têkilî: two Kurdish flags as emoji.
 *
 * The Kurdistan flag is the valid Unicode subdivision flag IQ-KR (black flag and tag characters),
 * the tricolour has no code and is sent as three coloured squares. Other apps show a black flag
 * or the squares, Têkilî draws the real flags. The text stays unchanged: in text the sequence is
 * kept with a transparent colour and the flag is drawn over its place, so that offsets for links
 * and selection stay correct (an inline placeholder would shift them on desktop).
 */
const val KURDISTAN_FLAG = "\uD83C\uDFF4\uDB40\uDC69\uDB40\uDC71\uDB40\uDC6B\uDB40\uDC72\uDB40\uDC7F"
const val KURDISH_TRICOLOR = "\uD83D\uDFE8\uD83D\uDFE5\uD83D\uDFE9"

const val TEKILI_FLAG_RATIO = 1.5f

private val FlagRed = Color(0xFFED2024)
private val FlagWhite = Color(0xFFFFFFFF)
private val FlagGreen = Color(0xFF278E43)
private val SunGold = Color(0xFFFEBD11)
private val TricolorYellow = Color(0xFFFCE300)
private val TricolorRed = Color(0xFFE31E24)
private val TricolorGreen = Color(0xFF1BA049)
private val FlagEdge = Color(0x24000000)

private const val SUN_RAYS = 21

enum class TekiliFlagKind(val sequence: String, val stripes: List<Color>) {
  Kurdistan(KURDISTAN_FLAG, listOf(FlagRed, FlagWhite, FlagGreen)),
  Tricolor(KURDISH_TRICOLOR, listOf(TricolorYellow, TricolorRed, TricolorGreen));

  val codePoints: Int = sequence.codePointCount(0, sequence.length)
}

data class TekiliFlagRange(val range: IntRange, val kind: TekiliFlagKind)

fun tekiliFlagKind(emoji: String): TekiliFlagKind? = TekiliFlagKind.entries.firstOrNull { it.sequence == emoji }

fun findTekiliFlags(s: CharSequence): List<TekiliFlagRange> {
  val found = mutableListOf<TekiliFlagRange>()
  for (kind in TekiliFlagKind.entries) {
    var i = s.indexOf(kind.sequence)
    while (i >= 0) {
      found += TekiliFlagRange(i until i + kind.sequence.length, kind)
      i = s.indexOf(kind.sequence, i + kind.sequence.length)
    }
  }
  return found.sortedBy { it.range.first }
}

/** Code points of [s], each Têkilî flag counted as one emoji. */
fun tekiliEmojiCount(s: String): Long =
  s.codePoints().count() - findTekiliFlags(s).sumOf { it.kind.codePoints - 1 }

// the sequence keeps its place in the text, invisible; the tricolour is three glyphs wide, smaller font makes it one flag wide
private fun tekiliFlagStyle(kind: TekiliFlagKind): SpanStyle = when (kind) {
  TekiliFlagKind.Kurdistan -> SpanStyle(color = Color.Transparent)
  TekiliFlagKind.Tricolor -> SpanStyle(color = Color.Transparent, fontSize = 0.34.em)
}

/** Appends [text] and adds the ranges of Têkilî flags in it, in the offsets of this builder, to [flags]. */
fun AnnotatedString.Builder.appendWithTekiliFlags(text: String, flags: MutableList<TekiliFlagRange>) {
  var pos = 0
  for (f in findTekiliFlags(text)) {
    append(text.substring(pos, f.range.first))
    val start = length
    withStyle(tekiliFlagStyle(f.kind)) { append(f.kind.sequence) }
    flags += TekiliFlagRange(start until length, f.kind)
    pos = f.range.last + 1
  }
  append(text.substring(pos))
}

fun Modifier.tekiliFlags(flags: List<TekiliFlagRange>, layout: State<TextLayoutResult?>): Modifier =
  if (flags.isEmpty()) this else drawWithContent {
    drawContent()
    drawTekiliFlags(flags, layout.value)
  }

fun DrawScope.drawTekiliFlags(flags: List<TekiliFlagRange>, layout: TextLayoutResult?) {
  if (layout == null) return
  val textLength = layout.layoutInput.text.length
  for (f in flags) {
    if (f.range.last >= textLength) continue
    val line = layout.getLineForOffset(f.range.first)
    // after an ellipsis or beyond the last shown line
    val lineEnd = layout.getLineEnd(line, visibleEnd = layout.isLineEllipsized(line))
    // the squares of a tricolour can wrap, then the flag is drawn on the first line
    val end = minOf(f.range.last + 1, lineEnd)
    if (end <= f.range.first) continue
    val bounds = layout.getPathForRange(f.range.first, end).getBounds()
    if (bounds.width < 1f || bounds.top >= size.height) continue
    val width = minOf(bounds.width * 0.92f, bounds.height * 0.75f * TEKILI_FLAG_RATIO)
    val height = width / TEKILI_FLAG_RATIO
    drawTekiliFlag(f.kind, Offset(bounds.center.x - width / 2, bounds.center.y - height / 2), Size(width, height))
  }
}

/** Draws the flag in 3:2, centred in the given area. */
fun DrawScope.drawTekiliFlag(kind: TekiliFlagKind, topLeft: Offset, area: Size) {
  val width = minOf(area.width, area.height * TEKILI_FLAG_RATIO)
  val height = width / TEKILI_FLAG_RATIO
  if (width <= 0f) return
  val rect = Rect(Offset(topLeft.x + (area.width - width) / 2, topLeft.y + (area.height - height) / 2), Size(width, height))
  val outline = Path().apply { addRoundRect(RoundRect(rect, CornerRadius(height * 0.08f))) }
  clipPath(outline) {
    val stripe = height / 3
    kind.stripes.forEachIndexed { i, color ->
      // overlapping by half a pixel, so that no seam shows between the stripes
      drawRect(color, Offset(rect.left, rect.top + stripe * i), Size(width, if (i < 2) stripe + 0.5f else stripe))
    }
    if (kind == TekiliFlagKind.Kurdistan) {
      drawTekiliSun(rect.center, height * 0.17f)
    }
  }
  drawPath(outline, FlagEdge, style = Stroke(width = 1f))
}

/** The sun of the Kurdistan flag: a disc with 21 pointed rays, one pointing up. */
fun DrawScope.drawTekiliSun(center: Offset, radius: Float, color: Color = SunGold) {
  val inner = radius * 0.6f
  val rays = Path()
  for (i in 0 until SUN_RAYS * 2) {
    val r = if (i % 2 == 0) radius else inner
    val angle = -PI / 2 + i * PI / SUN_RAYS
    val x = center.x + r * cos(angle).toFloat()
    val y = center.y + r * sin(angle).toFloat()
    if (i == 0) rays.moveTo(x, y) else rays.lineTo(x, y)
  }
  rays.close()
  drawPath(rays, color)
  drawCircle(color, radius * 0.58f, center)
}

@Composable
fun TekiliFlag(kind: TekiliFlagKind, modifier: Modifier = Modifier) {
  Canvas(modifier.aspectRatio(TEKILI_FLAG_RATIO)) {
    drawTekiliFlag(kind, Offset.Zero, size)
  }
}

@Composable
fun TekiliSun(modifier: Modifier = Modifier) {
  Canvas(modifier.aspectRatio(1f)) {
    drawTekiliSun(center, size.minDimension / 2)
  }
}

/** Text with Têkilî flags drawn in place of their sequences, plain [Text] otherwise. */
@Composable
fun TextWithTekiliFlags(text: String, style: TextStyle, modifier: Modifier = Modifier) {
  val (annotated, flags) = remember(text) {
    val flags = mutableListOf<TekiliFlagRange>()
    buildAnnotatedString { appendWithTekiliFlags(text, flags) } to flags
  }
  if (flags.isEmpty()) {
    Text(text, modifier, style = style)
  } else {
    val layout = remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(annotated, modifier.tekiliFlags(flags, layout), style = style, onTextLayout = { layout.value = it })
  }
}
