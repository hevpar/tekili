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
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.platform.TekiliTor
import chat.simplex.common.platform.TorState
import chat.simplex.common.views.onboarding.TekiliCiwantiPanel
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.delay

/**
 * Têkilî intro: appears at start AFTER the app lock (MainScreen shows it only once the lock is released) and lies above everything
 * while the app loads in the background.
 * It shows the Têkilî card (the logo rises like a sun, then "Nermalava azad, bi zimanê me.", GitHub, Onion, F-Droid and
 * "Ji aliyên ciwanên komûnalîst hatiye pêşxistin"), at least [INTRO_MIN_VISIBLE_MS] so the text can be read even when Tor
 * connects fast. A tap skips that wait. At the bottom a thin line fills with the Tor bootstrap (gold, green once connected).
 * The card waits for Tor, but at most [INTRO_MAX_WAIT_MS] from its start; then the chat list follows, which shows the
 * connection state itself (and leads to the bridge settings where Tor is blocked). On a Tor error "Dîsa jî veke"
 * appears at once. Têkilî itself stays fail-closed (no connection without Tor).
 * The start time lives outside the screen, on a clock that does not jump, so a recreated activity does not start the
 * wait again.
 */
private const val INTRO_MIN_VISIBLE_MS = 3500L
private const val INTRO_MAX_WAIT_MS = 20_000L

/** Start of the intro now on screen (monotonic, ms), kept across a recreated activity; null when no intro runs. */
object TekiliIntroClock {
  private var startedAt: Long? = null
  // after this long without an intro on screen a new one starts from zero
  private const val STALE_MS = 5L * 60 * 1000

  private fun now(): Long = System.nanoTime() / 1_000_000

  @Synchronized
  fun start(): Long {
    val t = now()
    val s = startedAt
    if (s != null && t - s in 0..STALE_MS) return s
    startedAt = t
    return t
  }

  fun elapsed(start: Long): Long = now() - start

  @Synchronized
  fun finished() { startedAt = null }

  /** Should the card still wait? Pure, for the tests. */
  fun keepWaiting(elapsedMs: Long, skipped: Boolean, torConnected: Boolean, waitForTor: Boolean): Boolean =
    (!skipped && elapsedMs < INTRO_MIN_VISIBLE_MS) ||
        (!torConnected && waitForTor && elapsedMs < INTRO_MAX_WAIT_MS)
}

/** True while the intro lies above the app; the first screen waits for it before its own motion starts. */
val tekiliIntroShowing = mutableStateOf(false)

@Composable
fun TekiliIntro(visible: MutableState<Boolean>, waitForTor: () -> Boolean = { true }) {
  var phase by remember { mutableStateOf(0) } // 0 start, 1 card, 3 Tor line, 4 fade out
  var skipped by remember { mutableStateOf(false) }
  var showOpenAnyway by remember { mutableStateOf(false) }
  val torStatus by TekiliTor.status.collectAsState()
  DisposableEffect(Unit) {
    tekiliIntroShowing.value = true
    onDispose { tekiliIntroShowing.value = false }
  }

  val lineAlpha by animateFloatAsState(if (phase >= 3) 1f else 0f, tween(300), label = "introLineAlpha")
  val exit by animateFloatAsState(
    targetValue = if (phase >= 4) 0f else 1f,
    animationSpec = tween(durationMillis = 420, easing = FastOutLinearInEasing), label = "introExit",
    finishedListener = { if (it == 0f) { TekiliIntroClock.finished(); visible.value = false } }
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
    val shownAt = TekiliIntroClock.start()
    delay(40); phase = 1
    delay(700); phase = 3
    // the card stays long enough to be read, also with "remove animations"; a tap skips this wait.
    // Then it waits for Tor (unless the chat was stopped on purpose or the database needs input), at most INTRO_MAX_WAIT_MS.
    while (TekiliIntroClock.keepWaiting(TekiliIntroClock.elapsed(shownAt), skipped, TekiliTor.isConnected, waitForTor())) delay(50)
    phase = 4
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
      .pointerInput(Unit) {
        awaitPointerEventScope {
          while (true) {
            val changes = awaitPointerEvent().changes
            if (changes.any { it.changedToUpIgnoreConsumed() }) skipped = true
            changes.forEach { it.consume() }
          }
        }
      },
    contentAlignment = Alignment.Center
  ) {
    TekiliCiwantiPanel(Modifier.fillMaxSize().padding(bottom = 96.dp), inIntro = true)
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
