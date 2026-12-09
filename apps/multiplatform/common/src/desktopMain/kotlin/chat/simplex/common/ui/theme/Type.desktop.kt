package chat.simplex.common.ui.theme

import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.platform.Font
import chat.simplex.common.platform.desktopPlatform
import chat.simplex.res.*

// Têkilî: own typeface Albert Sans (SIL Open Font License), the same as on the website
actual val AppFont: FontFamily = FontFamily(
  Font(MR.fonts.albertsans_regular.file),
  Font(MR.fonts.albertsans_italic.file, style = FontStyle.Italic),
  Font(MR.fonts.albertsans_bold.file, FontWeight.Bold),
  Font(MR.fonts.albertsans_semibold.file, FontWeight.SemiBold),
  Font(MR.fonts.albertsans_medium.file, FontWeight.Medium),
  Font(MR.fonts.albertsans_light.file, FontWeight.Light)
)

// Têkilî: emoji from the system font (Linux: Noto Color Emoji is preinstalled on Mint/Ubuntu); saves 10 MB in the package
actual val EmojiFont: FontFamily = FontFamily.Default
