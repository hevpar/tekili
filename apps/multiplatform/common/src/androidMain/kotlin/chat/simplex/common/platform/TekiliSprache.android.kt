package chat.simplex.common.platform

import chat.simplex.common.helpers.saveAppLocale
import chat.simplex.common.model.ChatController.appPrefs

actual fun tekiliSetLanguage(code: String) {
  val act = mainActivity.get()
  if (act != null) act.saveAppLocale(appPrefs.appLanguage, code) else appPrefs.appLanguage.set(code)
}
