package chat.simplex.common.platform

/**
 * Têkilî: the app languages, the same as on the website. Kurmanji is the default. Each name is written in its own language.
 * Sorani (ckb) is Kurdish in Arabic script and runs from right to left; Android takes the direction from the locale.
 * Keep in step with resourceConfigurations in android/build.gradle.kts and with res/xml/locales_config.xml.
 */
val TEKILI_LANGUAGES = listOf(
  "ku" to "Kurdî (Kurmancî)",
  "ckb" to "کوردی (سۆرانی)",
  "de" to "Deutsch",
  "en" to "English",
  "el" to "Ελληνικά",
  "fr" to "Français",
  "it" to "Italiano",
  "nl" to "Nederlands",
  "ca" to "Català",
  "sv" to "Svenska",
)

val TEKILI_LANGUAGE_CODES: Set<String> = TEKILI_LANGUAGES.map { it.first }.toSet()

/** Name of a language code in its own language; unknown codes fall back to Kurmanji. */
fun tekiliLanguageName(code: String?): String =
  TEKILI_LANGUAGES.firstOrNull { it.first == code }?.second ?: TEKILI_LANGUAGES.first().second

/** Switch language immediately (Android: recreate the activity, desktop: set the default locale). */
expect fun tekiliSetLanguage(code: String)

/** Language mode: follow the phone ("System default") or keep the language chosen. Stored in the app settings. */
const val TEKILI_LANGUAGE_SYSTEM = "system"
const val TEKILI_LANGUAGE_FIXED = "fixed"

/** Result of [tekiliResolveLanguage]: the mode to store and the app language to apply (null: leave it as it is). */
data class TekiliLanguageChoice(val mode: String, val code: String?)

/**
 * Which language the app uses, evaluated at every start and after every change of the phone language.
 * [mode] is the stored mode (null: never stored yet), [freshInstall] the very first start of a new installation,
 * [perApp] the language chosen in the per-app settings of Android 13+ (null for "System default" or older Android),
 * [perAppBefore] and [perAppNow] what those settings said at the last start and now (null: not known or older Android),
 * [systemLanguage] the language of the phone.
 * In system mode the phone language counts if the app has it, otherwise Kurmanji.
 */
fun tekiliResolveLanguage(
  mode: String?, freshInstall: Boolean, perApp: String?, perAppBefore: String?, perAppNow: String?, systemLanguage: String?
): TekiliLanguageChoice {
  if (perApp != null) {
    return if (perApp in TEKILI_LANGUAGE_CODES) TekiliLanguageChoice(TEKILI_LANGUAGE_FIXED, perApp)
    else TekiliLanguageChoice(mode ?: TEKILI_LANGUAGE_FIXED, null)
  }
  val m = when {
    // "System default" chosen just now in the Android settings
    perAppNow != null && perAppBefore != null && perAppBefore != perAppNow -> TEKILI_LANGUAGE_SYSTEM
    mode == TEKILI_LANGUAGE_SYSTEM || mode == TEKILI_LANGUAGE_FIXED -> mode
    // nothing stored yet: a new installation follows the phone, an update keeps the language it had
    freshInstall -> TEKILI_LANGUAGE_SYSTEM
    else -> TEKILI_LANGUAGE_FIXED
  }
  val code = if (m == TEKILI_LANGUAGE_SYSTEM) systemLanguage?.takeIf { it in TEKILI_LANGUAGE_CODES } ?: TEKILI_LANGUAGES.first().first else null
  return TekiliLanguageChoice(m, code)
}
