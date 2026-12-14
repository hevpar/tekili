package chat.simplex.common.views.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.*
import chat.simplex.res.*
import dev.icerock.moko.resources.StringResource
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.delay

/**
 * Asks Android for the notification permission; when the system window no longer comes, it opens the app's notification settings.
 * [rememberTekiliNtfRequester] calls onResult after the system answer and whenever the app comes back to the front.
 */
interface TekiliNtfRequester {
  /** True while Android can still show its own question; false after it was refused twice (or below Android 13). */
  val systemDialogPossible: Boolean
  fun request()
}

@Composable
expect fun rememberTekiliNtfRequester(onResult: () -> Unit): TekiliNtfRequester

/** True while the screen is in front (Android: lifecycle RESUMED). */
@Composable
expect fun rememberTekiliResumed(): State<Boolean>

/**
 * Têkilî: setup screen "messages in the background" (Android only).
 * Cards with ticks: (1) notifications, (2) running in the background without battery optimization, (3) only on phones whose
 * maker has an own block: a hint with a button to the maker's page, which the app cannot check and which never blocks.
 * The ticks follow what Android reports, checked when coming back to the app and every two seconds.
 * "Continue" stays off until 1 and 2 are done. In the settings the same screen is only a guide and can always be closed.
 */
@Composable
fun TekiliBackgroundSetup(inSettings: Boolean = false, onContinue: () -> Unit) {
  val gate = TekiliBackgroundGate
  // ask Android every two seconds, but only while this screen is in front (not while a system page covers it,
  // not with the screen off); coming back to the front checks at once
  val resumed by rememberTekiliResumed()
  LaunchedEffect(resumed) {
    while (resumed) {
      gate.refresh()
      delay(2000)
    }
  }
  // also called when the app comes back from a system window, so the tick turns green at once
  val ntfRequester = rememberTekiliNtfRequester(onResult = { gate.refresh() })
  val vendor = remember { platform.androidTekiliVendor() }
  val ntfOk = gate.notificationsOk.value
  val bgOk = gate.backgroundOk.value
  val showNtfCard = (platform.androidApiLevel ?: 0) >= 33 || !ntfOk

  Column(
    Modifier
      .fillMaxSize()
      .background(MaterialTheme.colors.background)
      .then(if (inSettings) Modifier else Modifier.systemBarsPadding())
      .verticalScroll(rememberScrollState())
      .padding(horizontal = DEFAULT_PADDING, vertical = if (inSettings) 0.dp else 24.dp),
  ) {
    if (inSettings) {
      AppBarTitle(stringResource(MR.strings.tekili_bgs_settings_entry), withPadding = false)
    } else {
      Text(
        stringResource(MR.strings.tekili_bg_title),
        Modifier.semantics { heading() },
        fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, color = tekiliTextGreen()
      )
      Spacer(Modifier.height(10.dp))
    }
    Text(stringResource(MR.strings.tekili_bgs_intro), fontSize = 16.sp, lineHeight = 23.sp, color = tekiliTextSoft())
    Spacer(Modifier.height(18.dp))

    var number = 1
    if (showNtfCard) {
      SetupCard(
        number = number++,
        title = stringResource(MR.strings.notifications),
        why = MR.strings.tekili_bgs_ntf_why,
        done = ntfOk,
        button = stringResource(if (ntfRequester.systemDialogPossible) MR.strings.tekili_bgs_ntf_button else MR.strings.tekili_bgs_open_settings),
        how = if (ntfRequester.systemDialogPossible) MR.strings.tekili_bgs_how_allow else MR.strings.tekili_bgs_ntf_how_settings,
        onClick = { ntfRequester.request() }
      )
      Spacer(Modifier.height(12.dp))
    }
    val restricted = gate.restricted.value
    SetupCard(
      number = number++,
      title = stringResource(MR.strings.tekili_bgs_battery_title),
      why = MR.strings.tekili_bgs_battery_why,
      done = bgOk,
      button = stringResource(if (restricted) MR.strings.tekili_bgs_open_settings else MR.strings.tekili_bgs_battery_button),
      how = if (restricted) MR.strings.tekili_bgs_battery_how_restricted else MR.strings.tekili_bgs_how_allow,
      onClick = {
        platform.androidTekiliFixBackground(if (restricted) TekiliBackgroundProblem.RESTRICTED else TekiliBackgroundProblem.BATTERY)
      }
    )
    if (vendor != null) {
      Spacer(Modifier.height(12.dp))
      SetupCard(
        number = number,
        title = String.format(stringResource(MR.strings.tekili_bgs_vendor_title), vendor.label),
        why = MR.strings.tekili_bgs_vendor_why,
        done = null,
        button = stringResource(MR.strings.tekili_bgs_vendor_button),
        how = vendorHow(vendor),
        onClick = { platform.androidTekiliOpenVendorSettings() }
      )
    }

    Spacer(Modifier.height(22.dp))
    val ready = ntfOk && bgOk
    if (!ready && !inSettings) {
      Text(
        stringResource(MR.strings.tekili_bgs_wait),
        Modifier.fillMaxWidth().padding(bottom = 10.dp),
        textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 19.sp, color = tekiliTextSoft()
      )
    }
    Button(
      onClick = onContinue,
      enabled = ready || inSettings,
      modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
      shape = CircleShape,
      elevation = null,
      colors = ButtonDefaults.buttonColors(
        backgroundColor = TekiliGreenDeep, contentColor = Color.White,
        disabledBackgroundColor = MaterialTheme.colors.onBackground.copy(alpha = 0.12f),
        disabledContentColor = MaterialTheme.colors.onBackground.copy(alpha = 0.5f)
      )
    ) {
      Text(stringResource(if (inSettings) MR.strings.ok else MR.strings.tekili_bgs_continue), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(DEFAULT_PADDING))
  }
}

private fun vendorHow(vendor: TekiliVendor): StringResource = when (vendor) {
  TekiliVendor.XIAOMI -> MR.strings.tekili_bgs_vendor_xiaomi
  TekiliVendor.HUAWEI -> MR.strings.tekili_bgs_vendor_huawei
  TekiliVendor.OPPO -> MR.strings.tekili_bgs_vendor_oppo
  TekiliVendor.VIVO -> MR.strings.tekili_bgs_vendor_vivo
  TekiliVendor.SAMSUNG -> MR.strings.tekili_bgs_vendor_samsung
}

/** One step: number (or a green tick once Android reports it as allowed), title, one sentence why, a pill and what to tap. */
@Composable
private fun SetupCard(number: Int, title: String, why: StringResource, done: Boolean?, button: String, how: StringResource, onClick: () -> Unit) {
  val doneText = stringResource(MR.strings.tekili_bgs_done)
  Column(
    Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colors.onBackground.copy(alpha = 0.05f), RoundedCornerShape(20.dp))
      .border(1.dp, if (done == true) TekiliGreen.copy(alpha = 0.6f) else MaterialTheme.colors.onBackground.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
      .padding(16.dp)
  ) {
    Row(
      Modifier.semantics(mergeDescendants = true) { if (done == true) stateDescription = doneText },
      verticalAlignment = Alignment.CenterVertically
    ) {
      Box(
        Modifier
          .size(30.dp)
          .background(if (done == true) TekiliGreen else MaterialTheme.colors.onBackground.copy(alpha = 0.10f), CircleShape),
        contentAlignment = Alignment.Center
      ) {
        if (done == true) {
          Icon(painterResource(MR.images.ic_check), null, Modifier.size(20.dp), tint = Color.White)
        } else {
          Text(number.toString(), fontWeight = FontWeight.Bold, fontSize = 15.sp, color = MaterialTheme.colors.onBackground)
        }
      }
      Spacer(Modifier.width(12.dp))
      Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp, color = MaterialTheme.colors.onBackground)
      if (done == true) {
        Text(doneText, color = tekiliTextGreen(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
      }
    }
    Spacer(Modifier.height(8.dp))
    Text(stringResource(why), fontSize = 15.sp, lineHeight = 21.sp, color = MaterialTheme.colors.onBackground)
    if (done != true) {
      Spacer(Modifier.height(12.dp))
      Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = CircleShape,
        elevation = null,
        colors = ButtonDefaults.buttonColors(backgroundColor = TekiliGreenDeep, contentColor = Color.White)
      ) {
        Text(button, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
      }
      Spacer(Modifier.height(8.dp))
      Text(stringResource(how), fontSize = 14.sp, lineHeight = 19.sp, color = tekiliTextSoft())
    }
  }
}
