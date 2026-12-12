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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/*
 * Têkilî: first screen. The green card of the desktop setup (TekiliCiwantiPanel: the logo rises like a sun, light sweep,
 * "Nermalava azad, bi zimanê me.", GitHub · Onion · F-Droid, gold rule, credit line, Hevpar wordmark) stands upright on
 * the phone; below it the start button, the language choice and the Tor line. The card plays its motion once, when the
 * intro ("Silav") has gone; the controls below follow once the logo has risen. With "remove animations" on the phone
 * or after a language change (activity recreated) everything stands at once.
 */

private const val BOTTOM_AT = 1300L
private const val BOTTOM_DUR = 450

private class WelcomeColors(
  val bg: Color, val ink: Color, val pattern: Color, val pill: Color, val onPill: Color, val chip: Color, val chipText: Color
)

private val lightWelcome = WelcomeColors(
  bg = Color(0xFFF4EFE3), ink = TekiliInk, pattern = TekiliInk.copy(alpha = 0.06f), pill = TekiliGreenDeep, onPill = Color.White,
  chip = Color(0xFFEDE7D8), chipText = TekiliInk
)

private val darkWelcome = WelcomeColors(
  bg = Color(0xFF0B1A15), ink = Color(0xFFEEF3F0), pattern = Color(0xFFEEF3F0).copy(alpha = 0.09f), pill = TekiliGreen, onPill = Color(0xFF04140D),
  chip = Color.White.copy(alpha = 0.10f), chipText = Color(0xFFE8EEEA)
)

private val easeCard = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

@Composable
fun TekiliWelcome(chatModel: ChatModel, user: User?, onboardingStage: SharedPreference<OnboardingStage>) {
  val c = if (isInDarkTheme()) darkWelcome else lightWelcome
  val reduceMotion = remember { tekiliReduceMotion() }
  var played by rememberSaveable { mutableStateOf(false) }
  val bottom = remember { Animatable(if (reduceMotion || played) 1f else 0f) }
  LaunchedEffect(Unit) {
    try {
      // the intro ("Silav") lies above this screen at start: begin only when it is gone
      snapshotFlow { tekiliIntroShowing.value }.first { !it }
      if (bottom.value < 1f) {
        delay(BOTTOM_AT)
        bottom.animateTo(1f, tween(BOTTOM_DUR, easing = easeCard))
      }
    } finally {
      played = true
    }
  }
  val density = LocalDensity.current
  var bottomHeight by remember { mutableStateOf(0) }

  Box(Modifier.fillMaxSize().background(c.bg)) {
    Canvas(Modifier.fillMaxSize()) { drawDiamondPattern(c.pattern, 46.dp.toPx(), 9.dp.toPx()) }
    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding()) {
      val boxMaxH = maxHeight
      // the card takes the height the controls below leave free, but never less than a readable minimum
      val cardHeight = (boxMaxH - with(density) { bottomHeight.toDp() } - 14.dp).coerceIn(340.dp, 660.dp)
      Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
          Modifier.fillMaxWidth().heightIn(min = boxMaxH).padding(horizontal = 18.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.SpaceBetween
        ) {
          TekiliCiwantiPanel(Modifier.padding(top = 14.dp).widthIn(max = 520.dp).fillMaxWidth().height(cardHeight))
          Column(
            Modifier
              .onSizeChanged { bottomHeight = it.height }
              .padding(top = 20.dp, bottom = 12.dp)
              .graphicsLayer {
                val p = bottom.value
                alpha = p
                translationY = (1f - p) * 10.dp.toPx()
              },
            horizontalAlignment = Alignment.CenterHorizontally
          ) {
            StartPill(c, user, onboardingStage, enabled = bottom.value >= 1f)
            Spacer(Modifier.height(14.dp))
            TekiliLanguagePicker(c.chip, c.chipText)
            Spacer(Modifier.height(12.dp))
            TorLine(c)
          }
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

/**
 * Language choice as one pill (symbol, name of the current language, arrow); a tap opens the list of all app languages,
 * each written in its own language. Ten languages do not fit as single buttons on a phone.
 */
@Composable
fun TekiliLanguagePicker(chip: Color, chipText: Color) {
  val current = remember { appPrefs.appLanguage.state }
  val code = current.value ?: "ku"
  var open by remember { mutableStateOf(false) }
  val label = stringResource(MR.strings.settings_section_title_language)
  Box {
    Row(
      Modifier
        .heightIn(min = 44.dp)
        .clip(CircleShape)
        .background(chip)
        .clickable(onClickLabel = label, role = Role.DropdownList) { open = true }
        .padding(start = 16.dp, end = 12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Icon(painterResource(MR.images.ic_translate), contentDescription = null, tint = chipText, modifier = Modifier.size(20.dp))
      Spacer(Modifier.width(8.dp))
      Text(tekiliLanguageName(code), color = chipText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
      Spacer(Modifier.width(4.dp))
      Icon(painterResource(MR.images.ic_arrow_drop_down), contentDescription = null, tint = chipText, modifier = Modifier.size(22.dp))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      TEKILI_LANGUAGES.forEach { (lc, name) ->
        val sel = lc == code
        DropdownMenuItem(onClick = { open = false; if (!sel) tekiliSetLanguage(lc) }) {
          Text(name, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
          if (sel) {
            Spacer(Modifier.width(12.dp))
            Icon(painterResource(MR.images.ic_check), contentDescription = null, tint = MaterialTheme.colors.primary, modifier = Modifier.size(20.dp))
          }
        }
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
