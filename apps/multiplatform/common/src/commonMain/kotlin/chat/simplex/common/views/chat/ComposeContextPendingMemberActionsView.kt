package chat.simplex.common.views.chat

import SectionItemView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import chat.simplex.common.model.*
import chat.simplex.common.platform.chatModel
import chat.simplex.common.views.chat.group.removeMember
import chat.simplex.common.views.chat.group.removeMemberDialog
import chat.simplex.common.views.helpers.*
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.stringResource
import chat.simplex.common.views.newchat.TekiliKanal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ComposeContextPendingMemberActionsView(
  rhId: Long?,
  groupInfo: GroupInfo,
  member: GroupMember
) {
  Column(
    Modifier
      .height(60.dp)
      .background(MaterialTheme.colors.surface)
  ) {
    Divider()

    Row(
      Modifier
        .fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
      Column(
        Modifier
          .fillMaxWidth()
          .fillMaxHeight()
          .weight(1F)
          .clickable {
            rejectMemberDialog(rhId, groupInfo, member, chatModel, close = { ModalManager.end.closeModal() })
          },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        Text(stringResource(MR.strings.reject_pending_member_button), color = Color.Red)
      }

      Column(
        Modifier
          .fillMaxWidth()
          .fillMaxHeight()
          .weight(1F)
          .clickable {
            acceptMemberDialog(rhId, groupInfo, member, close = { ModalManager.end.closeModal() })
          },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        Text(stringResource(MR.strings.accept_pending_member_button), color = MaterialTheme.colors.primary)
      }
    }
  }
}

fun rejectMemberDialog(rhId: Long?, groupInfo: GroupInfo, member: GroupMember, chatModel: ChatModel, close: (() -> Unit)? = null) {
  AlertManager.shared.showAlertDialog(
    title = generalGetString(MR.strings.reject_pending_member_alert_title),
    confirmText = generalGetString(MR.strings.reject_pending_member_button),
    onConfirm = {
      removeMember(rhId, groupInfo, member, withMessages = false, chatModel, close)
    },
    destructive = true,
  )
}

fun acceptMemberDialog(rhId: Long?, groupInfo: GroupInfo, member: GroupMember, close: (() -> Unit)? = null) {
  AlertManager.shared.showAlertDialogButtonsColumn(
    title = generalGetString(MR.strings.accept_pending_member_alert_title),
    text = generalGetString(MR.strings.accept_pending_member_alert_question),
    buttons = {
      Column {
        // Accept as member (Têkilî: not offered in an own channel, there everyone joins as a reader)
        if (!TekiliKanal.isOwnChannel(chatModel.currentUser.value?.userId, groupInfo.groupId)) SectionItemView({
          AlertManager.shared.hideAlert()
          acceptMember(rhId, groupInfo, member, GroupMemberRole.Member, close)
        }) {
          Text(generalGetString(MR.strings.accept_pending_member_alert_confirmation_as_member), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colors.primary)
        }
        // Accept as observer
        SectionItemView({
          AlertManager.shared.hideAlert()
          acceptMember(rhId, groupInfo, member, GroupMemberRole.Observer, close)
        }) {
          // Têkilî: in a channel the reader role is called subscriber
          val asObserver = if (TekiliKanal.isChannel(groupInfo)) MR.strings.tekili_accept_as_subscriber else MR.strings.accept_pending_member_alert_confirmation_as_observer
          Text(generalGetString(asObserver), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colors.primary)
        }
        // Cancel
        SectionItemView({
          AlertManager.shared.hideAlert()
        }) {
          Text(stringResource(MR.strings.cancel_verb), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colors.primary)
        }
      }
    }
  )
}

private fun acceptMember(rhId: Long?, groupInfo: GroupInfo, member: GroupMember, role: GroupMemberRole, close: (() -> Unit)?) {
  withBGApi {
    // Têkilî: in an own channel only as a reader and only with a free place (TekiliKanal)
    val r = TekiliKanal.acceptMember(rhId, groupInfo, member, role)
    if (r != null) {
      withContext(Dispatchers.Main) {
        chatModel.chatsContext.upsertGroupMember(rhId, r.first, r.second)
        chatModel.chatsContext.updateGroup(rhId, r.first)
      }
    }
    close?.invoke()
  }
}
