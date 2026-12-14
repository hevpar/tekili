package chat.simplex.common.platform

import androidx.compose.runtime.mutableStateOf

/** Têkilî (39513): the setup screen "messages in the background" replaces the one-time question after the language step. */
const val TEKILI_BACKGROUND_SETUP_SCREEN = true

/**
 * Têkilî: whether Android lets messages arrive while the app is closed. Two things must be allowed: notifications and
 * running in the background without battery optimization. While one is missing, the setup screen stands in front of the
 * profile step (first start) or the chat list (later starts) until both are allowed and "Continue" is tapped.
 * Never on the desktop.
 */
object TekiliBackgroundGate {
  val notificationsOk = mutableStateOf(true)
  val backgroundOk = mutableStateOf(true)
  val restricted = mutableStateOf(false)
  /** The screen stays open until "Continue"; it opens whenever a check fails. */
  val open = mutableStateOf(false)

  val satisfied: Boolean get() = notificationsOk.value && backgroundOk.value

  fun refresh() {
    if (!appPlatform.isAndroid) return
    notificationsOk.value = platform.androidTekiliNotificationsAllowed()
    backgroundOk.value = platform.androidTekiliBackgroundAllowed()
    restricted.value = platform.androidTekiliBackgroundRestricted()
    if (!satisfied && !open.value) {
      Log.i(TAG, "Têkilî: background setup needed (notifications ${notificationsOk.value}, background ${backgroundOk.value})")
      open.value = true
    }
  }

  fun close() {
    if (satisfied) open.value = false
  }
}
