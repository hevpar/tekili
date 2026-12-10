package chat.simplex.common.platform

import androidx.compose.runtime.mutableStateOf
import chat.simplex.common.BuildConfigCommon
import chat.simplex.common.model.*
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.views.helpers.generalGetString
import chat.simplex.res.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

/**
 * Têkilî: "Report a problem".
 *
 * The report goes as the first message of a new chat with the help contact "Hevpar" (a bot on the own server).
 * A new chat is always opened incognito: the bot gets a random name, never the user's profile.
 * An existing chat that shows the profile is used only after asking, except on the phone that receives the
 * reports (see [isOwnerChat]): deleting that chat would end the pairing with the bot.
 * The technical block contains only what the user sees in the form before sending: app version,
 * Android API level, app language, Tor state and the error memory ([TekiliErrorLog]).
 * No profile name, no device model, no contacts, no server or link addresses.
 */
/** Têkilî: the real Android version code (SimpleX version code × 100 + own revision), e.g. 39506. */
val TEKILI_VERSION_CODE: Int get() = BuildConfigCommon.ANDROID_VERSION_CODE * 100 + BuildConfigCommon.TEKILI_REVISION

object TekiliHelp {
  val address: String = BuildConfigCommon.TEKILI_HILFE
  const val MAX_DESCRIPTION = 2000
  private const val MAX_ERROR_LINES = 10

  /** Entry is shown only if a short link to an own .onion host is built in (the app connects only via the short link). */
  val configured: Boolean get() = Regex("^https://[a-z2-7]{56}\\.onion(:\\d+)?/a#\\S+$").matches(address)

  /**
   * SENT: the server accepted the report (first message of a new chat, or the message status is "sent").
   * PENDING: queued in the core, not yet confirmed; it goes out by itself, so the form must not resend it.
   * STILL_CONNECTING: an earlier report is still connecting. NOT_INCOGNITO: the existing chat shows the own profile.
   */
  enum class Outcome { SENT, PENDING, STILL_CONNECTING, NOT_INCOGNITO, FAILED }

  /** NORMAL asks before using a chat that shows the own profile; the other two are the user's answer. */
  enum class Mode { NORMAL, NEW_INCOGNITO_CHAT, WITH_PROFILE }

  /** First words of the bot's pairing confirmation (hilfe-bot.py KOPPEL_BESTAETIGUNG; sent without disappearing time). */
  private const val PAIRING_CONFIRMATION = "Gekoppelt. Ab jetzt bekommst du hier die Meldungen."

  private const val CONFIRM_WAIT_MS = 60_000L
  private const val CONNECTING_GIVE_UP_HOURS = 24

  val version: String get() = "${BuildConfigCommon.ANDROID_VERSION_NAME} ($TEKILI_VERSION_CODE)"

  /** The technical block exactly as it is sent. The first line tells the bot the language of the answer. */
  fun technicalBlock(): String {
    val lines = mutableListOf(generalGetString(MR.strings.tekili_report_tech_header))
    lines += "Têkilî ${version}"
    lines += platform.androidApiLevel?.let { "Android API $it" } ?: "Desktop"
    lines += "${generalGetString(MR.strings.tekili_report_tech_language)}: ${appPrefs.appLanguage.get() ?: Locale.getDefault().language}"
    val tor = TekiliTor.status.value
    val torText = if (tor.state == TorState.STARTING) "${tor.state.name} ${tor.progress} %" else tor.state.name
    lines += "Tor: $torText, ${generalGetString(MR.strings.tekili_report_tech_bridges)}: ${TorBridgeMode.fromName(appPrefs.torBridgeMode.get()).name}"
    val errors = TekiliErrorLog.entries()
    if (errors.isEmpty()) {
      lines += generalGetString(MR.strings.tekili_report_tech_no_errors)
    } else {
      lines += "${generalGetString(MR.strings.tekili_report_tech_errors)} (${errors.size}):"
      val fmt = SimpleDateFormat("MM-dd HH':00'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
      errors.takeLast(MAX_ERROR_LINES).forEach { e ->
        lines += "${fmt.format(Date(e.time * 1000))} ${e.kind} ${e.detail}" + (if (e.count > 1) " ×${e.count}" else "")
      }
    }
    return lines.joinToString("\n")
  }

  /** [technical] is the block exactly as shown in the form (or null if switched off); it is not built again. */
  fun message(description: String, technical: String?): String {
    val d = description.trim().take(MAX_DESCRIPTION)
    return if (technical != null) "$d\n\n$technical" else d
  }

  /**
   * Plan the help address. New: prepare and connect incognito with the report as first message.
   * Existing chat: send into it only if it is alive and incognito (or the user chose [Mode.WITH_PROFILE]).
   * A chat that Hevpar deleted (after /jêbibe or its deadlines), that failed, or whose message is refused with AUTH,
   * is deleted here and connected anew, so a report never goes into a queue that no longer exists.
   */
  suspend fun send(text: String, mode: Mode = Mode.NORMAL): Outcome {
    val rh: Long? = null
    val mc = MsgContent.MCText(text)
    var reconnected = false
    while (true) {
      val plan = ChatController.apiConnectPlan(rh, address, inProgress = mutableStateOf(true)) ?: return Outcome.FAILED
      val cp = plan.connectionPlan as? ConnectionPlan.ContactAddress ?: return Outcome.FAILED
      val existing = when (val p = cp.contactAddressPlan) {
        is ContactAddressPlan.Ok -> {
          val data = p.contactSLinkData_ ?: return Outcome.FAILED
          val chat = ChatController.apiPrepareContact(rh, plan.connLink, data) ?: return Outcome.FAILED
          withContext(Dispatchers.Main) { chatModel.chatsContext.addChat(chat) }
          return connectPrepared(rh, chat.chatInfo.apiId, mc)
        }
        is ContactAddressPlan.Known -> p.contact
        is ContactAddressPlan.ContactViaAddress -> p.contact
        is ContactAddressPlan.ConnectingProhibit, ContactAddressPlan.ConnectingConfirmReconnect -> return Outcome.STILL_CONNECTING
        ContactAddressPlan.OwnLink -> return Outcome.FAILED
      }
      val result = toExisting(rh, existing, mc, mode)
      if (result != null) return result
      // the old chat is dead or shows the own profile: delete it here (once) and start a new incognito chat
      if (reconnected || !deleteQuietly(rh, existing)) return Outcome.FAILED
      reconnected = true
    }
  }

  /** null = delete this chat and connect anew. */
  private suspend fun toExisting(rh: Long?, contact: Contact, mc: MsgContent, mode: Mode): Outcome? {
    val conn = contact.activeConn
    val dead = !contact.active || contact.chatDeleted || conn == null ||
        conn.connStatus is ConnStatus.Deleted || conn.connStatus is ConnStatus.Failed || conn.connDisabled
    if (dead) return null
    if (contact.nextConnectPrepared) return connectPrepared(rh, contact.contactId, mc)
    if (!contact.incognito && mode != Mode.WITH_PROFILE && isOwnerChat(rh, contact.contactId)) {
      // the phone that receives the reports: never ask about a new chat here, deleting it would end the pairing
      return toExisting(rh, contact, mc, Mode.WITH_PROFILE)
    }
    if (!contact.incognito) {
      when (mode) {
        Mode.NORMAL -> return Outcome.NOT_INCOGNITO
        Mode.NEW_INCOGNITO_CHAT -> return null
        Mode.WITH_PROFILE -> {}
      }
    }
    if (!contact.sndReady) {
      val waitingHours = (Clock.System.now() - contact.createdAt).inWholeHours
      return if (waitingHours >= CONNECTING_GIVE_UP_HOURS) null else Outcome.STILL_CONNECTING
    }
    val items = ChatController.apiSendMessages(rh, ChatType.Direct, contact.contactId, scope = null,
      composedMessages = listOf(ComposedMessage(null, null, mc, emptyMap())))
    if (items.isNullOrEmpty()) return Outcome.FAILED
    withContext(Dispatchers.Main) {
      items.forEach { chatModel.chatsContext.addChatItem(rh, it.chatInfo, it.chatItem) }
    }
    return awaitSent(rh, contact.contactId, items.last().chatItem.id)
  }

  /** The bot confirmed a pairing in this chat: this is the phone that receives the reports. */
  private suspend fun isOwnerChat(rh: Long?, contactId: Long): Boolean {
    val r = ChatController.sendCmd(rh, CC.ApiGetChat(ChatType.Direct, contactId, null, null, ChatPagination.Last(5), search = PAIRING_CONFIRMATION))
    val items = ((r as? API.Result)?.res as? CR.ApiChat)?.chat?.chatItems ?: return false
    return items.any { it.chatDir is CIDirection.DirectRcv && it.text.startsWith(PAIRING_CONFIRMATION) }
  }

  /** Waits until the core reports the message as sent; AUTH means the other side deleted the queue. */
  private suspend fun awaitSent(rh: Long?, contactId: Long, itemId: Long): Outcome? {
    val end = System.currentTimeMillis() + CONFIRM_WAIT_MS
    while (System.currentTimeMillis() < end) {
      val r = ChatController.sendCmd(rh, CC.ApiGetChatItemInfo(ChatType.Direct, contactId, null, itemId))
      val status = ((r as? API.Result)?.res as? CR.ApiChatItemInfo)?.chatItem?.chatItem?.meta?.itemStatus
      when (status) {
        is CIStatus.SndSent, is CIStatus.SndRcvd -> return Outcome.SENT
        is CIStatus.SndErrorAuth -> return null
        is CIStatus.CISSndError -> return if (status.agentError is SndError.Auth) null else Outcome.FAILED
        null -> return Outcome.PENDING
        else -> delay(2000)
      }
    }
    return Outcome.PENDING
  }

  /** Deletes the old Hevpar chat on this device without alerts. Notifies the other side only if it is still alive. */
  private suspend fun deleteQuietly(rh: Long?, contact: Contact): Boolean {
    val alive = contact.active && contact.activeConn?.connStatus is ConnStatus.Ready
    val r = ChatController.sendCmd(rh, CC.ApiDeleteChat(ChatType.Direct, contact.contactId, ChatDeleteMode.Full(notify = alive)))
    val ok = r is API.Result && r.res is CR.ContactDeleted
    if (ok) withContext(Dispatchers.Main) { chatModel.chatsContext.removeChat(rh, contact.id) }
    return ok
  }

  /**
   * The report is the first message of the connection request. "joined" (or later) means the request with the
   * report reached the server of the help address; anything earlier is only queued.
   */
  private suspend fun connectPrepared(rh: Long?, contactId: Long, mc: MsgContent): Outcome {
    val contact = ChatController.apiConnectPreparedContact(rh, contactId, incognito = true, msg = mc) ?: return Outcome.FAILED
    withContext(Dispatchers.Main) { chatModel.chatsContext.updateContact(rh, contact) }
    return when (contact.activeConn?.connStatus) {
      is ConnStatus.Joined, is ConnStatus.Accepted, is ConnStatus.SndReady, is ConnStatus.Ready -> Outcome.SENT
      else -> Outcome.PENDING
    }
  }
}
