package chat.simplex.common.views.chatlist

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.platform.appPlatform
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.*
import chat.simplex.res.*
import dev.icerock.moko.resources.StringResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/*
 * Têkilî: short tour on the first appearance of the chat list. Three or four hints point at the real elements: the rest of
 * the screen is dimmed, a cut-out frames the element, one sentence explains it, with "Next" and "Skip" and a counter.
 * Shown once (appPrefs.tekiliTourDone), again from Help & support. The elements register their place with [tekiliTourAnchor].
 */

enum class TekiliTourTarget(val text: StringResource) {
  CHATS(MR.strings.tekili_tour_chats),
  PLUS(MR.strings.tekili_tour_plus),
  TOR(MR.strings.tekili_tour_tor),
  HEART(MR.strings.tekili_tour_heart),
}

object TekiliTour {
  /** Places of the elements in root coordinates, as last laid out. */
  val anchors = mutableStateMapOf<TekiliTourTarget, Rect>()
  internal val owners = mutableMapOf<TekiliTourTarget, Any>()
  /** Set from Help & support: the tour runs again the next time the chat list shows. */
  val again = mutableStateOf(false)

  fun restart() {
    appPrefs.tekiliTourDone.set(false)
    again.value = true
    ModalManager.closeAllModalsEverywhere()
  }
}

/** Registers the bounds of this element for the tour; the place is forgotten when the element leaves the screen. */
fun Modifier.tekiliTourAnchor(target: TekiliTourTarget): Modifier = composed {
  val owner = remember { Any() }
  DisposableEffect(target) {
    onDispose {
      if (TekiliTour.owners[target] === owner) {
        TekiliTour.anchors.remove(target)
        TekiliTour.owners.remove(target)
      }
    }
  }
  onGloballyPositioned { c ->
    val r = c.boundsInRoot()
    if (r.width > 0f && r.height > 0f) {
      TekiliTour.anchors[target] = r
      TekiliTour.owners[target] = owner
    }
  }
}

/**
 * The tour layer above the chat list. It waits until the list stands quietly (no dialog, no open screen) and then shows
 * the steps whose element is on screen. Only on the first start of the list after setup, or after "show again".
 */
@Composable
fun BoxScope.TekiliTourOverlay(enabled: Boolean) {
  val done by remember { appPrefs.tekiliTourDone.state }
  var running by remember { mutableStateOf(false) }
  var origin by remember { mutableStateOf(Offset.Zero) }
  var areaSize by remember { mutableStateOf(Size.Zero) }
  // the own area in root coordinates: only elements inside it take part (on the desktop the centre pane is outside)
  Box(Modifier.matchParentSize().onGloballyPositioned { origin = it.positionInRoot(); areaSize = Size(it.size.width.toFloat(), it.size.height.toFloat()) })
  LaunchedEffect(enabled, done) {
    if (!enabled || done || running) return@LaunchedEffect
    // let the start card go and the lock offer come first; then wait for a quiet moment
    delay(2500)
    while (AlertManager.shared.hasAlertsShown() || ModalManager.start.hasModalsOpen() || ModalManager.fullscreen.hasModalsOpen()) delay(500)
    running = true
  }
  if (!running || done) return
  val area = Rect(origin, areaSize)
  val steps = TekiliTourTarget.values().filter { t -> TekiliTour.anchors[t]?.let { area.contains(it.center) } == true }
  if (steps.isEmpty()) return
  var index by remember { mutableStateOf(0) }
  val finish = {
    appPrefs.tekiliTourDone.set(true)
    TekiliTour.again.value = false
    running = false
  }
  val step = steps[index.coerceIn(0, steps.lastIndex)]
  val density = LocalDensity.current
  val pad = with(density) { 6.dp.toPx() }
  val raw = TekiliTour.anchors[step] ?: return
  // the chat area is tall: frame only its upper part, where the first chats or the start card are
  // the list runs under the toolbar: start below the toolbar when it is at the top
  val toolbarBottom = TekiliTour.anchors[TekiliTourTarget.TOR]?.bottom?.takeIf { it < raw.center.y }?.plus(with(density) { 10.dp.toPx() }) ?: raw.top
  val chatsTop = maxOf(raw.top, toolbarBottom)
  val target = (if (step == TekiliTourTarget.CHATS) Rect(raw.left, chatsTop, raw.right, minOf(raw.bottom, chatsTop + with(density) { 240.dp.toPx() })) else raw)
    .translate(-origin.x, -origin.y)
    // the frame stays inside the screen, also around a button at the very edge
    .let { val e = with(density) { 3.dp.toPx() }; Rect(maxOf(it.left - pad, e), maxOf(it.top - pad, e), minOf(it.right + pad, areaSize.width - e), minOf(it.bottom + pad, areaSize.height - e)) }
  val roundShape = step != TekiliTourTarget.CHATS
  val scrim = Color.Black.copy(alpha = 0.62f)
  val ring = TekiliGold

  Box(
    Modifier
      .matchParentSize()
      // taps outside the card do nothing, the list below stays untouched during the tour
      .pointerInput(Unit) { detectTapGestures { } }
      .clearAndSetSemantics { }
  ) {
    Canvas(Modifier.matchParentSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
      drawRect(scrim)
      val radius = if (roundShape) CornerRadius(target.height / 2f, target.height / 2f) else CornerRadius(20.dp.toPx())
      drawRoundRect(Color.Transparent, target.topLeft, target.size, radius, blendMode = BlendMode.Clear)
      drawRoundRect(ring, target.topLeft, target.size, radius, style = Stroke(2.5.dp.toPx()))
    }
  }
  // the hint card sits below the element, or above it when the element is in the lower half
  val below = target.center.y < areaSize.height / 2f
  val gap = with(density) { 14.dp.toPx() }
  var cardHeight by remember { mutableStateOf(0) }
  Box(Modifier.matchParentSize()) {
  Column(
    Modifier
      .align(Alignment.TopCenter)
      .offset {
        val y = if (below) (target.bottom + gap) else (target.top - gap - cardHeight)
        IntOffset(0, y.roundToInt().coerceIn(0, (areaSize.height.roundToInt() - cardHeight).coerceAtLeast(0)))
      }
      .onSizeChanged { cardHeight = it.height }
      .padding(horizontal = DEFAULT_PADDING)
      .widthIn(max = 440.dp)
      .fillMaxWidth()
      .background(MaterialTheme.colors.surface, RoundedCornerShape(22.dp))
      .padding(18.dp)
      .semantics(mergeDescendants = false) { paneTitle = "Têkilî" }
  ) {
    Text(
      String.format(stringResource(MR.strings.tekili_tour_count), index + 1, steps.size),
      color = tekiliTextGreen(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(6.dp))
    Text(
      stringResource(step.text),
      Modifier.semantics { liveRegion = LiveRegionMode.Polite },
      fontSize = 17.sp, lineHeight = 24.sp, color = MaterialTheme.colors.onSurface
    )
    Spacer(Modifier.height(14.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      val last = index >= steps.lastIndex
      if (!last) {
        TextButton(onClick = finish, shape = CircleShape, modifier = Modifier.heightIn(min = 48.dp)) {
          Text(stringResource(MR.strings.tekili_tour_skip), color = tekiliTextSoft(), fontSize = 15.sp)
        }
      }
      Spacer(Modifier.weight(1f))
      Button(
        onClick = { if (last) finish() else index++ },
        modifier = Modifier.heightIn(min = 48.dp),
        shape = CircleShape,
        elevation = null,
        colors = ButtonDefaults.buttonColors(backgroundColor = TekiliGreenDeep, contentColor = Color.White)
      ) {
        Text(stringResource(if (last) MR.strings.tekili_tour_done else MR.strings.tekili_tour_next), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
      }
    }
  }
  }
}
