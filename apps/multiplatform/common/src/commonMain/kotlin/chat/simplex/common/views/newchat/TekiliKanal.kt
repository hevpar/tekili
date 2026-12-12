package chat.simplex.common.views.newchat

import SectionBottomSpacer
import SectionItemView
import SectionTextFooter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.model.*
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.chat.group.GroupLinkView
import chat.simplex.common.views.chatlist.openGroupChat
import chat.simplex.common.views.chatlist.setGroupMembers
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.usersettings.*
import chat.simplex.common.views.*
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.*
import java.net.URI

/**
 * Têkilî channels. The channels of the original need the relays of its makers, so a Têkilî channel is a group whose
 * link gives the role "reader" (observer): whoever joins can only read; the owner and the authors the owner names
 * write. All of this runs on the owner's phone; nothing changes in the core and nothing is loaded from the internet.
 *
 * Limits, so that my server copes: [MAX_OWN] channels per profile and [MAX_SUBSCRIBERS] subscribers per channel.
 * When a member joins, the owner's app counts; at the limit it switches the channel link off and says so.
 */
object TekiliKanal {
  /** Own channels per chat profile. */
  const val MAX_OWN = 3
  /** Members per channel besides the owner (readers and authors). */
  const val MAX_SUBSCRIBERS = 250

  private const val SEP = ","

  /** Which of my groups are channels: "userId:groupId" entries in the app settings (only ids, no names or content). */
  private fun entries(): Set<String> =
    appPrefs.tekiliOwnChannels.get().orEmpty().split(SEP).filter { it.isNotBlank() }.toSet()

  private fun key(userId: Long, groupId: Long) = "$userId:$groupId"

  fun remember(userId: Long, groupId: Long) {
    appPrefs.tekiliOwnChannels.set((entries() + key(userId, groupId)).joinToString(SEP))
  }

  fun isOwnChannel(userId: Long?, groupId: Long): Boolean = userId != null && key(userId, groupId) in entries()

  /** Number of channels this profile still owns (deleted or left channels no longer count). */
  fun ownCount(chatModel: ChatModel): Int {
    val userId = chatModel.currentUser.value?.userId ?: return 0
    val mine = entries().filter { it.startsWith("$userId:") }.mapNotNull { it.substringAfter(':').toLongOrNull() }.toSet()
    return chatModel.chats.value.count { c ->
      val g = (c.chatInfo as? ChatInfo.Group)?.groupInfo
      g != null && g.groupId in mine && g.membership.memberRole == GroupMemberRole.Owner && g.membership.memberCurrent
    }
  }

  /** Members that count towards the limit: everyone besides me who is in the channel or on the way in. */
  fun countsTowardsLimit(members: List<GroupMember>): Int =
    members.count { it.memberCurrentOrPending || it.memberStatus == GroupMemberStatus.MemInvited }

  fun isFull(memberCount: Int): Boolean = memberCount >= MAX_SUBSCRIBERS

  private val checking = mutableSetOf<Long>()

  /**
   * Called on the owner's phone when a member joins one of my groups. For a Têkilî channel at the limit the channel link
   * is deleted (nobody else can join with it) and a hint is shown.
   */
  fun onMemberJoined(rhId: Long?, user: UserLike, groupInfo: GroupInfo) {
    if (!isOwnChannel(user.userId, groupInfo.groupId) || groupInfo.membership.memberRole != GroupMemberRole.Owner) return
    synchronized(checking) { if (!checking.add(groupInfo.groupId)) return }
    withBGApi {
      try {
        val members = ChatController.apiListMembers(rhId, groupInfo.groupId)
        if (!isFull(countsTowardsLimit(members))) return@withBGApi
        ChatController.apiGetGroupLink(rhId, groupInfo.groupId) ?: return@withBGApi
        if (ChatController.apiDeleteGroupLink(rhId, groupInfo.groupId)) {
          withContext(Dispatchers.Main) { showFullAlert(groupInfo.displayName) }
        }
      } finally {
        synchronized(checking) { checking.remove(groupInfo.groupId) }
      }
    }
  }

  fun showFullAlert(name: String) {
    AlertManager.shared.showAlertDialogButtonsColumn(
      title = generalGetString(MR.strings.tekili_channel_full_title),
      text = String.format(generalGetString(MR.strings.tekili_channel_full_text), name, MAX_SUBSCRIBERS),
      parseHtml = false,
      buttons = {
        Column {
          AlertButton(generalGetString(MR.strings.tekili_channel_bigger)) { showBiggerChannels() }
          AlertButton(generalGetString(MR.strings.ok)) {}
        }
      }
    )
  }

  fun showLimitAlert() {
    AlertManager.shared.showAlertDialogButtonsColumn(
      title = generalGetString(MR.strings.tekili_channel_limit_title),
      text = String.format(generalGetString(MR.strings.tekili_channel_limit_text), MAX_OWN),
      buttons = {
        Column {
          AlertButton(generalGetString(MR.strings.tekili_channel_bigger)) { showBiggerChannels() }
          AlertButton(generalGetString(MR.strings.ok)) {}
        }
      }
    )
  }

  fun showBiggerChannels() {
    ModalManager.start.showModalCloseable { _ -> TekiliBiggerChannelsView() }
  }

  /** "+" menu → new channel: the limit of own channels is checked first. */
  fun openNew(chatModel: ChatModel, closeAll: () -> Unit) {
    if (ownCount(chatModel) >= MAX_OWN) {
      showLimitAlert()
      return
    }
    ModalManager.start.showCustomModal { close -> AddTekiliChannelView(chatModel, chatModel.currentRemoteHost.value, close, closeAll) }
  }

  @Composable
  private fun AlertButton(text: String, action: () -> Unit) {
    SectionItemView({
      AlertManager.shared.hideAlert()
      action()
    }) {
      Text(text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colors.primary)
    }
  }
}

private const val MAX_DESCRIPTION_BYTES = 1200

@Composable
fun AddTekiliChannelView(chatModel: ChatModel, rh: RemoteHostInfo?, close: () -> Unit, closeAll: () -> Unit) {
  val rhId = rh?.remoteHostId
  val view = LocalMultiplatformView()
  val inProgress = remember { mutableStateOf(false) }
  val bottomSheetModalState = rememberModalBottomSheetState(initialValue = ModalBottomSheetValue.Hidden)
  val scope = rememberCoroutineScope()
  val displayName = rememberSaveable { mutableStateOf("") }
  val description = rememberSaveable { mutableStateOf("") }
  val chosenImage = rememberSaveable { mutableStateOf<URI?>(null) }
  val profileImage = rememberSaveable { mutableStateOf<String?>(null) }
  val focusRequester = remember { FocusRequester() }

  fun create() {
    if (inProgress.value) return
    inProgress.value = true
    hideKeyboard(view)
    val userId = chatModel.currentUser.value?.userId
    withBGApi {
      val profile = GroupProfile(
        displayName = displayName.value.trim(),
        fullName = "",
        shortDescr = null,
        description = description.value.trim().ifEmpty { null },
        image = profileImage.value,
        // readers see the recent posts when they join; they cannot write to each other privately
        groupPreferences = GroupPreferences(
          history = GroupPreference(GroupFeatureEnabled.ON),
          directMessages = RoleGroupPreference(GroupFeatureEnabled.OFF),
          reactions = GroupPreference(GroupFeatureEnabled.ON)
        )
      )
      val groupInfo = chatModel.controller.apiNewGroup(rhId, incognito = false, profile)
      if (groupInfo == null) {
        inProgress.value = false
        return@withBGApi
      }
      if (userId != null) TekiliKanal.remember(userId, groupInfo.groupId)
      // the channel link gives the role "reader" right from the start
      val link = chatModel.controller.apiCreateGroupLink(rhId, groupInfo.groupId, GroupMemberRole.Observer)
      withContext(Dispatchers.Main) {
        chatModel.chatsContext.updateGroup(rhId = rhId, groupInfo)
        openGroupChat(rhId, groupInfo.groupId)
      }
      setGroupMembers(rhId, groupInfo, chatModel)
      closeAll.invoke()
      ModalManager.end.showModalCloseable(showClose = true, cardScreen = true) { closeLink ->
        GroupLinkView(chatModel, rhId, groupInfo, groupLink = link, onGroupLinkUpdated = null, creatingGroup = true, close = closeLink)
      }
    }
  }

  ModalBottomSheetLayout(
    scrimColor = Color.Black.copy(alpha = 0.12F),
    modifier = Modifier.imePadding(),
    sheetContent = {
      GetImageBottomSheet(
        chosenImage,
        onImageChange = { bitmap -> profileImage.value = resizeImageToStrSize(cropToSquare(bitmap), maxDataSize = 12500) },
        hideBottomSheet = { scope.launch { bottomSheetModalState.hide() } }
      )
    },
    sheetState = bottomSheetModalState,
    sheetShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
  ) {
    ModalView(close = close) {
      ColumnWithScrollBar {
        AppBarTitle(stringResource(MR.strings.tekili_channel_new), hostDevice(rhId), bottomPadding = DEFAULT_PADDING_HALF)
        Text(
          String.format(stringResource(MR.strings.tekili_channel_new_desc), TekiliKanal.MAX_SUBSCRIBERS),
          Modifier.padding(horizontal = DEFAULT_PADDING).padding(bottom = DEFAULT_PADDING_HALF),
          color = MaterialTheme.colors.secondary,
          lineHeight = 21.sp
        )
        Row(Modifier.fillMaxWidth().padding(vertical = DEFAULT_PADDING_HALF), horizontalArrangement = Arrangement.Center) {
          Box(contentAlignment = Alignment.TopEnd) {
            Box(contentAlignment = Alignment.Center) {
              ProfileImage(128.dp, image = profileImage.value, icon = MR.images.ic_bigtop_updates)
              EditImageButton { scope.launch { bottomSheetModalState.show() } }
            }
            if (profileImage.value != null) {
              DeleteImageButton { profileImage.value = null }
            }
          }
        }
        Row(Modifier.padding(start = DEFAULT_PADDING, end = DEFAULT_PADDING, bottom = DEFAULT_PADDING_HALF).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(stringResource(MR.strings.tekili_channel_name), fontSize = 16.sp)
          if (!isValidDisplayName(displayName.value.trim())) {
            Spacer(Modifier.size(DEFAULT_PADDING_HALF))
            IconButton({ showInvalidNameAlert(mkValidName(displayName.value.trim()), displayName) }, Modifier.size(20.dp)) {
              Icon(painterResource(MR.images.ic_info), null, tint = MaterialTheme.colors.error)
            }
          }
        }
        Box(Modifier.padding(horizontal = DEFAULT_PADDING)) {
          ProfileNameField(displayName, "", { isValidDisplayName(it.trim()) }, focusRequester)
        }
        Spacer(Modifier.height(DEFAULT_PADDING))
        Text(
          stringResource(MR.strings.tekili_channel_description),
          Modifier.padding(start = DEFAULT_PADDING, end = DEFAULT_PADDING, bottom = DEFAULT_PADDING_HALF),
          fontSize = 16.sp
        )
        val descriptionFits = chatJsonLength(description.value) <= MAX_DESCRIPTION_BYTES
        TextEditor(description, Modifier.height(120.dp), stringResource(MR.strings.tekili_channel_description_hint), isValid = { chatJsonLength(it) <= MAX_DESCRIPTION_BYTES })
        if (!descriptionFits) {
          SectionTextFooter(generalGetString(MR.strings.message_too_large), color = Color.Red)
        }
        Spacer(Modifier.height(DEFAULT_PADDING))
        SettingsActionItem(
          painterResource(MR.images.ic_check),
          stringResource(MR.strings.tekili_channel_create),
          click = ::create,
          textColor = MaterialTheme.colors.primary,
          iconColor = MaterialTheme.colors.primary,
          disabled = !canCreateProfile(displayName.value) || !descriptionFits || inProgress.value
        )
        SettingsActionItem(
          painterResource(MR.images.ic_info),
          stringResource(MR.strings.tekili_channel_bigger),
          click = { TekiliKanal.showBiggerChannels() },
          textColor = MaterialTheme.colors.primary,
          iconColor = MaterialTheme.colors.secondary
        )
        SectionTextFooter(String.format(stringResource(MR.strings.tekili_channel_limits_footer), TekiliKanal.MAX_OWN, TekiliKanal.MAX_SUBSCRIBERS))
        SectionBottomSpacer()
        LaunchedEffect(Unit) {
          delay(1000)
          focusRequester.requestFocus()
        }
      }
    }
  }
}

/**
 * "Bigger channels": what comes later. The support button is visible but switched off; there is no way to pay and
 * nothing is loaded from the internet.
 */
@Composable
fun TekiliBiggerChannelsView() {
  ColumnWithScrollBar(Modifier.padding(horizontal = DEFAULT_PADDING)) {
    AppBarTitle(stringResource(MR.strings.tekili_channel_bigger), withPadding = false)
    Text(
      String.format(stringResource(MR.strings.tekili_channel_bigger_text), TekiliKanal.MAX_OWN, TekiliKanal.MAX_SUBSCRIBERS),
      lineHeight = 22.sp
    )
    Spacer(Modifier.height(DEFAULT_PADDING * 1.5f))
    Button(
      onClick = {},
      enabled = false,
      shape = CircleShape,
      elevation = null,
      modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    ) {
      Text(stringResource(MR.strings.tekili_channel_support_button), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
    Spacer(Modifier.height(DEFAULT_PADDING_HALF))
    Text(
      stringResource(MR.strings.tekili_channel_support_wip),
      Modifier.fillMaxWidth(),
      color = MaterialTheme.colors.secondary,
      textAlign = TextAlign.Center,
      fontSize = 14.sp
    )
    SectionBottomSpacer()
  }
}

/** Instead of the message field: whoever only reads (role "reader") sees this line and no field to type in. */
@Composable
fun TekiliReaderBar() {
  Row(
    Modifier
      .fillMaxWidth()
      .heightIn(min = 56.dp)
      .padding(horizontal = DEFAULT_PADDING, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.Center
  ) {
    Box(
      Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colors.primary.copy(alpha = 0.13f)),
      contentAlignment = Alignment.Center
    ) {
      Icon(painterResource(MR.images.ic_visibility), null, Modifier.size(18.dp), tint = MaterialTheme.colors.primary)
    }
    Spacer(Modifier.width(12.dp))
    Text(
      stringResource(MR.strings.tekili_channel_reader_hint),
      color = MaterialTheme.colors.secondary,
      fontSize = 15.sp,
      lineHeight = 20.sp
    )
  }
}
