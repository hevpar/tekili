package chat.simplex.common.platform

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import chat.simplex.common.helpers.saveAppLocale
import chat.simplex.common.model.ChatController.appPrefs

/**
 * Switch the app language at once. From Android 13 on the system also learns the choice (per-app language in the
 * Android settings, see res/xml/locales_config.xml); the system then recreates the activity itself.
 */
actual fun tekiliSetLanguage(code: String) {
  val act = mainActivity.get()
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && act != null) {
    val lm = act.getSystemService(LocaleManager::class.java)
    val current = lm?.applicationLocales?.takeIf { !it.isEmpty }?.get(0)?.language
    if (lm != null && current != code) {
      appPrefs.appLanguage.set(code)
      runCatching { lm.applicationLocales = LocaleList.forLanguageTags(code) }
        .onFailure { act.saveAppLocale(appPrefs.appLanguage, code) }
      return
    }
  }
  if (act != null) act.saveAppLocale(appPrefs.appLanguage, code) else appPrefs.appLanguage.set(code)
}

/**
 * Android 13 and later: when the language was chosen in the Android settings (per-app language), take it over as the
 * app language, as long as it is one of the app languages. Called before the app language is applied.
 */
fun tekiliAdoptSystemLanguage(ctx: android.content.Context) {
  if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
  val sys = runCatching { ctx.getSystemService(LocaleManager::class.java)?.applicationLocales }.getOrNull() ?: return
  if (sys.isEmpty) return
  val code = sys.get(0)?.language ?: return
  if (code in TEKILI_LANGUAGE_CODES && code != appPrefs.appLanguage.get()) appPrefs.appLanguage.set(code)
}
