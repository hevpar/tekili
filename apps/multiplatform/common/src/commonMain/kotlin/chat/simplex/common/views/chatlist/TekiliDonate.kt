package chat.simplex.common.views.chatlist

import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.material.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import chat.simplex.common.ui.theme.TekiliGreen
import chat.simplex.common.views.helpers.ModalManager
import chat.simplex.common.views.usersettings.TekiliSupportView
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource

/*
 * Donations: the app shows the donation addresses as QR codes (TekiliSupportView); nothing is paid and nothing is sent
 * inside the app. The Hevpar donation page is linked from there, the onion first, GitHub as the way without Tor.
 */
const val TEKILI_DONATE_ONION = "http://hevparu4mqbopmlxe5dme4neyxdvmrsxcgtrt6zteglqv2i7drwwg7id.onion/besdar.html"
const val TEKILI_DONATE_WEB = "https://hevpar.github.io/besdar.html"

/**
 * Round heart next to the Tor button in the chat list toolbar. Same IconButton (48 dp, round ripple), same icon size and
 * the same green the Tor button shows when connected, so both read as one pair. Opens the support page with the QR codes.
 */
@Composable
fun TekiliDonateButton() {
  val label = stringResource(MR.strings.tekili_support)
  IconButton(onClick = { openTekiliSupport() }, Modifier.tekiliTourAnchor(TekiliTourTarget.HEART)) {
    // the heart picture is a large bitmap; 22 dp like the shield of the Tor button, so both buttons are exactly 48 dp
    Icon(painterResource(MR.images.ic_heart), label, Modifier.size(22.dp), tint = TekiliGreen)
  }
}

fun openTekiliSupport() {
  ModalManager.start.showModalCloseable { _ -> TekiliSupportView() }
}
