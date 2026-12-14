package chat.simplex.common.views.newchat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ClipboardManager
import chat.simplex.common.platform.shareText
import chat.simplex.common.views.helpers.generalGetString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.platform.chatModel
import chat.simplex.common.platform.appPlatform
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.ModalManager
import chat.simplex.common.views.chatlist.TekiliTourTarget
import chat.simplex.common.views.chatlist.tekiliTourAnchor
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource

/*
 * Têkilî: the entry point for someone who sees the app for the first time.
 * Two clear ways, in everyday language: "Invite a friend" and "I received an invitation".
 */

/** Where someone without Têkilî gets the app; part of every invitation text. */
const val TEKILI_GITHUB_PAGE = "https://hevpar.github.io/tekili/"

/** Set before opening the invitation: the share window opens by itself as soon as the link exists. */
val tekiliShareInviteWhenReady = mutableStateOf(false)

/** Set before opening the invitation: the next link is made with a hidden (incognito) profile. */
var tekiliNextInviteIncognito: Boolean? = null

/** Android: the share window with the ready text (WhatsApp, Signal, SMS …); desktop: copies the text. */
fun tekiliShareInvitation(clipboard: ClipboardManager, link: String) {
  chatModel.controller.appPrefs.tekiliInvitedSomeone.set(true)
  clipboard.shareText(String.format(generalGetString(MR.strings.tekili_invite_share_text2), TEKILI_GITHUB_PAGE, link))
}

/** "Invite someone": makes a one-time link and opens the share window right away; the link also stays there as a QR code. */
fun tekiliInviteAndShare(incognito: Boolean = false) {
  tekiliNextInviteIncognito = if (incognito) true else null
  tekiliShareInviteWhenReady.value = true
  tekiliInviteFriend()
}

fun tekiliInviteFriend() {
  ModalManager.start.showModalCloseable { close ->
    NewChatView(chatModel.currentRemoteHost.value, NewChatOption.INVITE, close = close)
  }
}

fun tekiliOpenInvitation() {
  ModalManager.start.showModalCloseable { close ->
    NewChatView(chatModel.currentRemoteHost.value, NewChatOption.CONNECT, showQRCodeScanner = appPlatform.isAndroid, close = close)
  }
}

@Composable
private fun StartButtons() {
  Button(
    onClick = { tekiliInviteAndShare() },
    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
    shape = CircleShape, // Têkilî: buttons as pills
    elevation = null,
    colors = ButtonDefaults.buttonColors(backgroundColor = TekiliGreenDeep, contentColor = Color.White)
  ) {
    Icon(painterResource(MR.images.ic_person_add), null, Modifier.size(22.dp))
    Spacer(Modifier.width(10.dp))
    Text(stringResource(MR.strings.tekili_start_invite), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
  }
  Spacer(Modifier.height(10.dp))
  OutlinedButton(
    onClick = { tekiliOpenInvitation() },
    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
    shape = CircleShape, // Têkilî: buttons as pills
    border = BorderStroke(1.5.dp, tekiliTextGreen()),
    colors = ButtonDefaults.outlinedButtonColors(backgroundColor = Color.Transparent, contentColor = tekiliTextGreen())
  ) {
    Icon(painterResource(MR.images.ic_qr_code_scanner), null, Modifier.size(22.dp))
    Spacer(Modifier.width(10.dp))
    Text(stringResource(MR.strings.tekili_start_have_invitation), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
  }
}

/**
 * While there is no chat yet: one calm card in the middle. "No one here yet. Invite a friend", the sentence that Têkilî
 * has no phone numbers, and the same two ways as the + button.
 */
@Composable
fun TekiliStartPage() {
  Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center
  ) {
    Column(
      Modifier
        .widthIn(max = 460.dp)
        .fillMaxWidth()
        .tekiliTourAnchor(TekiliTourTarget.CHATS)
        .clip(RoundedCornerShape(24.dp))
        .background(MaterialTheme.colors.primary.copy(alpha = 0.07f))
        .padding(horizontal = 22.dp, vertical = 26.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      KilimEmblem(88.dp)
      Spacer(Modifier.height(18.dp))
      Text(
        stringResource(MR.strings.tekili_empty_title),
        Modifier.semantics { heading() },
        fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = MaterialTheme.colors.onBackground
      )
      Spacer(Modifier.height(6.dp))
      Text(
        stringResource(MR.strings.tekili_empty_text),
        fontSize = 17.sp, lineHeight = 23.sp, textAlign = TextAlign.Center, color = MaterialTheme.colors.onBackground
      )
      Spacer(Modifier.height(10.dp))
      Text(
        stringResource(MR.strings.tekili_no_number),
        fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, color = tekiliTextSoft()
      )
      Spacer(Modifier.height(22.dp))
      StartButtons()
    }
  }
}

/** Small card at the end of the chat list, until it is closed. */
@Composable
fun TekiliStartCard(onDismiss: () -> Unit) {
  Column(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(20.dp))
      .background(MaterialTheme.colors.primary.copy(alpha = 0.07f))
  ) {
    KilimDivider(color = TekiliGold, height = 7.dp)
    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          stringResource(MR.strings.tekili_start_card_title),
          Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = MaterialTheme.colors.onBackground
        )
        IconButton(onClick = onDismiss) {
          Icon(painterResource(MR.images.ic_close), stringResource(MR.strings.icon_descr_close_button), Modifier.size(20.dp), tint = MaterialTheme.colors.secondary)
        }
      }
      Spacer(Modifier.height(12.dp))
      StartButtons()
    }
  }
}
