package chat.simplex.common.views.onboarding

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.platform.tekiliReduceMotion
import chat.simplex.common.views.tekiliIntroShowing
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import kotlinx.coroutines.launch

private const val AZADI_LINE = "Nermalava azad, bi zimanê me."
private const val CREDIT_LINE = "Ji aliyên ciwanên komûnalîst hatiye pêşxistin"
private const val AZAD_WORD = "azad"

// the Têkilî logo rises like a sun: from below, slowly, growing a little, while the glow behind it opens
private const val MARK_DELAY_MS = 150
private const val MARK_DUR_MS = 1400
// then a light sweeps across the logo twice and it rests
private const val SHIMMER_DELAY_MS = 250
private const val SHIMMER_DUR_MS = 1700
private const val SHIMMER_RUNS = 2
// motto, gold rule, credit line and the small Hevpar wordmark follow
private const val MOTTO_DELAY_MS = 120
private const val RULE_DELAY_MS = 420
private const val RULE_DUR_MS = 640
private const val LINE_DELAY_MS = 380
private const val LINE_DUR_MS = 620
private const val PLACE_STEP_MS = 160
// on the start screen the whole motion runs in this share of its time, so the text stands after about 2.7 s
private const val INTRO_SPEED = 0.62f

// where Têkilî lives: source code, its onion site, its F-Droid repository
private val PLACES = listOf(
  MR.images.zeichen_github to "GitHub",
  MR.images.zeichen_onion to "Onion",
  MR.images.zeichen_fdroid to "F-Droid"
)

/** The motion plays once per process: after a language change, in a later setup step or on another screen the card stands at once. */
private var cardPlayed = false

private val Gold = Color(0xFFF5B301)
private val GoldLight = Color(0xFFFFE08A)

/**
 * Têkilî, desktop setup: the left panel carries the Têkilî logo, large.
 * It rises slowly like a sun while a soft gold glow opens behind it; then a light sweeps across it twice and it rests.
 * Under it "Nermalava azad, bi zimanê me." ("azad" in gold), the three places Têkilî lives (GitHub, onion site, F-Droid), a gold rule, the line "Ji aliyên ciwanên komûnalîst
 * hatiye pêşxistin" and, small, the Hevpar wordmark as the maker.
 * The panel stays the same through all setup steps, so the motion plays only once and everything then stays readable.
 * It starts when the intro has gone. Only alpha, scale, translation and a gradient offset are animated (no relayout).
 * A tap jumps to the end, with "remove animations" on the phone the end state shows at once. When the card gets less height
 * than its content needs (phone in portrait, small screens), the content is scaled down as a whole instead of being cut off.
 */
@Composable
fun TekiliCiwantiPanel(modifier: Modifier = Modifier, compact: Boolean = false, inIntro: Boolean = false) {
  // inIntro: the card fills the start screen; the motion starts at once and runs faster, the intro paints the background
  // compact: as a picture above other content (setup and info screens), with half the gaps
  val gap = if (compact) 0.5f else 1f
  val introShowing by tekiliIntroShowing
  val markAt = MARK_DELAY_MS
  val markEnd = markAt + MARK_DUR_MS
  val shimmerAt = markEnd + SHIMMER_DELAY_MS
  val mottoAt = markEnd + MOTTO_DELAY_MS
  val placesAt = mottoAt + RULE_DELAY_MS
  val ruleAt = placesAt + PLACES.size * PLACE_STEP_MS + RULE_DELAY_MS
  val creditAt = ruleAt + LINE_DELAY_MS
  val makerAt = creditAt + LINE_DELAY_MS
  val total = maxOf(shimmerAt + SHIMMER_RUNS * SHIMMER_DUR_MS, makerAt + LINE_DUR_MS)
  val time = remember { Animatable(if (cardPlayed || tekiliReduceMotion()) total.toFloat() else 0f) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(introShowing) {
    if ((inIntro || !introShowing) && time.value == 0f) {
      cardPlayed = true
      time.animateTo(total.toFloat(), tween(if (inIntro) (total * INTRO_SPEED).toInt() else total, easing = LinearEasing))
    }
  }
  val ease = remember { CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f) }
  val sunrise = remember { CubicBezierEasing(0.16f, 0.84f, 0.3f, 1f) }
  fun Modifier.riseIn(at: Int, dy: Float) = graphicsLayer {
    val p = ease.transform(((time.value - at) / LINE_DUR_MS).coerceIn(0f, 1f))
    alpha = p
    translationY = (1f - p) * dy.dp.toPx()
  }

  Box(
    modifier
      .then(
        if (inIntro) Modifier
        else Modifier.clip(RoundedCornerShape(28.dp)).background(Brush.verticalGradient(listOf(Color(0xFF12A86F), Color(0xFF0A5C46), Color(0xFF07382C))))
      )
      .drawBehind {
        // soft gold glow behind the logo, opens with the sunrise
        val g = sunrise.transform(((time.value - markAt) / MARK_DUR_MS).coerceIn(0f, 1f))
        val center = Offset(size.width / 2, size.height * 0.40f)
        val radius = size.minDimension * (0.40f + 0.24f * g)
        drawCircle(
          Brush.radialGradient(listOf(Gold.copy(alpha = 0.24f * g), Color.Transparent), center = center, radius = radius),
          radius = radius,
          center = center
        )
      }
      .clearAndSetSemantics { contentDescription = "Têkilî. $AZADI_LINE GitHub, Onion, F-Droid. $CREDIT_LINE. Hevpar" }
      .pointerInput(Unit) { detectTapGestures { if (time.value < total) scope.launch { time.snapTo(total.toFloat()) } } }
      .padding(horizontal = if (compact) 20.dp else 34.dp, vertical = if (compact) 18.dp else 40.dp),
    contentAlignment = Alignment.Center
  ) {
    FitHeight {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      RisingMark(time, markAt, shimmerAt, sunrise, if (compact) 200.dp else 250.dp)
      Spacer(Modifier.height(30.dp * gap))
      val parts = AZADI_LINE.split(AZAD_WORD)
      val motto = buildAnnotatedString {
        parts.forEachIndexed { k, part ->
          append(part)
          if (k < parts.size - 1) withStyle(SpanStyle(color = Gold)) { append(AZAD_WORD) }
        }
      }
      Text(
        motto,
        style = LocalTextStyle.current.merge(
          color = Color.White,
          fontSize = 22.sp,
          lineHeight = 29.sp,
          fontWeight = FontWeight.Bold,
          letterSpacing = 0.1.sp
        ),
        textAlign = TextAlign.Center,
        modifier = Modifier.riseIn(mottoAt, 12f)
      )
      Spacer(Modifier.height(28.dp * gap))
      Row(horizontalArrangement = Arrangement.spacedBy(30.dp)) {
        PLACES.forEachIndexed { i, (icon, name) ->
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.riseIn(placesAt + i * PLACE_STEP_MS, 10f)
          ) {
            Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(30.dp))
            Spacer(Modifier.height(7.dp))
            Text(name, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
          }
        }
      }
      Spacer(Modifier.height(28.dp * gap))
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
      Spacer(Modifier.height(22.dp * gap))
      Text(
        CREDIT_LINE,
        style = LocalTextStyle.current.merge(
          color = GoldLight,
          fontSize = 15.sp,
          lineHeight = 21.sp,
          fontWeight = FontWeight.SemiBold,
          letterSpacing = 0.3.sp
        ),
        textAlign = TextAlign.Center,
        modifier = Modifier.riseIn(creditAt, 8f)
      )
      Spacer(Modifier.height(18.dp * gap))
      // the card is always dark green, so the wordmark for dark grounds (cream and gold); small, never larger than the Têkilî logo
      val maker = painterResource(hevparWortmarke(onDarkGround = true))
      Image(
        maker,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier.height(if (compact) 44.dp else 52.dp).aspectRatio(maker.intrinsicSize.width / maker.intrinsicSize.height).riseIn(makerAt, 8f)
      )
    }
    }
  }
}

/**
 * Lays out its content at its natural size; if that is more than the space given, the content is scaled down around its
 * centre. A narrow card (small desktop window, left pane) lays the content out at least [minLayoutWidth] wide and scales it
 * down as a whole, so that lines and the row of signs never break into single letters.
 */
@Composable
private fun FitHeight(minLayoutWidth: androidx.compose.ui.unit.Dp = 300.dp, content: @Composable () -> Unit) {
  Layout(content) { measurables, constraints ->
    val layoutMaxW = if (constraints.hasBoundedWidth) maxOf(constraints.maxWidth, minLayoutWidth.roundToPx()) else Constraints.Infinity
    val p = measurables.first().measure(Constraints(minWidth = 0, maxWidth = layoutMaxW, minHeight = 0, maxHeight = Constraints.Infinity))
    val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else p.width
    val maxH = if (constraints.hasBoundedHeight) constraints.maxHeight else p.height
    val sw = if (p.width > maxW && p.width > 0) maxW.toFloat() / p.width else 1f
    val sh = if (p.height > maxH && p.height > 0) maxH.toFloat() / p.height else 1f
    val s = minOf(sw, sh)
    val w = minOf(p.width, maxW).coerceAtLeast(constraints.minWidth)
    val h = minOf(p.height, maxH).coerceAtLeast(constraints.minHeight)
    layout(w, h) {
      p.placeWithLayer((w - p.width) / 2, (h - p.height) / 2) { scaleX = s; scaleY = s }
    }
  }
}

/** The Têkilî logo (light version for the green ground): rises like a sun, then a light sweeps across it [SHIMMER_RUNS] times. */
@Composable
private fun RisingMark(time: Animatable<Float, AnimationVector1D>, markAt: Int, shimmerAt: Int, sunrise: Easing, maxWidth: androidx.compose.ui.unit.Dp) {
  Image(
    painterResource(MR.images.tekili_logo_karte),
    contentDescription = null,
    contentScale = ContentScale.Fit,
    modifier = Modifier
      .widthIn(max = maxWidth)
      .fillMaxWidth()
      .aspectRatio(482f / 177f)
      .graphicsLayer {
        val p = sunrise.transform(((time.value - markAt) / MARK_DUR_MS).coerceIn(0f, 1f))
        alpha = p
        translationY = (1f - p) * 34.dp.toPx()
        scaleX = 0.9f + 0.1f * p
        scaleY = 0.9f + 0.1f * p
        // the sweep is drawn only onto the wordmark's own pixels
        compositingStrategy = CompositingStrategy.Offscreen
      }
      .drawWithContent {
        drawContent()
        val t = time.value - shimmerAt
        val run = t / SHIMMER_DUR_MS
        if (t > 0 && run < SHIMMER_RUNS) {
          val frac = run - run.toInt()
          val band = size.width * 0.28f
          val x = -band + frac * (size.width + 2 * band)
          drawRect(
            Brush.linearGradient(
              listOf(Color.Transparent, GoldLight.copy(alpha = 0.55f), Color.White.copy(alpha = 0.85f), GoldLight.copy(alpha = 0.55f), Color.Transparent),
              start = Offset(x - band, 0f),
              end = Offset(x + band, size.height * 0.35f),
              tileMode = TileMode.Clamp
            ),
            blendMode = BlendMode.SrcAtop
          )
        }
      }
  )
}

/** The Hevpar wordmark: interlinked diamonds above HEVPAR, green and gold for light grounds, cream and gold for dark ones. */
fun hevparWortmarke(onDarkGround: Boolean): dev.icerock.moko.resources.ImageResource =
  if (onDarkGround) MR.images.hevpar_wortmarke_dunkel else MR.images.hevpar_wortmarke_hell

/** Têkilî: the card replaces the pictures of the original setup and info screens (OnboardingImage). */
const val TEKILI_CARD_INSTEAD_OF_PICTURES = true

/**
 * The card as a picture: upright when there is room, otherwise (keyboard open on the profile step) only the logo on the
 * green ground, so that nothing becomes unreadably small. A plain Layout (no subcomposition), because some of these
 * screens measure their content by intrinsic height.
 */
@Composable
fun TekiliCardPicture(modifier: Modifier = Modifier) {
  Layout(
    content = {
      TekiliCiwantiPanel(Modifier.fillMaxSize(), compact = true)
      Box(
        Modifier
          .clip(RoundedCornerShape(20.dp))
          .background(Brush.verticalGradient(listOf(Color(0xFF12A86F), Color(0xFF0A5C46), Color(0xFF07382C))))
          .padding(14.dp),
        contentAlignment = Alignment.Center
      ) {
        Image(painterResource(MR.images.tekili_logo_karte), contentDescription = "Têkilî", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
      }
    },
    modifier = modifier
  ) { measurables, constraints ->
    val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else 360.dp.roundToPx()
    val maxH = if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity
    val small = maxH < 230.dp.roundToPx()
    if (small) {
      val h = maxH.coerceAtLeast(constraints.minHeight)
      val w = (h * 1.4f).toInt().coerceAtMost(maxW)
      val p = measurables[1].measure(Constraints.fixed(w, h))
      layout(maxOf(w, constraints.minWidth), h) { p.place((maxOf(w, constraints.minWidth) - w) / 2, 0) }
    } else {
      // a little wider than on the desktop, so the card leaves room for the texts of the step; its content scales to fit
      var w = maxW.coerceAtMost(480.dp.roundToPx())
      val h = (w / PICTURE_RATIO).toInt().coerceAtMost(420.dp.roundToPx()).coerceAtMost(maxH)
      // when the height is limited, the card may be a little wider than upright, but not a flat strip
      w = minOf(w, (h * 1.2f).toInt())
      val p = measurables[0].measure(Constraints.fixed(w, h))
      val lw = maxOf(w, constraints.minWidth)
      val lh = maxOf(h, constraints.minHeight)
      layout(lw, lh) { p.place((lw - w) / 2, (lh - h) / 2) }
    }
  }
}

private const val PICTURE_RATIO = 0.95f
