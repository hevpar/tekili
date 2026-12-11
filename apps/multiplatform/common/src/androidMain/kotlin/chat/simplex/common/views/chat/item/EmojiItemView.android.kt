package chat.simplex.common.views.chat.item

import androidx.compose.runtime.Composable
import chat.simplex.common.views.helpers.TextWithTekiliFlags
import chat.simplex.common.views.helpers.tekiliEmojiCount

@Composable
actual fun EmojiText(text: String) {
  val s = text.trim()
  TextWithTekiliFlags(s, style = if (tekiliEmojiCount(s) < 4) largeEmojiFont else mediumEmojiFont)
}
