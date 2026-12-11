package chat.simplex.common.views.onboarding

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.views.tekiliIntroShowing

private val CIWANTI_LINES = listOf("Me bi ciwantî destpêkir,", "em ê bi ciwantî serbikevin!")
private val CIWANTI_MOTTO = CIWANTI_LINES.joinToString(" ")
private const val CIWANTI_WORD = "ciwantî"
private val AZADI_LINES = listOf("Bi hev re, ji bo her kesî.", "Nermalava azad, bi zimanê me.")
private const val SENDER = "CIWANÊN KOMÛNALÎST"
private const val AZAD_WORD = "azad"

private const val WORD_STEP_MS = 110
private const val WORD_DUR_MS = 520
private const val SHIMMER_DELAY_MS = 600
private const val SHIMMER_DUR_MS = 1700
private const val SHIMMER_RUNS = 2
// second motto: a gold rule grows, then two lines rise in, while the shimmer runs over "ciwantî"
private const val RULE_DELAY_MS = 350
private const val RULE_DUR_MS = 640
private const val LINE_DELAY_MS = 380
private const val LINE_DUR_MS = 620

private val Gold = Color(0xFFF5B301)
private val GoldLight = Color(0xFFFFE08A)

/**
 * Têkilî, desktop setup: the left panel carries the motto "Me bi ciwantî destpêkir, em ê bi ciwantî serbikevin!".
 * The words rise in one after another; the word "ciwantî" is gold, and a light sweeps across it twice, then it rests.
 * Under it the sender "Ciwanên Komûnalîst"; then, after a gold rule, "Bi hev re, ji bo her kesî. / Nermalava azad, bi zimanê me." rises in, "azad" in gold.
 * The panel stays the same through all setup steps, so the motion plays only once. It starts when the intro has gone.
 * Only alpha, translation and a gradient offset are animated (no relayout).
 */
@Composable
fun TekiliCiwantiPanel(modifier: Modifier = Modifier) {
  val lines = remember { CIWANTI_LINES.map { it.split(" ") } }
  val words = remember { lines.flatten() }
  val time = remember { Animatable(0f) }
  val introShowing by tekiliIntroShowing
  val revealEnd = (words.size - 1) * WORD_STEP_MS + WORD_DUR_MS
  val senderAt = revealEnd + 120
  val ruleAt = senderAt + RULE_DELAY_MS
  val linesAt = ruleAt + LINE_DELAY_MS
  val total = maxOf(revealEnd + SHIMMER_DELAY_MS + SHIMMER_RUNS * SHIMMER_DUR_MS, linesAt + AZADI_LINES.size * LINE_DELAY_MS + LINE_DUR_MS)
  LaunchedEffect(introShowing) {
    if (!introShowing && time.value == 0f) {
      time.animateTo(total.toFloat(), tween(total, easing = LinearEasing))
    }
  }
  val ease = remember { CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f) }

  Box(
    modifier
      .clip(RoundedCornerShape(28.dp))
      .background(Brush.verticalGradient(listOf(Color(0xFF12A86F), Color(0xFF0A5C46), Color(0xFF07382C))))
      .drawBehind {
        // soft gold glow behind the words, grows in with the reveal
        val g = (time.value / revealEnd).coerceIn(0f, 1f)
        drawCircle(
          Brush.radialGradient(
            listOf(Gold.copy(alpha = 0.20f * g), Color.Transparent),
            center = Offset(size.width / 2, size.height * 0.48f),
            radius = size.minDimension * 0.62f
          ),
          radius = size.minDimension * 0.62f,
          center = Offset(size.width / 2, size.height * 0.48f)
        )
      }
      .clearAndSetSemantics { contentDescription = CIWANTI_MOTTO + " Ciwanên Komûnalîst. " + AZADI_LINES.joinToString(" ") }
      .padding(horizontal = 34.dp, vertical = 40.dp),
    contentAlignment = Alignment.Center
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Text(
        "TÊKILÎ",
        color = Gold,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 3.sp,
        modifier = Modifier.graphicsLayer { alpha = ease.transform((time.value / WORD_DUR_MS).coerceIn(0f, 1f)) }
      )
      Spacer(Modifier.height(22.dp))
      // two fixed lines; each line may still wrap on a very narrow window
      var index = 0
      lines.forEach { lineWords ->
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
          verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
          lineWords.forEach { word ->
            val start = index++ * WORD_STEP_MS
            val wordMod = Modifier.graphicsLayer {
              val p = ease.transform(((time.value - start) / WORD_DUR_MS).coerceIn(0f, 1f))
              alpha = p
              translationY = (1f - p) * 16.dp.toPx()
            }
            if (word.startsWith(CIWANTI_WORD)) {
              val rest = word.removePrefix(CIWANTI_WORD)
              Row(wordMod) {
                ShimmerWord(CIWANTI_WORD, time, revealEnd + SHIMMER_DELAY_MS)
                if (rest.isNotEmpty()) Text(rest, style = mottoStyle(Color.White))
              }
            } else {
              Text(word, style = mottoStyle(Color.White), modifier = wordMod)
            }
          }
        }
      }
      Spacer(Modifier.height(14.dp))
      Text(
        SENDER,
        color = GoldLight,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.6.sp,
        modifier = Modifier.graphicsLayer {
          val p = ease.transform(((time.value - senderAt) / LINE_DUR_MS).coerceIn(0f, 1f))
          alpha = p
          translationY = (1f - p) * 8.dp.toPx()
        }
      )
      Spacer(Modifier.height(26.dp))
      Box(
        Modifier
          .size(width = 120.dp, height = 2.dp)
          .graphicsLayer {
            val p = ease.transform(((time.value - ruleAt) / RULE_DUR_MS).coerceIn(0f, 1f))
            alpha = p
            scaleX = p
          }
          .background(Brush.horizontalGradient(listOf(Color.Transparent, Gold, Color.Transparent)))
      )
      Spacer(Modifier.height(20.dp))
      AZADI_LINES.forEachIndexed { i, line ->
        val start = linesAt + i * LINE_DELAY_MS
        val lineMod = Modifier.graphicsLayer {
          val p = ease.transform(((time.value - start) / LINE_DUR_MS).coerceIn(0f, 1f))
          alpha = p
          translationY = (1f - p) * 12.dp.toPx()
        }
        val parts = line.split(AZAD_WORD)
        val text = buildAnnotatedString {
          parts.forEachIndexed { k, part ->
            append(part)
            if (k < parts.size - 1) withStyle(SpanStyle(color = Gold)) { append(AZAD_WORD) }
          }
        }
        Text(text, style = azadiStyle(), textAlign = TextAlign.Center, modifier = lineMod)
      }
    }
  }
}

@Composable
private fun mottoStyle(color: Color) = LocalTextStyle.current.merge(
  color = color,
  fontSize = 31.sp,
  lineHeight = 38.sp,
  fontWeight = FontWeight.ExtraBold,
  letterSpacing = (-0.3).sp
)

@Composable
private fun azadiStyle() = LocalTextStyle.current.merge(
  color = Color.White.copy(alpha = 0.92f),
  fontSize = 20.sp,
  lineHeight = 27.sp,
  fontWeight = FontWeight.SemiBold,
  letterSpacing = 0.2.sp
)

/** Gold word; a narrow bright band sweeps across it [SHIMMER_RUNS] times starting at [shimmerAt] ms, then it stays plain gold. */
@Composable
private fun ShimmerWord(text: String, time: Animatable<Float, AnimationVector1D>, shimmerAt: Int) {
  var width by remember { mutableStateOf(0f) }
  val t = time.value - shimmerAt
  val run = (t / SHIMMER_DUR_MS)
  val active = t > 0 && run < SHIMMER_RUNS && width > 0f
  val brush = if (active) {
    val frac = run - run.toInt()
    val band = width * 0.45f
    val x = -band + frac * (width + 2 * band)
    Brush.linearGradient(
      listOf(Gold, GoldLight, Color.White, GoldLight, Gold),
      start = Offset(x - band, 0f),
      end = Offset(x + band, 0f),
      tileMode = TileMode.Clamp
    )
  } else null
  Text(
    text,
    style = if (brush != null) mottoStyle(Gold).copy(brush = brush) else mottoStyle(Gold),
    onTextLayout = { width = it.size.width.toFloat() }
  )
}
