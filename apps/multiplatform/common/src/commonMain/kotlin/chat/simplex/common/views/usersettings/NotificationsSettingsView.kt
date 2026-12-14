package chat.simplex.common.views.usersettings

import SectionBottomSpacer
import SectionTextFooter
import SectionView
import SectionViewSelectable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.icerock.moko.resources.compose.painterResource
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import chat.simplex.common.ui.theme.*
import androidx.compose.ui.text.AnnotatedString
import dev.icerock.moko.resources.compose.stringResource
import androidx.compose.ui.text.capitalize
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.style.TextOverflow
import chat.simplex.common.model.*
import chat.simplex.common.platform.*
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.onboarding.TekiliBackgroundSetup
import chat.simplex.res.*
import kotlin.collections.ArrayList

@Composable
fun NotificationsSettingsView(
  chatModel: ChatModel,
) {
  // Têkilî: no choice of mode any more. Messages always arrive through the background service (NotificationsMode.SERVICE);
  // "off" and "periodic" are gone from the interface. Here only the state and, if needed, the button to allow it.
  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.notifications))
    TekiliBackgroundHint(showWhenOk = true)
    // Têkilî: the guide from the first start, always findable here (the whole page is Android only; kept off the desktop anyway)
    if (appPlatform.isAndroid) SectionView {
      SettingsActionItem(
        painterResource(MR.images.ic_bolt),
        stringResource(MR.strings.tekili_bgs_settings_entry),
        { ModalManager.start.showModalCloseable { close -> TekiliBackgroundSetup(inSettings = true, onContinue = close) } }
      )
    }
    SectionTextFooter(stringResource(MR.strings.tekili_notifications_always))
    if (platform.androidIsXiaomiDevice()) {
      SectionTextFooter(annotatedStringResource(MR.strings.xiaomi_ignore_battery_optimization))
    }
    SectionBottomSpacer()
  }
}

/**
 * Têkilî: permanent, clearly visible notice while something keeps messages from arriving in the background
 * (notifications off, background restricted, battery optimization). One button solves it; no repeated alerts.
 * The state is checked again every two seconds while the notice is on screen, so it disappears right after allowing.
 */
@Composable
fun TekiliBackgroundHint(showWhenOk: Boolean = false) {
  if (appPlatform != AppPlatform.ANDROID) return
  var problem by remember { mutableStateOf(platform.androidTekiliBackgroundProblem()) }
  LaunchedEffect(Unit) {
    while (true) {
      kotlinx.coroutines.delay(2000)
      problem = platform.androidTekiliBackgroundProblem()
    }
  }
  val p = problem
  if (p == null) {
    if (showWhenOk) {
      Row(
        Modifier.padding(horizontal = DEFAULT_PADDING, vertical = DEFAULT_PADDING_HALF).fillMaxWidth()
          .background(TekiliGreen.copy(alpha = 0.12f), RoundedCornerShape(18.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Icon(painterResource(MR.images.ic_check), null, tint = tekiliTextGreen(), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(stringResource(MR.strings.tekili_notifications_ok), color = MaterialTheme.colors.onBackground, lineHeight = 21.sp)
      }
    }
    return
  }
  Column(
    Modifier.padding(horizontal = DEFAULT_PADDING, vertical = DEFAULT_PADDING_HALF).fillMaxWidth()
      .background(TekiliGold.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
      .border(1.dp, TekiliGoldDeep.copy(alpha = 0.55f), RoundedCornerShape(18.dp))
      .padding(14.dp)
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(painterResource(MR.images.ic_warning), null, tint = TekiliGoldDeep, modifier = Modifier.size(22.dp))
      Spacer(Modifier.width(10.dp))
      Text(stringResource(MR.strings.tekili_bg_hint_title), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colors.onBackground)
    }
    Spacer(Modifier.height(6.dp))
    Text(
      stringResource(when (p) {
        TekiliBackgroundProblem.NOTIFICATIONS_OFF -> MR.strings.tekili_bg_hint_notifications
        TekiliBackgroundProblem.RESTRICTED -> MR.strings.tekili_bg_hint_restricted
        TekiliBackgroundProblem.BATTERY -> MR.strings.tekili_bg_hint_battery
      }),
      color = MaterialTheme.colors.onBackground, lineHeight = 21.sp
    )
    Spacer(Modifier.height(10.dp))
    Button(
      onClick = { platform.androidTekiliFixBackground(p) },
      modifier = Modifier.heightIn(min = 44.dp),
      shape = RoundedCornerShape(50),
      elevation = null,
      colors = ButtonDefaults.buttonColors(backgroundColor = TekiliGreenDeep, contentColor = Color.White)
    ) {
      Text(stringResource(MR.strings.tekili_bg_fix), fontWeight = FontWeight.SemiBold)
    }
  }
}

@Composable
fun NotificationPreviewView(
  notificationPreviewMode: State<NotificationPreviewMode>,
  onNotificationPreviewModeSelected: (NotificationPreviewMode) -> Unit,
) {
  val previewModes = remember { notificationPreviewModes() }
  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.settings_notification_preview_title))
    SectionViewSelectable(null, notificationPreviewMode, previewModes, onNotificationPreviewModeSelected)
  }
}

// preview mode, name, description
fun notificationPreviewModes(): List<ValueTitleDesc<NotificationPreviewMode>> {
  val res = ArrayList<ValueTitleDesc<NotificationPreviewMode>>()
  res.add(
    ValueTitleDesc(
      NotificationPreviewMode.MESSAGE,
      generalGetString(MR.strings.notification_preview_mode_message),
      AnnotatedString(generalGetString(MR.strings.notification_preview_mode_message_desc)),
    )
  )
  res.add(
    ValueTitleDesc(
      NotificationPreviewMode.CONTACT,
      generalGetString(MR.strings.notification_preview_mode_contact),
      AnnotatedString(generalGetString(MR.strings.notification_preview_mode_contact_desc)),
    )
  )
  res.add(
    ValueTitleDesc(
      NotificationPreviewMode.HIDDEN,
      generalGetString(MR.strings.notification_preview_mode_hidden),
      AnnotatedString(generalGetString(MR.strings.notification_display_mode_hidden_desc)),
    )
  )
  return res
}

fun changeNotificationsMode(mode: NotificationsMode, chatModel: ChatModel) {
  chatModel.controller.appPrefs.notificationsMode.set(mode)
  platform.androidNotificationsModeChanged(mode)
}
