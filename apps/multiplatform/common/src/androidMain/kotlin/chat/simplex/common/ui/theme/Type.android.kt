package chat.simplex.common.ui.theme

import androidx.compose.ui.text.font.*
import chat.simplex.res.*

// Têkilî: own typeface Albert Sans (SIL Open Font License), the same as on the website
actual val AppFont: FontFamily = FontFamily(
  Font(MR.fonts.albertsans_regular.fontResourceId),
  Font(MR.fonts.albertsans_italic.fontResourceId, style = FontStyle.Italic),
  Font(MR.fonts.albertsans_bold.fontResourceId, FontWeight.Bold),
  Font(MR.fonts.albertsans_semibold.fontResourceId, FontWeight.SemiBold),
  Font(MR.fonts.albertsans_medium.fontResourceId, FontWeight.Medium),
  Font(MR.fonts.albertsans_light.fontResourceId, FontWeight.Light)
)

actual val EmojiFont: FontFamily = FontFamily.Default
