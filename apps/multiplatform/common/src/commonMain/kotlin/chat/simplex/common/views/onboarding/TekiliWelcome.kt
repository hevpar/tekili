package chat.simplex.common.views.onboarding

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.model.ChatModel
import chat.simplex.common.model.SharedPreference
import chat.simplex.common.model.User
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.migration.MigrateToDeviceView
import chat.simplex.common.views.usersettings.TorStatusDot
import chat.simplex.common.views.usersettings.torStateText
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import chat.simplex.common.views.tekiliIntroShowing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * Têkilî: first screen ("Deng", voices). Greetings from six places fly in and become one sign, then the motto
 * appears as a message card, below the line, the start button and the languages.
 * All motion runs from one clock and only changes layer properties (alpha, offset, scale) inside graphicsLayer,
 * so nothing is laid out again while it moves. With "remove animations" on the phone the end state shows at once,
 * a tap anywhere skips to it, and after a language change (activity recreated) it is not played again.
 */

private const val G_STEP = 60f
private const val G_DUR = 1300f
private const val MARK_AT = 1000f
private const val MARK_DUR = 500f
private const val CARD_AT = 1450f
private const val CARD_DUR = 450f
private const val TEXT_AT = 1600f
private const val TEXT_DUR = 500f
private const val BOTTOM_AT = 1900f
private const val BOTTOM_DUR = 450f
private const val TOTAL = 2350f

private const val MOTTO_KU = "Me bi ciwantî destpêkir, em ê bi ciwantî serbikevin!"
private const val MOTTO_HIGHLIGHT = "ciwantî"

private class Greeting(val text: String, val place: String, val mine: Boolean, val y: Float)

private val greetings = listOf(
  Greeting("Silav!", "Amed", false, 0.13f),
  Greeting("Rojbaş heval!", "Hewlêr", true, 0.21f),
  Greeting("Tu çawa yî?", "Qamişlo", false, 0.32f),
  Greeting("Ez baş im, tu?", "Mehabad", true, 0.415f),
  Greeting("Em li vir in.", "Parîs", false, 0.525f),
  Greeting("Silav ji Stockholmê!", "Stockholm", true, 0.62f),
)

private class WelcomeColors(
  val bg: Color, val ink: Color, val pattern: Color, val bubble: Color, val bubbleMine: Color,
  val card: Color, val label: Color, val highlight: Color, val pill: Color, val onPill: Color, val chip: Color, val chipText: Color
)

private val lightWelcome = WelcomeColors(
  bg = Color(0xFFF4EFE3), ink = TekiliInk, pattern = TekiliInk.copy(alpha = 0.06f), bubble = Color.White, bubbleMine = Color(0xFFDDF1E6),
  card = Color.White, label = TekiliGreenDeep, highlight = TekiliGreenDeep, pill = TekiliGreenDeep, onPill = Color.White,
  chip = Color(0xFFEDE7D8), chipText = TekiliInk
)

private val darkWelcome = WelcomeColors(
  bg = Color(0xFF0B1A15), ink = Color(0xFFEEF3F0), pattern = Color(0xFFEEF3F0).copy(alpha = 0.09f), bubble = Color(0xFF1B2621), bubbleMine = Color(0xFF17382C),
  card = Color(0xFF15241E), label = Color(0xFF7CF2B8), highlight = TekiliGold, pill = TekiliGreen, onPill = Color(0xFF04140D),
  chip = Color.White.copy(alpha = 0.10f), chipText = Color(0xFFE8EEEA)
)

private val easeIn = CubicBezierEasing(0.3f, 0.7f, 0.2f, 1f)
private val easeMark = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1.25f)
private val easeCard = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

private fun progress(t: Float, start: Float, dur: Float): Float = ((t - start) / dur).coerceIn(0f, 1f)

@Composable
fun TekiliWelcome(chatModel: ChatModel, user: User?, onboardingStage: SharedPreference<OnboardingStage>) {
  val c = if (isInDarkTheme()) darkWelcome else lightWelcome
  val reduceMotion = remember { tekiliReduceMotion() }
  var played by rememberSaveable { mutableStateOf(false) }
  val time = remember { Animatable(if (reduceMotion || played) TOTAL else 0f) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(Unit) {
    try {
      // the intro ("Silav") lies above this screen at start: begin only when it is gone
      snapshotFlow { tekiliIntroShowing.value }.first { !it }
      if (time.value < TOTAL) time.animateTo(TOTAL, tween(TOTAL.toInt(), easing = LinearEasing))
    } finally {
      played = true
    }
  }
  val ready by remember { derivedStateOf { time.value >= BOTTOM_AT } }
  val done by remember { derivedStateOf { time.value >= TOTAL } }
  val density = LocalDensity.current
  var rootPos by remember { mutableStateOf(Offset.Zero) }
  var markCenter by remember { mutableStateOf(Offset.Unspecified) }

  Box(Modifier.fillMaxSize().background(c.bg)) {
    Canvas(Modifier.fillMaxSize()) { drawDiamondPattern(c.pattern, 46.dp.toPx(), 9.dp.toPx()) }
    BoxWithConstraints(
      Modifier
        .fillMaxSize()
        .systemBarsPadding()
        .onGloballyPositioned { rootPos = it.positionInRoot() }
        .pointerInput(Unit) { detectTapGestures { if (time.value < TOTAL) scope.launch { time.snapTo(TOTAL) } } }
    ) {
      val boxW = constraints.maxWidth.toFloat()
      val boxH = constraints.maxHeight.toFloat()
      val boxMaxH = maxHeight

      Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
      ) {
        Column(
          Modifier.fillMaxWidth().heightIn(min = boxMaxH).padding(horizontal = 26.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.SpaceBetween
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(64.dp))
            val markLabel = stringResource(MR.strings.app_name) + ". " + stringResource(MR.strings.tekili_welcome_greetings)
            TekiliMark(
              Modifier
                .size(150.dp)
                .onGloballyPositioned {
                  val p = it.positionInRoot()
                  markCenter = Offset(p.x + it.size.width / 2f, p.y + it.size.height / 2f)
                }
                .graphicsLayer {
                  val p = progress(time.value, MARK_AT, MARK_DUR)
                  alpha = p
                  val s = 0.5f + 0.5f * easeMark.transform(p)
                  scaleX = s; scaleY = s
                }
                .semantics { contentDescription = markLabel }
            )
            Spacer(Modifier.height(34.dp))
            MottoCard(c, time)
          }
          Column(
            Modifier.padding(top = 28.dp, bottom = 12.dp).graphicsLayer {
              val p = easeCard.transform(progress(time.value, BOTTOM_AT, BOTTOM_DUR))
              alpha = p
              translationY = (1f - p) * 10.dp.toPx()
            },
            horizontalAlignment = Alignment.CenterHorizontally
          ) {
            Text(
              stringResource(MR.strings.tekili_intro_tagline),
              color = c.ink.copy(alpha = 0.85f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            StartPill(c, user, onboardingStage, enabled = ready)
            Spacer(Modifier.height(14.dp))
            WelcomeLanguages(c)
            Spacer(Modifier.height(14.dp))
            TorLine(c)
          }
        }
      }

      // Greetings: drawn above everything, they never take part in layout and are hidden from screen readers
      // (the sign above carries their meaning as its description).
      if (!done) {
        val sizes = remember { Array(greetings.size) { Size.Zero } }
        val side = with(density) { 140.dp.toPx() }
        val rise = with(density) { 30.dp.toPx() }
        val leftX = with(density) { 24.dp.toPx() }
        val rightMargin = with(density) { 36.dp.toPx() }
        greetings.forEachIndexed { i, g ->
          GreetingBubble(
            g, c,
            Modifier
              .onSizeChanged { sizes[i] = Size(it.width.toFloat(), it.height.toFloat()) }
              .graphicsLayer {
                val sz = sizes[i]
                val x = if (g.mine) boxW - rightMargin - sz.width else leftX
                val y = boxH * g.y
                val p = progress(time.value, i * G_STEP, G_DUR)
                val target = if (markCenter.isSpecified) markCenter - rootPos else Offset(boxW / 2, boxH * 0.25f)
                val dx = target.x - (x + sz.width / 2)
                val dy = target.y - (y + sz.height / 2)
                when {
                  p < 0.35f -> {
                    val q = easeIn.transform(p / 0.35f)
                    alpha = q
                    translationX = x + (if (g.mine) side else -side) * (1f - q)
                    translationY = y + rise * (1f - q)
                    val s = 0.9f + 0.1f * q
                    scaleX = s; scaleY = s
                  }
                  p < 0.62f -> {
                    alpha = 1f; translationX = x; translationY = y; scaleX = 1f; scaleY = 1f
                  }
                  else -> {
                    val q = easeIn.transform((p - 0.62f) / 0.38f)
                    alpha = 1f - q
                    translationX = x + dx * q
                    translationY = y + dy * q
                    val s = 1f - 0.75f * q
                    scaleX = s; scaleY = s
                  }
                }
              }
              .clearAndSetSemantics { }
          )
        }
      }
    }
  }
  LaunchedEffect(Unit) {
    if (chatModel.migrationState.value != null && !ModalManager.fullscreen.hasModalsOpen()) {
      ModalManager.fullscreen.showCustomModal(animated = false) { close -> MigrateToDeviceView(close) }
    }
  }
}

@Composable
private fun GreetingBubble(g: Greeting, c: WelcomeColors, modifier: Modifier) {
  val shape = if (g.mine) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
  Column(
    modifier
      .background(if (g.mine) c.bubbleMine else c.bubble, shape)
      .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 9.dp)
  ) {
    Text(g.text, color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    Text(g.place, color = c.ink.copy(alpha = 0.7f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp, maxLines = 1)
  }
}

@Composable
private fun MottoCard(c: WelcomeColors, time: Animatable<Float, AnimationVector1D>) {
  val shape = RoundedCornerShape(26.dp, 26.dp, 26.dp, 8.dp)
  val translated = stringResource(MR.strings.tekili_welcome_motto)
  Column(
    Modifier
      .fillMaxWidth()
      .graphicsLayer {
        val p = easeCard.transform(progress(time.value, CARD_AT, CARD_DUR))
        alpha = p
        val s = 0.85f + 0.15f * p
        scaleX = s; scaleY = s
        translationY = (1f - p) * 14.dp.toPx()
        transformOrigin = TransformOrigin(0f, 1f)
      }
      .shadow(6.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
      .background(c.card, shape)
      .padding(horizontal = 20.dp, vertical = 18.dp)
  ) {
    Text(
      "TÊKILÎ", color = c.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp,
      modifier = Modifier.padding(bottom = 6.dp).clearAndSetSemantics { }
    )
    val motto = remember(c) {
      buildAnnotatedString {
        val parts = MOTTO_KU.split(MOTTO_HIGHLIGHT)
        parts.forEachIndexed { i, part ->
          append(part)
          if (i < parts.size - 1) withStyle(SpanStyle(color = c.highlight)) { append(MOTTO_HIGHLIGHT) }
        }
      }
    }
    val textMod = Modifier.graphicsLayer { alpha = progress(time.value, TEXT_AT, TEXT_DUR) }
    Text(motto, textMod, color = c.ink, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp)
    // German and English: the motto stays in Kurmancî, the translation follows quietly below it
    if (translated != MOTTO_KU) {
      Text(translated, textMod.padding(top = 10.dp), color = c.ink.copy(alpha = 0.78f), fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    }
  }
}

@Composable
private fun StartPill(c: WelcomeColors, user: User?, onboardingStage: SharedPreference<OnboardingStage>, enabled: Boolean) {
  val label = stringResource(if (user == null) MR.strings.get_started else MR.strings.make_private_connection)
  Button(
    onClick = { onboardingStage.set(if (user == null) OnboardingStage.Step2_CreateProfile else OnboardingStage.OnboardingComplete) },
    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
    enabled = enabled,
    shape = CircleShape,
    elevation = null,
    colors = ButtonDefaults.buttonColors(backgroundColor = c.pill, contentColor = c.onPill, disabledBackgroundColor = c.pill, disabledContentColor = c.onPill)
  ) {
    Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.sp)
  }
}

@Composable
private fun WelcomeLanguages(c: WelcomeColors) {
  val current = remember { appPrefs.appLanguage.state }
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
    TEKILI_LANGUAGES.forEach { (code, name) ->
      val sel = (current.value ?: "ku") == code
      Box(
        Modifier
          .heightIn(min = 40.dp)
          .clip(CircleShape)
          .background(c.chip)
          .then(if (sel) Modifier.pillOutline(c.chipText) else Modifier)
          .selectable(selected = sel, role = Role.Tab) { if (!sel) tekiliSetLanguage(code) }
          .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
      ) {
        Text(name, color = c.chipText, fontSize = 14.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.SemiBold)
      }
    }
  }
}

private fun Modifier.pillOutline(color: Color): Modifier = drawWithContent {
  drawContent()
  val w = 2.dp.toPx()
  drawRoundRect(color, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), cornerRadius = CornerRadius(size.height / 2), style = Stroke(w))
}

/** Short Tor line: the promise of the first start and the live state; a tap shows the full explanation. */
@Composable
private fun TorLine(c: WelcomeColors) {
  val status by TekiliTor.status.collectAsState()
  val title = stringResource(MR.strings.tor_only_notice_title)
  val text = stringResource(MR.strings.tor_only_notice_text)
  Column(
    Modifier
      .clip(RoundedCornerShape(16.dp))
      .clickable { AlertManager.shared.showAlertMsg(title, text) }
      .padding(horizontal = 14.dp, vertical = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally
  ) {
    Text(title, color = c.ink.copy(alpha = 0.82f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
      TorStatusDot(status, 8)
      Spacer(Modifier.width(7.dp))
      Text(torStateText(status), color = c.ink.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
  }
}

/** Calm pattern of small filled diamonds, every second row offset. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawDiamondPattern(color: Color, step: Float, r: Float) {
  val path = Path()
  var row = 0
  var y = 0f
  while (y < size.height + step) {
    var x = if (row % 2 == 1) step / 2 else 0f
    while (x < size.width + step) {
      path.moveTo(x, y - r); path.lineTo(x + r, y); path.lineTo(x, y + r); path.lineTo(x - r, y); path.close()
      x += step
    }
    y += step
    row++
  }
  drawPath(path, color)
}

private val markBubble = PathParser().parsePathString(
  "M512 192c-196 0-354 126-354 281 0 89 52 168 134 219l-38 121c-4 13 10 24 22 17l149-88c28 5 57 8 87 8 196 0 354-126 354-277S708 192 512 192z"
).toPath()
private val markKnot = PathParser().parsePathString(
  "M512 473C470 381 356 381 356 473C356 565 470 565 512 473C554 381 668 381 668 473C668 565 554 565 512 473Z"
).toPath()

/** The Têkilî sign: green rounded square, white speech bubble, knot of two loops, golden core. */
@Composable
fun TekiliMark(modifier: Modifier) {
  Canvas(modifier) {
    val k = size.minDimension / 1024f
    scale(k, k, pivot = Offset.Zero) {
      drawRoundRect(
        Brush.linearGradient(listOf(Color(0xFF11A06B), Color(0xFF0A5C46)), Offset.Zero, Offset(1024f, 1024f)),
        size = Size(1024f, 1024f), cornerRadius = CornerRadius(230f)
      )
      drawPath(markBubble, Color.White)
      drawPath(markKnot, Color(0xFF0A5C46), style = Stroke(46f, cap = StrokeCap.Round))
      drawCircle(TekiliGold, 27f, Offset(512f, 473f))
    }
  }
}
