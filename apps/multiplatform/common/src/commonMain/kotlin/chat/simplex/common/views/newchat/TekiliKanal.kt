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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI

/**
 * Têkilî channels. The channels of the original need the relays of its makers, so a Têkilî channel is a group whose
 * link gives the role "reader" (observer): whoever joins can only read; the owner and the authors the owner names
 * write. All of this runs on the owner's phone; nothing changes in the core and nothing is loaded from the internet.
 *
 * Limits, so that my server copes: [MAX_OWN] channels per profile and [MAX_SUBSCRIBERS] people per channel, the owner
 * included. A channel asks for review of every new member (memberAdmission "all", a setting the core already has), switched
 * on when the channel is made and again whenever the profile becomes active; it cannot be switched off. Whoever joins
 * with the link waits until the owner's app has counted: with a free place the member is let in as a reader, otherwise
 * turned away. Direct invitations are counted the same way before they are sent. Counting and letting in run one after
 * the other per channel, each decision on a fresh count. When the members cannot be read, the channel counts as full.
 * At the limit the link goes off.
 *
 * Known limit: these rules live in the app of the owner who made the channel. Another admin or a changed program can get
 * round them, because the core stays unchanged.
 */
object TekiliKanal {
  /** Own channels per chat profile. */
  const val MAX_OWN = 3
  /** People per channel in all: the owner, readers, authors and open invitations. */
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

  /**
   * Mark of a Têkilî channel in the group profile, so that the readers see a channel as well, not a group. It rides in
   * the field "chatLayout", which the core already stores, sends with the profile and keeps for values it does not know;
   * the app ignores unknown values there, so nobody sees it. Older apps without the field simply see a group.
   */
  const val CHANNEL_MARK = "tekili-channel"

  fun hasMark(profile: GroupProfile): Boolean = (profile.chatLayout as? ChatLayoutMode.Unknown)?.type == CHANNEL_MARK

  private fun withMark(profile: GroupProfile): GroupProfile =
    if (hasMark(profile)) profile else profile.copy(chatLayout = ChatLayoutMode.Unknown(CHANNEL_MARK))

  /**
   * Whether words and icons show this group as a channel: an own channel, a group with the channel mark from its owner,
   * or a channel of the original. Only for what people see; the rules of [TekiliKanal] stay with the owner's record.
   */
  fun isChannel(groupInfo: GroupInfo?): Boolean =
    groupInfo != null && (groupInfo.useRelays || groupInfo.groupProfile.isChannel || hasMark(groupInfo.groupProfile) ||
      isOwnChannel(ChatModel.currentUser.value?.userId, groupInfo.groupId))

  private fun isOwnChannelOfCurrentUser(groupId: Long): Boolean = isOwnChannel(ChatModel.currentUser.value?.userId, groupId)

  /** The link of an own channel only ever gives the role "reader", whatever was asked for. */
  fun linkRole(groupId: Long, wanted: GroupMemberRole): GroupMemberRole =
    if (isOwnChannelOfCurrentUser(groupId)) GroupMemberRole.Observer else wanted

  private fun ownGroupIds(userId: Long): Set<Long> =
    entries().filter { it.startsWith("$userId:") }.mapNotNull { it.substringAfter(':').toLongOrNull() }.toSet()

  /** Number of channels this profile still owns (deleted or left channels no longer count). */
  fun ownCount(chatModel: ChatModel, userId: Long? = chatModel.currentUser.value?.userId): Int {
    if (userId == null) return 0
    val mine = ownGroupIds(userId)
    return chatModel.chats.value.count { c ->
      val g = (c.chatInfo as? ChatInfo.Group)?.groupInfo
      g != null && g.groupId in mine && g.membership.memberRole == GroupMemberRole.Owner && g.membership.memberCurrent
    }
  }

  /**
   * Does a member with this status hold a place? Members in the channel, invited ones and accepted ones on the way in do.
   * Whoever still waits for review does not yet: each of them is counted when the owner's app gets to them.
   */
  fun takesPlace(status: GroupMemberStatus): Boolean = when (status) {
    GroupMemberStatus.MemInvited,
    GroupMemberStatus.MemIntroduced,
    GroupMemberStatus.MemIntroInvited,
    GroupMemberStatus.MemAccepted,
    GroupMemberStatus.MemAnnounced,
    GroupMemberStatus.MemConnected,
    GroupMemberStatus.MemComplete,
    GroupMemberStatus.MemCreator -> true
    GroupMemberStatus.MemRejected,
    GroupMemberStatus.MemRemoved,
    GroupMemberStatus.MemLeft,
    GroupMemberStatus.MemGroupDeleted,
    GroupMemberStatus.MemUnknown,
    GroupMemberStatus.MemPendingApproval,
    GroupMemberStatus.MemPendingReview -> false
  }

  /** Places taken by members (the owner is not in the member list), or null when the members could not be read. */
  fun takenPlaces(statuses: List<GroupMemberStatus>?): Int? = statuses?.count { takesPlace(it) }

  /** Free places; the owner holds one of them. Unknown occupancy (null) counts as full, never as empty. */
  fun freePlaces(taken: Int?): Int = if (taken == null) 0 else (MAX_SUBSCRIBERS - 1 - taken).coerceAtLeast(0)

  fun isFull(taken: Int?): Boolean = freePlaces(taken) == 0

  private val groupLocks = HashMap<Long, Mutex>()
  private val profileLocks = HashMap<Long, Mutex>()
  private fun groupLock(groupId: Long): Mutex = synchronized(groupLocks) { groupLocks.getOrPut(groupId) { Mutex() } }
  private fun profileLock(userId: Long): Mutex = synchronized(profileLocks) { profileLocks.getOrPut(userId) { Mutex() } }

  /** Places taken in one of my channels right now, null when the members cannot be read. Call under [groupLock]. */
  private suspend fun countTaken(rhId: Long?, groupId: Long): Int? =
    takenPlaces(ChatController.apiListMembersOrNull(rhId, groupId)?.map { it.memberStatus })

  /** Deletes the channel link if there is one. True when a link was switched off. Call under [groupLock]. */
  private suspend fun switchLinkOff(rhId: Long?, groupId: Long): Boolean {
    ChatController.apiGetGroupLink(rhId, groupId) ?: return false
    return ChatController.apiDeleteGroupLink(rhId, groupId)
  }

  private suspend fun showFullAlertOnMain(groupInfo: GroupInfo, taken: Int?) {
    withContext(Dispatchers.Main) {
      if (taken == null) showCountFailedAlert(groupInfo.displayName) else showFullAlert(groupInfo.displayName)
    }
  }

  /**
   * Called on the owner's phone when a member joins or connects in one of my groups. For a Têkilî channel every member
   * waiting for review is counted and let in as a reader while there is room, otherwise turned away; at the limit the
   * channel link goes off. Channels made before the review existed get it switched on here.
   */
  fun onMemberJoined(rhId: Long?, user: UserLike, groupInfo: GroupInfo) {
    if (!isOwnChannel(user.userId, groupInfo.groupId) || groupInfo.membership.memberRole != GroupMemberRole.Owner) return
    // commands work on the active profile; members of a channel of another profile wait until its next event there
    if (ChatModel.currentUser.value?.userId != user.userId) return
    withBGApi { admitWaiting(rhId, groupInfo) }
  }

  private suspend fun admitWaiting(rhId: Long?, groupInfo: GroupInfo) {
    groupLock(groupInfo.groupId).withLock {
      ensureReview(rhId, groupInfo)
      // one waiting member at a time, every decision on a fresh count
      var taken: Int?
      var rounds = 0
      while (true) {
        val members = ChatController.apiListMembersOrNull(rhId, groupInfo.groupId)
        taken = takenPlaces(members?.map { it.memberStatus })
        val m = members?.firstOrNull { it.memberStatus == GroupMemberStatus.MemPendingReview } ?: break
        if (++rounds > MAX_SUBSCRIBERS * 2) break
        if (!isFull(taken)) {
          val r = ChatController.apiAcceptMember(rhId, groupInfo.groupId, m.groupMemberId, GroupMemberRole.Observer) ?: break
          withContext(Dispatchers.Main) {
            ChatModel.chatsContext.upsertGroupMember(rhId, r.first, r.second)
            ChatModel.chatsContext.updateGroup(rhId, r.first)
          }
        } else {
          // no free place: this member is turned away
          val r = ChatController.apiRemoveMembers(rhId, groupInfo.groupId, listOf(m.groupMemberId), withMessages = false) ?: break
          withContext(Dispatchers.Main) {
            r.second.forEach { ChatModel.chatsContext.upsertGroupMember(rhId, r.first, it) }
            ChatModel.chatsContext.updateGroup(rhId, r.first)
          }
        }
      }
      if (isFull(taken) && switchLinkOff(rhId, groupInfo.groupId)) showFullAlertOnMain(groupInfo, taken)
    }
  }

  /**
   * When a profile becomes active (app start, profile switch): every own channel of it gets the review switched on, and
   * whoever waits there is counted and let in or turned away. Runs in the background; errors only go to the log.
   */
  fun onProfileActive(rhId: Long?) {
    val userId = ChatModel.currentUser.value?.userId ?: return
    val ids = ownGroupIds(userId)
    if (ids.isEmpty()) return
    withBGApi {
      // at app start this comes a moment before the chat runs
      var waited = 0
      while (ChatModel.chatRunning.value != true && waited < 60_000) { delay(500); waited += 500 }
      for (groupId in ids) {
        if (ChatModel.currentUser.value?.userId != userId) return@withBGApi
        val g = withContext(Dispatchers.Main) {
          ChatModel.chats.value.firstNotNullOfOrNull { c -> (c.chatInfo as? ChatInfo.Group)?.groupInfo?.takeIf { it.groupId == groupId } }
        } ?: continue
        if (g.membership.memberRole != GroupMemberRole.Owner || !g.membership.memberCurrent) continue
        runCatching { admitWaiting(rhId, g) }.onFailure { Log.e(TAG, "channel check: ${it.javaClass.simpleName}") }
      }
    }
  }

  /** The profile of an own channel always keeps the review of new members and the channel mark. */
  fun enforceProfile(groupId: Long, profile: GroupProfile): GroupProfile =
    if (!isOwnChannelOfCurrentUser(groupId)) profile else channelProfile(profile)

  /** [profile] with the review of new members and the channel mark, as every own channel has it. */
  fun channelProfile(profile: GroupProfile): GroupProfile {
    val p = withMark(profile)
    return if (p.memberAdmission?.review == MemberCriteria.All) p
    else p.copy(memberAdmission = (p.memberAdmission ?: GroupMemberAdmission()).copy(review = MemberCriteria.All))
  }

  /** Whether the review switch of this group may be changed in the settings: not for an own channel. */
  fun reviewLocked(groupId: Long): Boolean = isOwnChannelOfCurrentUser(groupId)

  /**
   * An own channel always asks for review of new members, so that nobody comes in uncounted, and carries the channel
   * mark. Channels made before the mark existed get it here, once; the readers then see a short note that the channel
   * profile was updated.
   */
  private suspend fun ensureReview(rhId: Long?, groupInfo: GroupInfo) {
    val p = groupInfo.groupProfile
    val wanted = channelProfile(p)
    if (wanted == p) return
    // quiet: a failure only goes to the log, the next start tries again
    val updated = ChatController.apiUpdateGroupQuiet(rhId, groupInfo.groupId, wanted)
    if (updated != null) withContext(Dispatchers.Main) { ChatModel.chatsContext.updateGroup(rhId, updated) }
  }

  /**
   * Direct invitation into a group. For an own channel it is counted first, under the channel lock. With no free place
   * (or when the members cannot be read) nothing is sent, the link goes off and a hint is shown.
   */
  suspend fun addMember(rhId: Long?, groupInfo: GroupInfo, contactId: Long, role: GroupMemberRole): GroupMember? {
    if (!isOwnChannelOfCurrentUser(groupInfo.groupId)) return ChatController.apiAddMember(rhId, groupInfo.groupId, contactId, role)
    return groupLock(groupInfo.groupId).withLock {
      val taken = countTaken(rhId, groupInfo.groupId)
      if (taken == null || isFull(taken)) {
        switchLinkOff(rhId, groupInfo.groupId)
        showFullAlertOnMain(groupInfo, taken)
        return@withLock null
      }
      val member = ChatController.apiAddMember(rhId, groupInfo.groupId, contactId, role)
      if (member != null && isFull(taken + 1) && switchLinkOff(rhId, groupInfo.groupId)) showFullAlertOnMain(groupInfo, taken + 1)
      member
    }
  }

  /**
   * Letting in by hand a member who waits for review. For an own channel only as a reader and only with a free place;
   * otherwise only the hint is shown.
   */
  suspend fun acceptMember(rhId: Long?, groupInfo: GroupInfo, member: GroupMember, role: GroupMemberRole): Pair<GroupInfo, GroupMember>? {
    if (!isOwnChannelOfCurrentUser(groupInfo.groupId)) return ChatController.apiAcceptMember(rhId, groupInfo.groupId, member.groupMemberId, role)
    return groupLock(groupInfo.groupId).withLock {
      val taken = countTaken(rhId, groupInfo.groupId)
      if (taken == null || isFull(taken)) {
        switchLinkOff(rhId, groupInfo.groupId)
        showFullAlertOnMain(groupInfo, taken)
        return@withLock null
      }
      val r = ChatController.apiAcceptMember(rhId, groupInfo.groupId, member.groupMemberId, GroupMemberRole.Observer)
      if (r != null && isFull(taken + 1) && switchLinkOff(rhId, groupInfo.groupId)) showFullAlertOnMain(groupInfo, taken + 1)
      r
    }
  }

  /** Whether a new link may be made for this group: false for an own channel without a free place (hint shown). */
  suspend fun mayCreateLink(rhId: Long?, groupInfo: GroupInfo): Boolean {
    if (!isOwnChannelOfCurrentUser(groupInfo.groupId)) return true
    return groupLock(groupInfo.groupId).withLock {
      val taken = countTaken(rhId, groupInfo.groupId)
      if (isFull(taken)) showFullAlertOnMain(groupInfo, taken)
      !isFull(taken)
    }
  }

  /**
   * Creates a channel for the profile [userId], read once by the caller. That id is used for the lock, the count, the
   * creation and the record; if another profile becomes active in between, nothing more is done.
   */
  suspend fun createChannel(chatModel: ChatModel, rhId: Long?, userId: Long, profile: GroupProfile): Pair<GroupInfo, GroupLink?>? {
    fun stillActive() = chatModel.currentUser.value?.userId == userId
    return profileLock(userId).withLock {
      val count = withContext(Dispatchers.Main) { if (stillActive()) ownCount(chatModel, userId) else null } ?: return@withLock null
      if (count >= MAX_OWN) {
        withContext(Dispatchers.Main) { showLimitAlert() }
        return@withLock null
      }
      if (!stillActive()) return@withLock null
      val groupInfo = chatModel.controller.apiNewGroupFor(rhId, userId, incognito = false, profile) ?: return@withLock null
      remember(userId, groupInfo.groupId)
      if (!stillActive()) return@withLock null
      // the channel link gives the role "reader" right from the start
      val link = chatModel.controller.apiCreateGroupLink(rhId, groupInfo.groupId, GroupMemberRole.Observer)
      withContext(Dispatchers.Main) { if (stillActive()) chatModel.chatsContext.updateGroup(rhId = rhId, groupInfo) }
      groupInfo to link
    }
  }

  fun showCountFailedAlert(name: String) {
    AlertManager.shared.showAlertMsg(
      title = generalGetString(MR.strings.tekili_channel_full_title),
      text = String.format(generalGetString(MR.strings.tekili_channel_count_failed), name)
    )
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
    // the profile is read once; the channel belongs to this one even if another becomes active meanwhile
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
        ),
        // every new member waits until the owner's app has counted (see TekiliKanal)
        memberAdmission = GroupMemberAdmission(review = MemberCriteria.All),
        // so that the readers see a channel as well (see TekiliKanal.CHANNEL_MARK)
        chatLayout = ChatLayoutMode.Unknown(TekiliKanal.CHANNEL_MARK)
      )
      val created = if (userId == null) null else TekiliKanal.createChannel(chatModel, rhId, userId, profile)
      if (created == null) {
        inProgress.value = false
        return@withBGApi
      }
      val (groupInfo, link) = created
      withContext(Dispatchers.Main) {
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
fun TekiliReaderBar(isChannel: Boolean) {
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
      stringResource(if (isChannel) MR.strings.tekili_channel_owner_writes else MR.strings.tekili_channel_reader_hint),
      color = MaterialTheme.colors.secondary,
      fontSize = 15.sp,
      lineHeight = 20.sp
    )
  }
}

/** Small tag "Channel" next to the name of a channel in the chat list. */
@Composable
fun TekiliChannelTag() {
  Text(
    stringResource(MR.strings.chat_banner_channel),
    Modifier
      .clip(CircleShape)
      .background(MaterialTheme.colors.primary.copy(alpha = 0.12f))
      .padding(horizontal = 8.dp, vertical = 1.dp),
    color = MaterialTheme.colors.primary,
    fontSize = 12.sp,
    fontWeight = FontWeight.Medium,
    maxLines = 1
  )
}
