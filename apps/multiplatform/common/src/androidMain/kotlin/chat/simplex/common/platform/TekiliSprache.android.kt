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
    appPrefs.tekiliLanguageMode.set(TEKILI_LANGUAGE_FIXED) // chosen in the app: no longer follows the phone
    if (lm != null && current != code) {
      appPrefs.appLanguage.set(code)
      appPrefs.tekiliSystemLocales.set(code) // my own change, not a choice in the Android settings
      runCatching { lm.applicationLocales = LocaleList.forLanguageTags(code) }
        .onFailure { act.saveAppLocale(appPrefs.appLanguage, code) }
      return
    }
  }
  appPrefs.tekiliLanguageMode.set(TEKILI_LANGUAGE_FIXED)
  if (act != null) act.saveAppLocale(appPrefs.appLanguage, code) else appPrefs.appLanguage.set(code)
}

/**
 * Called at every start of the activity, before the app language is applied; a change of the phone language recreates
 * the activity, so it is evaluated then as well. Android 13 and later: a language chosen in the Android settings
 * (per-app language) becomes the app language; "System default" there switches to system mode. In system mode the
 * app follows the phone language if it is one of the app languages, otherwise Kurmanji. A new installation starts
 * in system mode; an update keeps the language it had.
 */
fun tekiliAdoptSystemLanguage(ctx: android.content.Context) {
  var perApp: String? = null
  var now: String? = null
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    val sys = runCatching { ctx.getSystemService(LocaleManager::class.java)?.applicationLocales }.getOrNull()
    if (sys != null) {
      now = sys.toLanguageTags()
      perApp = sys.takeIf { !it.isEmpty }?.get(0)?.language
    }
  }
  val seen = appPrefs.tekiliSystemLocales.get()
  if (now != null) appPrefs.tekiliSystemLocales.set(now)
  val systemLanguage = runCatching { android.content.res.Resources.getSystem().configuration.locales.get(0)?.language }.getOrNull()
  val fresh = appPrefs.tekiliFreshInstall()
  val c = tekiliResolveLanguage(appPrefs.tekiliLanguageMode.get(), fresh, perApp, seen, now, systemLanguage)
  appPrefs.tekiliLanguageMode.set(c.mode)
  if (c.code != null && c.code != appPrefs.appLanguage.get()) appPrefs.appLanguage.set(c.code)
}
