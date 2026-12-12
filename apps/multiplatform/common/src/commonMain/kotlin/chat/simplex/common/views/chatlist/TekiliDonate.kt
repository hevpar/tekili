package chat.simplex.common.views.chatlist

import SectionItemView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.platform.tekiliOpenInTorBrowser
import chat.simplex.common.ui.theme.tekiliTextGreen
import chat.simplex.common.platform.windowWidth
import chat.simplex.common.views.helpers.*
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource

/*
 * Donations: the app only opens the Hevpar page, there is no way to pay inside the app and the app itself sends nothing.
 * First way: the onion page in Tor Browser. Second way: the same page on GitHub, without Tor.
 */
const val TEKILI_DONATE_ONION = "http://hevparu4mqbopmlxe5dme4neyxdvmrsxcgtrt6zteglqv2i7drwwg7id.onion/besdar.html"
const val TEKILI_DONATE_WEB = "https://hevpar.github.io/besdar.html"

// below this window width only the heart shows, so the title and the Tor line keep their room
private val DONATE_LABEL_MIN_WIDTH = 400.dp

/**
 * Calm pill next to the chat list title: heart and "Piştgirî"; on narrow phones only the heart.
 * It sits level with the word "Têkilî", so the centred Tor line below the title can run under it without touching it.
 */
@Composable
fun TekiliDonateButton() {
  val label = stringResource(MR.strings.tekili_donate)
  val withLabel = windowWidth() >= DONATE_LABEL_MIN_WIDTH
  val green = tekiliTextGreen()
  Box(Modifier.height(48.dp * fontSizeSqrtMultiplier).padding(horizontal = 2.dp), contentAlignment = Alignment.TopCenter) {
    Row(
      Modifier
        .padding(top = 2.dp * fontSizeSqrtMultiplier)
        .clip(CircleShape)
        .background(MaterialTheme.colors.primary.copy(alpha = 0.12f))
        .clickable { showTekiliDonate() }
        .clearAndSetSemantics { contentDescription = label; role = Role.Button }
        .heightIn(min = 28.dp * fontSizeSqrtMultiplier)
        .padding(horizontal = if (withLabel) 11.dp else 8.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Icon(painterResource(MR.images.ic_heart), null, Modifier.size(15.dp), tint = green)
      if (withLabel) {
        Spacer(Modifier.width(5.dp))
        Text(label, color = green, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
      }
    }
  }
}

fun showTekiliDonate() {
  AlertManager.shared.showAlertDialogButtonsColumn(
    title = generalGetString(MR.strings.tekili_donate_title),
    text = generalGetString(MR.strings.tekili_donate_text),
    buttons = {
      Column {
        DonateWay(generalGetString(MR.strings.tekili_donate_tor)) {
          if (!tekiliOpenInTorBrowser(TEKILI_DONATE_ONION)) {
            AlertManager.shared.showAlertMsg(generalGetString(MR.strings.tekili_donate_title), generalGetString(MR.strings.tekili_donate_no_tor_browser))
          }
        }
        val uriHandler = LocalUriHandler.current
        DonateWay(generalGetString(MR.strings.tekili_donate_github), generalGetString(MR.strings.tekili_donate_github_hint)) {
          uriHandler.openUriCatching(TEKILI_DONATE_WEB)
        }
        DonateWay(generalGetString(MR.strings.tekili_lock_later), color = MaterialTheme.colors.secondary) {}
      }
    }
  )
}

@Composable
private fun DonateWay(text: String, hint: String? = null, color: androidx.compose.ui.graphics.Color = MaterialTheme.colors.primary, action: () -> Unit) {
  SectionItemView({
    AlertManager.shared.hideAlert()
    action()
  }, minHeight = if (hint != null) 64.dp else 50.dp) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = color)
      if (hint != null) {
        Text(hint, Modifier.fillMaxWidth().padding(top = 2.dp), textAlign = TextAlign.Center, color = MaterialTheme.colors.secondary, fontSize = 12.sp, lineHeight = 15.sp)
      }
    }
  }
}
