package chat.simplex.common.views

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.platform.TekiliTor
import chat.simplex.common.platform.TorState
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.delay

/**
 * Têkilî intro: appears at start AFTER the app lock (MainScreen shows it only once the lock is released) and lies above everything
 * while the app loads in the background.
 * Sequence: logo bounces in → "Silav" slides up and stays fully visible for at least 2 s → motto → at the bottom
 * a thin line fills with the Tor bootstrap (gold, green once connected). The app only opens when Tor is connected.
 * Emergency exit: after [OPEN_ANYWAY_AFTER_MS] or on a Tor error "Dîsa jî veke" appears; otherwise, in countries where
 * Tor is blocked, one would never reach the bridge settings. Têkilî itself stays fail-closed (no connection without Tor).
 * Only opacity/scale/translation are animated (no blur, no relayout), smooth even on old phones.
 */
private const val SILAV_MIN_VISIBLE_MS = 2000L

private const val SLOGAN_LINE_1 = "JI ALIYÊ CIWANÊN KOMÛNALÎST VE"
private const val SLOGAN_LINE_2 = "BI HEV RE, JI BO HER KESÎ"

/**
 * The motto of the intro: first line rises in, a thin gold rule grows from the centre, then the second line follows.
 * Read by screen readers as one sentence.
 */
@Composable
private fun IntroSlogan(show: Boolean) {
  val first by animateFloatAsState(if (show) 1f else 0f, tween(520, easing = LinearOutSlowInEasing), label = "sloganFirst")
  val rule by animateFloatAsState(if (show) 1f else 0f, tween(640, delayMillis = 260, easing = FastOutSlowInEasing), label = "sloganRule")
  val second by animateFloatAsState(if (show) 1f else 0f, tween(520, delayMillis = 520, easing = LinearOutSlowInEasing), label = "sloganSecond")
  val description = stringResource(MR.strings.tekili_intro_quote)
  // both lines share one size, which shrinks until the longer line fits on one row (narrow phones)
  var size by remember { mutableStateOf(17f) }
  val shrink = { if (size > 11f) size -= 0.5f }
  Column(
    Modifier.padding(horizontal = 28.dp).clearAndSetSemantics { contentDescription = description },
    horizontalAlignment = Alignment.CenterHorizontally
  ) {
    SloganLine(SLOGAN_LINE_1, first, size, shrink)
    Spacer(Modifier.height(10.dp))
    Box(
      Modifier
        .width(132.dp)
        .height(2.dp)
        .graphicsLayer { scaleX = rule; alpha = rule }
        .clip(CircleShape)
        .background(Brush.horizontalGradient(listOf(Color(0x00F5B301), Color(0xFFF5B301), Color(0x00F5B301))))
    )
    Spacer(Modifier.height(10.dp))
    SloganLine(SLOGAN_LINE_2, second, size, shrink)
  }
}

@Composable
private fun SloganLine(text: String, p: Float, size: Float, onOverflow: () -> Unit) {
  Text(
    text,
    color = Color.White,
    fontSize = size.sp,
    fontWeight = FontWeight.Bold,
    letterSpacing = (size * 0.13f).sp,
    textAlign = TextAlign.Center,
    maxLines = 1,
    softWrap = false,
    onTextLayout = { if (it.didOverflowWidth) onOverflow() },
    modifier = Modifier.graphicsLayer {
      alpha = p
      translationY = (1f - p) * 10.dp.toPx()
    }
  )
}

/** True while the intro lies above the app; the first screen waits for it before its own motion starts. */
val tekiliIntroShowing = mutableStateOf(false)
private const val OPEN_ANYWAY_AFTER_MS = 30_000L

@Composable
fun TekiliIntro(visible: MutableState<Boolean>, waitForTor: () -> Boolean = { true }) {
  var phase by remember { mutableStateOf(0) } // 0 start, 1 logo, 2 greeting, 3 motto, 4 fade out
  var showOpenAnyway by remember { mutableStateOf(false) }
  val torStatus by TekiliTor.status.collectAsState()
  DisposableEffect(Unit) {
    tekiliIntroShowing.value = true
    onDispose { tekiliIntroShowing.value = false }
  }

  val logoScale by animateFloatAsState(
    targetValue = if (phase >= 1) 1f else 0.72f,
    animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow), label = "introLogoScale"
  )
  val logoAlpha by animateFloatAsState(if (phase >= 1) 1f else 0f, tween(420, easing = LinearOutSlowInEasing), label = "introLogoAlpha")
  val greetAlpha by animateFloatAsState(if (phase >= 2) 1f else 0f, tween(380, easing = LinearOutSlowInEasing), label = "introGreetAlpha")
  val greetOffset by animateFloatAsState(if (phase >= 2) 0f else 18f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessLow), label = "introGreetOffset")
  val lineAlpha by animateFloatAsState(if (phase >= 3) 1f else 0f, tween(300), label = "introLineAlpha")
  val exit by animateFloatAsState(
    targetValue = if (phase >= 4) 0f else 1f,
    animationSpec = tween(durationMillis = 420, easing = FastOutLinearInEasing), label = "introExit",
    finishedListener = { if (it == 0f) visible.value = false }
  )
  val torLine by animateFloatAsState(
    targetValue = when (torStatus.state) {
      TorState.CONNECTED -> 1f
      TorState.STARTING -> (0.08f + 0.9f * torStatus.progress / 100f)
      else -> 0.08f
    },
    animationSpec = tween(500, easing = FastOutSlowInEasing), label = "introTorLine"
  )
  val lineColor = if (torStatus.state == TorState.CONNECTED) Color(0xFF7CF2B8) else Color(0xFFF5B301)

  LaunchedEffect(Unit) {
    delay(40); phase = 1
    delay(260); phase = 2 // "Silav" fades in within 380 ms
    delay(380)
    val silavFullyVisibleAt = System.currentTimeMillis()
    delay(120); phase = 3
    // show "Silav" fully for at least 2 s
    delay((SILAV_MIN_VISIBLE_MS - (System.currentTimeMillis() - silavFullyVisibleAt)).coerceAtLeast(0))
    // Only open when Tor is connected (unless the chat was stopped on purpose or the database needs input)
    while (!TekiliTor.isConnected && waitForTor()) delay(100)
    phase = 4
  }
  LaunchedEffect(Unit) {
    delay(OPEN_ANYWAY_AFTER_MS)
    showOpenAnyway = true
  }
  LaunchedEffect(torStatus.state, phase) {
    if (torStatus.state == TorState.ERROR && phase == 3) showOpenAnyway = true
  }

  Box(
    Modifier
      .fillMaxSize()
      .alpha(exit)
      .background(Brush.verticalGradient(listOf(Color(0xFF12A86F), Color(0xFF0A5C46), Color(0xFF07382C))))
      // do not pass touches through to the (invisible) app underneath
      .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } },
    contentAlignment = Alignment.Center
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Image(
        painter = painterResource(MR.images.logo_light),
        contentDescription = stringResource(MR.strings.app_name),
        contentScale = ContentScale.FillWidth,
        modifier = Modifier
          .width(200.dp)
          .scale(logoScale)
          .alpha(logoAlpha)
      )
      Spacer(Modifier.height(26.dp))
      Text(
        "Silav",
        color = Color.White.copy(alpha = greetAlpha),
        fontSize = 44.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.offset(y = greetOffset.dp)
      )
      Spacer(Modifier.height(14.dp))
      // Motto (always in Kurmanji), two lines with a gold rule growing between them
      IntroSlogan(phase >= 3)
      Spacer(Modifier.height(14.dp))
      Text(
        stringResource(MR.strings.tekili_intro_tagline),
        color = Color(0xFFF5B301).copy(alpha = 0.9f * lineAlpha),
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium
      )
    }
    // Tor line at the bottom: fills with the bootstrap, turns green when connected
    Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp).alpha(lineAlpha), horizontalAlignment = Alignment.CenterHorizontally) {
      Box(Modifier.width(160.dp).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f))) {
        Box(Modifier.fillMaxWidth(torLine).fillMaxHeight().clip(CircleShape).background(lineColor))
      }
      Spacer(Modifier.height(8.dp))
      val torText = when {
        torStatus.state == TorState.CONNECTED -> stringResource(MR.strings.tor_status_connected)
        torStatus.state == TorState.ERROR -> stringResource(MR.strings.tor_status_error)
        torStatus.state == TorState.STARTING && phase >= 3 -> String.format(stringResource(MR.strings.tor_status_starting), "${torStatus.progress} %")
        else -> "Tor"
      }
      Text(torText, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
      if (showOpenAnyway && phase == 3) {
        Spacer(Modifier.height(14.dp))
        Text(
          stringResource(MR.strings.tekili_intro_open_anyway),
          color = Color.White,
          fontSize = 15.sp,
          fontWeight = FontWeight.SemiBold,
          modifier = Modifier
            .clip(RoundedCornerShape(22.dp))
            .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
            .clickable { phase = 4 }
            .padding(horizontal = 22.dp, vertical = 11.dp)
        )
      }
    }
  }
}
