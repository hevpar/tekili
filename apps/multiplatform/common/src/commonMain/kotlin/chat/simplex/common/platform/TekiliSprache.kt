package chat.simplex.common.platform

/** Têkilî: the three app languages. Kurmanji is the default. */
val TEKILI_LANGUAGES = listOf("ku" to "Kurdî", "de" to "Deutsch", "en" to "English")

/** Switch language immediately (Android: recreate the activity, desktop: set the default locale). */
expect fun tekiliSetLanguage(code: String)
