package chat.simplex.common.platform

import chat.simplex.common.BuildConfigCommon
import chat.simplex.common.model.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.TEKILI_WALLPAPER
import chat.simplex.common.views.helpers.TEKILI_KILIM
import chat.simplex.common.views.helpers.WallpaperScaleType
import chat.simplex.common.model.ChatController.appPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Têkilî: preset our own onion servers.
 *
 * The SimpleX presets (operators "SimpleX Chat" and "Flux") live in the core and can only be disabled,
 * not removed. As soon as own servers are configured (gradle.properties `tekili.smp`/`tekili.xftp`), on start
 * all preset operators are disabled once for every user and the own servers (roles storage + proxy)
 * are added. The user can still change this in "Network & servers".
 */
object TekiliServers {
  val smp: String = BuildConfigCommon.TEKILI_SMP
  val xftp: String = BuildConfigCommon.TEKILI_XFTP

  private val onionServer = Regex("^(smp|xftp)://[A-Za-z0-9_=+/-]+(:[^@]+)?@[a-z2-7]{56}\\.onion$")

  /** Both addresses set and really .onion addresses (otherwise requiredHostMode would refuse them anyway). */
  val configured: Boolean get() = onionServer.matches(smp) && onionServer.matches(xftp)

  /** Fingerprint of the configuration, so that changed addresses are applied again. */
  private val stamp: String get() = (smp + "|" + xftp).hashCode().toString()

  /** Apply once per user; runs after the chat has started. Errors are logged, never thrown at the user. */
  suspend fun applyIfNeeded(rhId: Long?, userId: Long) {
    if (!configured || rhId != null) return
    val key = "$userId:$stamp"
    val done = appPrefs.tekiliServersApplied.get() ?: ""
    if (done.split(",").contains(key)) return
    val ctrl = ChatController
    try {
      val current = ctrl.getUserServers(rhId) ?: return
      val updated = current.map { uos ->
        val op = uos.operator
        if (op != null) {
          // Preset operators off; their servers stay in the list but are not used
          uos.copy(operator = op.copy(enabled = false))
        } else {
          val mk = { addr: String -> UserServer(remoteHostId = null, serverId = null, server = addr, preset = false, tested = null, enabled = true, deleted = false, roles = ServerRolesOverride(storage = true, proxy = true, names = false)) }
          uos.copy(
            smpServers = uos.smpServers.filter { it.server != smp } + mk(smp),
            xftpServers = uos.xftpServers.filter { it.server != xftp } + mk(xftp),
          )
        }
      }
      val withOwn = if (updated.none { it.operator == null }) {
        updated + UserOperatorServers(
          operator = null,
          smpServers = listOf(UserServer(null, null, smp, preset = false, tested = null, enabled = true, deleted = false, roles = ServerRolesOverride(storage = true, proxy = true, names = false))),
          xftpServers = listOf(UserServer(null, null, xftp, preset = false, tested = null, enabled = true, deleted = false, roles = ServerRolesOverride(storage = true, proxy = true, names = false))),
        )
      } else updated
      val validation = ctrl.validateServers(rhId, withOwn)
      if (validation != null && validation.first.isNotEmpty()) {
        Log.e(TAG, "Têkilî servers not applied: ${validation.first.size} validation errors")
        return
      }
      if (ctrl.setUserServers(rhId, withOwn)) {
        val ops = withOwn.mapNotNull { it.operator }
        if (ops.isNotEmpty()) ctrl.setServerOperators(rhId, ops)?.let { ChatModel.conditions.value = it }
        appPrefs.tekiliServersApplied.set((done.split(",").filter { it.isNotBlank() } + key).joinToString(","))
        Log.d(TAG, "Têkilî servers applied")
      }
    } catch (e: Exception) {
      Log.e(TAG, "Têkilî servers failed: ${e.javaClass.simpleName}")
    }
  }
}

/**
 * Têkilî: the SimpleX core creates an "Ask SimpleX Team" contact card for every new profile (link to smp6.simplex.im).
 * The card is not connected yet; it is deleted locally here (no network traffic, notify=false).
 * It is recognised by the core's built-in contact link, not by its name.
 */
object TekiliCleanup {
  /**
   * One-time (39507): the house photo is the default chat background again.
   * Stored app themes that still show the untouched "Kilîm" pattern (set automatically in 39501) get the photo.
   * Kept: own images, every other pattern, "no background", changed scale or colours of the pattern,
   * and the pattern when an own image is also stored for the same theme (then the person used the picker).
   * Per-profile and per-chat themes are always a choice and stay as they are.
   */
  fun applyWallpaperOnce() {
    if (appPrefs.tekiliHausApplied.get()) return
    runCatching {
      val neverMigrated = !appPrefs.tekiliWallpaperApplied.get() && !appPrefs.tekiliKilimApplied.get()
      val before = appPrefs.themeOverrides.get()
      val updated = withHausDefault(before, neverMigrated)
      if (updated != before) appPrefs.themeOverrides.set(updated)
      appPrefs.tekiliHausApplied.set(true)
      appPrefs.tekiliKilimApplied.set(true)
      appPrefs.tekiliWallpaperApplied.set(true)
      if (updated != before) ThemeManager.applyTheme(appPrefs.currentTheme.get() ?: DefaultTheme.SYSTEM_THEME_NAME)
    }.onFailure { Log.e(TAG, "Têkilî: wallpaper default failed: ${it.javaClass.simpleName}") }
  }

  val hausWallpaper = ThemeWallpaper(imageFile = TEKILI_WALLPAPER, scaleType = WallpaperScaleType.FILL)

  /** Pure part of [applyWallpaperOnce], see there. [neverMigrated]: no earlier Têkilî background step ran on this device. */
  fun withHausDefault(overrides: List<ThemeOverrides>, neverMigrated: Boolean): List<ThemeOverrides> =
    overrides.map { o ->
      val w = o.wallpaper
      val ownImageInSameTheme = overrides.any { it.themeId != o.themeId && it.base == o.base && it.wallpaper?.imageFile != null }
      val untouchedKilim = w != null && w.preset == TEKILI_KILIM &&
          w.scale == null && w.background == null && w.tint == null
      when {
        untouchedKilim && !ownImageInSameTheme -> o.copy(wallpaper = hausWallpaper)
        w == null && neverMigrated && !ownImageInSameTheme -> o.copy(wallpaper = hausWallpaper)
        else -> o
      }
    }

  private const val SIMPLEX_TEAM_LINK_PART = "PQUV2eL0t7OStZOoAsPEV2QYWt4-xilbakvGUGOItUo"

  /** The SimpleX team card created by the core: by its fixed link or fixed name, connected or only prepared. */
  fun isSimplexTeam(ct: Contact): Boolean =
    // only the core's built-in link counts; any contact can choose its name freely
    (ct.contactLink?.contains(SIMPLEX_TEAM_LINK_PART) == true) && ct.isContactCard

  /** For lists in the UI: the chat is the SimpleX team card. */
  fun isSimplexTeamChat(chat: Chat): Boolean = (chat.chatInfo as? ChatInfo.Direct)?.contact?.let { isSimplexTeam(it) } == true

  suspend fun removeSimplexTeamCard(rhId: Long?) {
    if (rhId != null) return
    try {
      val chats = ChatController.apiGetChats(rhId)
      for (chat in chats) {
        val info = chat.chatInfo as? ChatInfo.Direct ?: continue
        val ct = info.contact
        if (!isSimplexTeam(ct)) continue
        if (ChatController.apiDeleteChat(rhId, ChatType.Direct, ct.contactId, ChatDeleteMode.Full(notify = false))) {
          withContext(Dispatchers.Main) { ChatModel.chatsContext.removeChat(rhId, info.id) }
          Log.d(TAG, "Têkilî: SimpleX team card removed")
        }
      }
    } catch (e: Exception) {
      Log.e(TAG, "Têkilî: team card cleanup failed: ${e.javaClass.simpleName}")
    }
  }
}
