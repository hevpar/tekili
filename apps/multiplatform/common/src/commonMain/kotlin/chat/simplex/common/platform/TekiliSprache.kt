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
