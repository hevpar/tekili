package chat.simplex.common.views.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import chat.simplex.common.views.helpers.TekiliFlag
import chat.simplex.common.views.helpers.TekiliFlagKind
import chat.simplex.common.views.helpers.TekiliSun

// Android keyboards have their own emoji panel, but none of them offers the Kurdistan flags.
// Têkilî: a small button with the sun of the flag opens both flags; the rest stays with the keyboard.
@Composable
actual fun ComposeEmojiButton(pickerShown: MutableState<Boolean>, enabled: Boolean, onEmoji: (String) -> Unit) {
  Box {
    IconButton(onClick = { pickerShown.value = !pickerShown.value }, enabled = enabled, modifier = Modifier.size(40.dp)) {
      TekiliSun(
        Modifier
          .size(22.dp)
          .alpha(if (enabled) 1f else 0.4f)
          .semantics { contentDescription = "Kurdistan" }
      )
    }
    DropdownMenu(
      expanded = pickerShown.value,
      onDismissRequest = { pickerShown.value = false },
    ) {
      Text(
        "Kurdistan",
        style = MaterialTheme.typography.caption,
        color = MaterialTheme.colors.secondary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
      )
      Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TekiliFlagKind.entries.forEach { kind ->
          Box(
            Modifier
              .clip(RoundedCornerShape(8.dp))
              .clickable {
                onEmoji(kind.sequence)
                pickerShown.value = false
              }
              .padding(8.dp)
              .semantics { contentDescription = if (kind == TekiliFlagKind.Kurdistan) "flag: Kurdistan" else "flag: Kurdish tricolor" }
          ) {
            TekiliFlag(kind, Modifier.height(36.dp))
          }
        }
      }
    }
  }
}
