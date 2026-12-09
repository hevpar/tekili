package chat.simplex.common.platform

import chat.simplex.common.model.ChatController.appPrefs
import java.util.Locale

actual fun tekiliSetLanguage(code: String) {
  appPrefs.appLanguage.set(code)
  Locale.setDefault(Locale.forLanguageTag(code))
}
