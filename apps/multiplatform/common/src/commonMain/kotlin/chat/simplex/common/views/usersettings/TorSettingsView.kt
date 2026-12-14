package chat.simplex.common.views.usersettings

import InfoRow
import SectionBottomSpacer
import SectionDividerSpaced
import SectionItemView
import SectionTextFooter
import SectionView
import SectionViewSelectable
import androidx.compose.foundation.background
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.*
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource

/** Colour of the Tor state: green connected, gold connecting, red off/error. */
fun torStateColor(status: TorStatus): Color = when (status.state) {
  TorState.CONNECTED -> Color(0xFF0FA369)
  TorState.STARTING -> Color(0xFFF5B301)
  TorState.OFF, TorState.ERROR -> Color(0xFFD9483B)
}

fun torStateText(status: TorStatus): String = when (status.state) {
  TorState.CONNECTED -> generalGetString(MR.strings.tor_status_connected)
  TorState.STARTING -> String.format(generalGetString(MR.strings.tor_status_starting), "${status.progress} %")
  TorState.OFF -> generalGetString(MR.strings.tor_status_off)
  TorState.ERROR -> generalGetString(MR.strings.tor_status_error)
}

/** Small dot + text, usable anywhere (toolbar, settings). */
@Composable
fun TorStatusDot(status: TorStatus, size: Int = 10) {
  Box(
    Modifier
      .size(size.dp)
      .background(torStateColor(status), CircleShape)
  )
}

/** Settings row "Tor" with the current state, opens the Tor view. */
@Composable
fun TorSettingsItem(disabled: Boolean = false) {
  val status by TekiliTor.status.collectAsState()
  SettingsActionItemWithContent(
    painterResource(MR.images.ic_shield),
    stringResource(MR.strings.tor_title),
    click = { ModalManager.start.showModalCloseable { _ -> TorSettingsView() } },
    disabled = disabled,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      TorStatusDot(status)
      Spacer(Modifier.width(8.dp))
      Text(torStateText(status), color = MaterialTheme.colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@Composable
fun TorSettingsView() {
  val status by TekiliTor.status.collectAsState()
  val socksPort by TekiliTor.socksPort.collectAsState()
  val bridgeMode = remember { mutableStateOf(TorBridgeMode.fromName(appPrefs.torBridgeMode.get())) }
  val customBridges = remember { mutableStateOf(TextFieldValue(appPrefs.torCustomBridges.get() ?: "")) }
  val savedCustom = remember { mutableStateOf(appPrefs.torCustomBridges.get() ?: "") }
  val savedMode = remember { mutableStateOf(TorBridgeMode.fromName(appPrefs.torBridgeMode.get())) }
  val customChanged = remember { derivedStateOf { customBridges.value.text != savedCustom.value || savedMode.value != TorBridgeMode.CUSTOM } }

  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.tor_title))

    SectionView {
      SectionItemView {
        TorStatusDot(status, size = 14)
        Spacer(Modifier.width(DEFAULT_PADDING_HALF))
        Column {
          Text(torStateText(status))
          val detail = status.detail
          if (status.state == TorState.STARTING && !detail.isNullOrBlank()) {
            Text(detail, color = MaterialTheme.colors.secondary, style = MaterialTheme.typography.caption)
          } else if (status.state == TorState.ERROR) {
            Text(
              if (detail == "desktop-tor-missing") stringResource(MR.strings.tor_desktop_missing) else (detail ?: ""),
              color = MaterialTheme.colors.secondary, style = MaterialTheme.typography.caption
            )
          }
        }
      }
      if (status.state == TorState.STARTING) {
        LinearProgressIndicator(
          progress = status.progress / 100f,
          Modifier.fillMaxWidth().padding(horizontal = DEFAULT_PADDING),
          color = torStateColor(status)
        )
      }
      SettingsActionItem(
        painterResource(MR.images.ic_refresh),
        stringResource(MR.strings.tor_reconnect),
        click = { torRestart() },
        textColor = MaterialTheme.colors.primary,
        iconColor = MaterialTheme.colors.primary,
      )
    }
    SectionTextFooter(stringResource(MR.strings.tor_only_notice_text))

    SectionDividerSpaced(maxTopPadding = true)
    TorRouteSection()

    SectionDividerSpaced(maxTopPadding = true)

    val modes = remember {
      listOf(
        ValueTitleDesc(TorBridgeMode.NONE, generalGetString(MR.strings.tor_bridge_none), AnnotatedString(generalGetString(MR.strings.tor_bridge_none_desc))),
        ValueTitleDesc(TorBridgeMode.OBFS4, generalGetString(MR.strings.tor_bridge_obfs4), AnnotatedString(generalGetString(MR.strings.tor_bridge_obfs4_desc))),
        ValueTitleDesc(TorBridgeMode.SNOWFLAKE, generalGetString(MR.strings.tor_bridge_snowflake), AnnotatedString(generalGetString(MR.strings.tor_bridge_snowflake_desc))),
        ValueTitleDesc(TorBridgeMode.CUSTOM, generalGetString(MR.strings.tor_bridge_custom), AnnotatedString(generalGetString(MR.strings.tor_bridge_custom_desc))),
      )
    }
    SectionViewSelectable(stringResource(MR.strings.tor_bridges), bridgeMode, modes) { mode ->
      bridgeMode.value = mode
      // "Custom" only takes effect when a valid list is saved; never silently start without bridges
      if (mode != TorBridgeMode.CUSTOM) {
        appPrefs.torBridgeMode.set(mode.name)
        savedMode.value = mode
        torRestart()
      }
    }

    if (bridgeMode.value == TorBridgeMode.CUSTOM) {
      val lines = TorBuiltInBridges.parseCustom(customBridges.value.text)
      val valid = lines.isNotEmpty() && lines.all { TorBuiltInBridges.isValidLine(it) }
      SectionView {
        TextField(
          value = customBridges.value,
          onValueChange = { customBridges.value = it },
          modifier = Modifier.fillMaxWidth().padding(horizontal = DEFAULT_PADDING),
          placeholder = { Text(stringResource(MR.strings.tor_custom_bridges_placeholder), color = MaterialTheme.colors.secondary) },
          singleLine = false,
          maxLines = 12,
          textStyle = MaterialTheme.typography.body2,
          colors = TextFieldDefaults.textFieldColors(backgroundColor = Color.Transparent)
        )
        SectionItemView(
          click = {
            appPrefs.torCustomBridges.set(customBridges.value.text)
            appPrefs.torBridgeMode.set(TorBridgeMode.CUSTOM.name)
            savedCustom.value = customBridges.value.text
            savedMode.value = TorBridgeMode.CUSTOM
            torRestart()
          },
          disabled = !valid || !customChanged.value,
        ) {
          Text(
            stringResource(MR.strings.tor_custom_bridges_save),
            color = if (valid && customChanged.value) MaterialTheme.colors.primary else MaterialTheme.colors.secondary
          )
        }
      }
      SectionTextFooter(
        if (customBridges.value.text.isNotBlank() && !valid) stringResource(MR.strings.tor_custom_bridges_invalid)
        else stringResource(MR.strings.tor_custom_bridges_footer)
      )
    }

    SectionDividerSpaced(maxTopPadding = true)

    SectionView(stringResource(MR.strings.tor_technical_title)) {
      InfoRow(stringResource(MR.strings.tor_socks_port), "127.0.0.1:$socksPort")
      InfoRow(stringResource(MR.strings.tor_onion_required), stringResource(MR.strings.tor_always_on))
    }
    SectionTextFooter(stringResource(MR.strings.tor_settings_footer))
    SectionBottomSpacer()
  }
}

/** First opening: notice that Têkilî works exclusively over Tor. */
fun showTorNoticeIfNeeded() {
  if (appPrefs.torNoticeShown.get()) return
  appPrefs.torNoticeShown.set(true)
  AlertManager.shared.showAlertMsg(
    title = generalGetString(MR.strings.tor_only_notice_title),
    text = generalGetString(MR.strings.tor_only_notice_text),
  )
}

/**
 * Small status line below the chat list title: dot + "Tor" + last relay of the current Tor circuit.
 * The address changes with every new circuit (smooth transition); tapping opens the Tor view.
 */
@Composable
fun TorRouteLine() {
  val status by TekiliTor.status.collectAsState()
  val route by TekiliTor.route.collectAsState()
  val txt = when {
    status.state != TorState.CONNECTED -> torStateText(status)
    route == null -> generalGetString(MR.strings.tor_route_building)
    else -> route!!.hops.lastOrNull()?.let { h -> listOfNotNull(h.flag.ifEmpty { null }, h.country?.uppercase(), h.ip ?: h.nick).joinToString(" ") } ?: "…"
  }
  Row(
    Modifier.clickable { ModalManager.start.showModalCloseable { _ -> TorSettingsView() } },
    verticalAlignment = Alignment.CenterVertically
  ) {
    TorStatusDot(status, size = 6)
    Spacer(Modifier.width(5.dp))
    // the word "Tor" only before the exit relay; the state texts already name Tor themselves
    if (status.state == TorState.CONNECTED && route != null) {
      Text("Tor", fontSize = 11.sp, color = MaterialTheme.colors.secondary, fontWeight = FontWeight.Medium)
      Spacer(Modifier.width(5.dp))
    }
    Crossfade(targetState = txt, animationSpec = tween(450), label = "torRoute") { t ->
      Text(t, fontSize = 11.sp, color = MaterialTheme.colors.secondary, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

/** Section "Tor circuit": all relays of the current circuit, age, number of changes, button for a new circuit. */
@Composable
fun TorRouteSection() {
  val status by TekiliTor.status.collectAsState()
  val route by TekiliTor.route.collectAsState()
  val changes by TekiliTor.routeChanges.collectAsState()
  var now by remember { mutableStateOf(System.currentTimeMillis()) }
  LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); now = System.currentTimeMillis() } }
  SectionView(stringResource(MR.strings.tor_route_title)) {
    val r = route
    if (status.state != TorState.CONNECTED || r == null) {
      SectionItemView { Text(stringResource(MR.strings.tor_route_building), color = MaterialTheme.colors.secondary) }
    } else {
      r.hops.forEachIndexed { i, hop ->
        val label = when {
          i == 0 -> stringResource(MR.strings.tor_route_entry)
          i == r.hops.lastIndex -> stringResource(MR.strings.tor_route_last)
          else -> stringResource(MR.strings.tor_route_middle)
        }
        val shown = listOfNotNull(hop.flag.ifEmpty { null }, hop.country?.uppercase(), hop.ip ?: hop.nick).joinToString(" ")
        Crossfade(targetState = shown, animationSpec = tween(450), label = "hop$i") { v ->
          InfoRow(label, v)
        }
      }
      InfoRow(stringResource(MR.strings.tor_route_age), String.format(generalGetString(MR.strings.tor_route_seconds), ((now - r.builtAtMillis) / 1000).coerceAtLeast(0)))
      InfoRow(stringResource(MR.strings.tor_route_changes), changes.toString())
    }
    SettingsActionItem(
      painterResource(MR.images.ic_refresh),
      stringResource(MR.strings.tor_new_route),
      click = { torNewRoute() },
      textColor = MaterialTheme.colors.primary,
      iconColor = MaterialTheme.colors.primary,
      disabled = status.state != TorState.CONNECTED,
    )
  }
  SectionTextFooter(stringResource(MR.strings.tor_route_explain))
}
