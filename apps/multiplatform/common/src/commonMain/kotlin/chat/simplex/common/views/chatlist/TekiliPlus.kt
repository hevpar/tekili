package chat.simplex.common.views.chatlist

import SectionBottomSpacer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.*
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.newchat.*
import chat.simplex.common.views.usersettings.UserAddressView
import chat.simplex.common.views.usersettings.UserProfileView
import chat.simplex.res.*
import dev.icerock.moko.resources.StringResource
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource

/*
 * Têkilî: the + button for people coming from other messengers. Two large choices ("Invite someone", "I have an invitation")
 * and one sentence why: Têkilî has no phone numbers. Under "More" wait a group, a channel and the own address, each with
 * one sentence, and the archived contacts when there are any (the search of the chat list leaves them out). A hidden
 * profile is chosen in the invitation itself.
 */

fun showTekiliPlus(oneHandUI: State<Boolean>) {
  ModalManager.start.closeModals()
  ModalManager.end.closeModals()
  ModalManager.start.showModalCloseable { close -> TekiliPlusView(oneHandUI, close) }
}

@Composable
internal fun TekiliPlusView(oneHandUI: State<Boolean>, close: () -> Unit, moreOpen: Boolean = false) {
  var more by rememberSaveable { mutableStateOf(moreOpen) }
  val closeAll = { ModalManager.start.closeModals() }
  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.new_chat))
    Column(Modifier.padding(horizontal = DEFAULT_PADDING)) {
      Text(stringResource(MR.strings.tekili_no_number), fontSize = 16.sp, lineHeight = 23.sp, color = tekiliTextSoft())
      Spacer(Modifier.height(18.dp))
      BigChoice(
        painterResource(MR.images.ic_person_add), stringResource(MR.strings.tekili_start_invite), stringResource(MR.strings.tekili_plus_invite_desc),
        filled = true
      ) { close(); tekiliInviteAndShare() }
      Spacer(Modifier.height(12.dp))
      BigChoice(
        painterResource(MR.images.ic_qr_code_scanner), stringResource(MR.strings.tekili_start_have_invitation), stringResource(MR.strings.tekili_new_join_desc),
        filled = false
      ) { close(); tekiliOpenInvitation() }
      Spacer(Modifier.height(24.dp))
      val moreLabel = stringResource(MR.strings.tekili_plus_more)
      Row(
        Modifier
          .fillMaxWidth()
          .clip(CircleShape)
          .clickable(role = Role.Button) { more = !more }
          .heightIn(min = 48.dp)
          .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(moreLabel, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = tekiliTextGreen())
        Icon(painterResource(MR.images.ic_keyboard_arrow_down), null, Modifier.rotate(if (more) 180f else 0f), tint = tekiliTextGreen())
      }
    }
    if (more) {
      // Têkilî: three clear things, each with one sentence: a group, a channel, my address
      MoreRow(painterResource(MR.images.ic_group), stringResource(MR.strings.chat_banner_group), stringResource(MR.strings.tekili_plus_group_desc)) {
        ModalManager.start.showCustomModal { c -> AddGroupView(chatModel, chatModel.currentRemoteHost.value, c, closeAll) }
      }
      MoreRow(painterResource(MR.images.ic_bigtop_updates), stringResource(MR.strings.chat_banner_channel), stringResource(MR.strings.tekili_plus_channel_desc)) {
        if (TEKILI_SHOW_SIMPLEX_EXTRAS) {
          ModalManager.start.showCustomModal { c -> AddChannelView(chatModel, chatModel.currentRemoteHost.value, c, closeAll) }
        } else {
          TekiliKanal.openNew(chatModel, closeAll)
        }
      }
      MoreRow(painterResource(MR.images.ic_qr_code), stringResource(MR.strings.your_simplex_contact_address), stringResource(MR.strings.tekili_plus_address_desc)) {
        val user = chatModel.currentUser.value ?: return@MoreRow
        ModalManager.start.showModalCloseable { c -> UserAddressView(chatModel, shareViaProfile = user.addressShared, close = c) }
      }
      if (hasDeletedContacts(chatModel.chats.value)) {
        MoreRow(painterResource(MR.images.ic_inventory_2), stringResource(MR.strings.deleted_chats)) {
          showDeletedContacts(chatModel.currentRemoteHost.value, oneHandUI)
        }
      }
    }
    SectionBottomSpacer()
  }
}

@Composable
private fun BigChoice(icon: Painter, title: String, desc: String, filled: Boolean, onClick: () -> Unit) {
  val green = tekiliTextGreen()
  Row(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(22.dp))
      .then(if (filled) Modifier.background(TekiliGreenDeep) else Modifier.border(BorderStroke(1.5.dp, green), RoundedCornerShape(22.dp)))
      .clickable(role = Role.Button, onClick = onClick)
      .heightIn(min = 76.dp)
      .padding(horizontal = 18.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    val fg = if (filled) Color.White else green
    Box(
      Modifier.size(44.dp).background(if (filled) Color.White.copy(alpha = 0.16f) else green.copy(alpha = 0.12f), CircleShape),
      contentAlignment = Alignment.Center
    ) {
      Icon(icon, null, Modifier.size(24.dp), tint = fg)
    }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 23.sp, color = fg)
      Spacer(Modifier.height(2.dp))
      Text(desc, fontSize = 14.sp, lineHeight = 19.sp, color = if (filled) Color.White.copy(alpha = 0.88f) else MaterialTheme.colors.onBackground.copy(alpha = 0.72f))
    }
  }
}

@Composable
private fun MoreRow(icon: Painter, title: String, desc: String? = null, onClick: () -> Unit) {
  Row(
    Modifier
      .fillMaxWidth()
      .clickable(role = Role.Button, onClick = onClick)
      .heightIn(min = 56.dp)
      .padding(horizontal = DEFAULT_PADDING + 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(icon, null, tint = MaterialTheme.colors.secondary)
    Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
      Text(title, fontSize = 16.sp, color = MaterialTheme.colors.onBackground)
      if (desc != null) Text(desc, fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colors.secondary)
    }
  }
}

/**
 * Card "First steps x/3" at the top of the chat list: invite someone, send the first message, set a profile picture.
 * The ticks come from the real state; the card goes once everything is done or when it is tapped away (saved).
 */
@Composable
fun tekiliFirstStepsState(): Triple<Boolean, Boolean, Boolean>? {
  val hidden by remember { appPrefs.tekiliFirstStepsHidden.state }
  if (hidden) return null
  val invitedPref by remember { appPrefs.tekiliInvitedSomeone.state }
  val sentPref by remember { appPrefs.tekiliFirstMessageSent.state }
  val chats = chatModel.chats.value
  val invited = invitedPref || chats.any { c ->
    val i = c.chatInfo
    i is ChatInfo.ContactConnection || (i is ChatInfo.Direct && !i.contact.isContactCard && !TekiliCleanup.isSimplexTeamChat(c))
  }
  val sent = sentPref || chats.any { c ->
    c.chatInfo !is ChatInfo.Local && c.chatItems.any { it.chatDir is CIDirection.DirectSnd || it.chatDir is CIDirection.GroupSnd }
  }
  val photo = chatModel.currentUser.value?.profile?.image != null
  if (invited && sent && photo) return null
  return Triple(invited, sent, photo)
}

@Composable
fun TekiliFirstStepsCard(state: Triple<Boolean, Boolean, Boolean>) {
  val (invited, sent, photo) = state
  val count = listOf(invited, sent, photo).count { it }
  Column(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(20.dp))
      .background(MaterialTheme.colors.primary.copy(alpha = 0.07f))
      .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 10.dp)
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        String.format(stringResource(MR.strings.tekili_steps_title), count, 3),
        Modifier.weight(1f).semantics { heading() },
        fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = MaterialTheme.colors.onBackground
      )
      IconButton(onClick = { appPrefs.tekiliFirstStepsHidden.set(true) }) {
        Icon(painterResource(MR.images.ic_close), stringResource(MR.strings.tekili_steps_hide), Modifier.size(20.dp), tint = MaterialTheme.colors.secondary)
      }
    }
    StepRow(invited, MR.strings.tekili_start_invite) { tekiliInviteAndShare() }
    StepRow(sent, MR.strings.tekili_steps_message) {
      // the first message goes to someone already connected; without anyone, inviting comes first
      val target = chatModel.chats.value.firstOrNull { it.chatInfo is ChatInfo.Direct && it.chatInfo.ready && !TekiliCleanup.isSimplexTeamChat(it) }
      if (target != null) withBGApi { openChat(secondaryChatsCtx = null, chatModel.remoteHostId(), target.chatInfo) } else tekiliInviteAndShare()
    }
    StepRow(photo, MR.strings.tekili_steps_photo) {
      if (chatModel.currentUser.value == null) return@StepRow
      ModalManager.start.showModalCloseable { c -> UserProfileView(chatModel, c) }
    }
  }
}

@Composable
private fun StepRow(done: Boolean, text: StringResource, onClick: () -> Unit) {
  val label = stringResource(text)
  val doneText = stringResource(MR.strings.tekili_bgs_done)
  Row(
    Modifier
      .fillMaxWidth()
      .clip(RoundedCornerShape(14.dp))
      .clickable(enabled = !done, role = Role.Button, onClick = onClick)
      .semantics(mergeDescendants = true) { if (done) stateDescription = doneText }
      .heightIn(min = 44.dp)
      .padding(end = 12.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(
      painterResource(if (done) MR.images.ic_check_circle_filled else MR.images.ic_radio_button_unchecked),
      null, Modifier.size(22.dp), tint = if (done) TekiliGreen else MaterialTheme.colors.secondary
    )
    Spacer(Modifier.width(12.dp))
    Text(
      label, fontSize = 15.sp,
      color = if (done) MaterialTheme.colors.secondary else MaterialTheme.colors.onBackground,
      fontWeight = if (done) FontWeight.Normal else FontWeight.Medium
    )
  }
}
