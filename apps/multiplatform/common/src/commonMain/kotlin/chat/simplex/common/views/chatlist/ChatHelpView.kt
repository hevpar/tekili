package chat.simplex.common.views.chatlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import dev.icerock.moko.resources.compose.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.icerock.moko.resources.compose.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.desktop.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.ui.theme.SimpleXTheme
import chat.simplex.common.ui.theme.TekiliDiamond
import chat.simplex.common.ui.theme.tekiliTextGreen
import chat.simplex.common.views.helpers.annotatedStringResource
import chat.simplex.common.views.onboarding.ReadableTextWithLink
import chat.simplex.common.views.usersettings.MarkdownHelpView
import chat.simplex.common.views.usersettings.simplexTeamUri
import chat.simplex.res.*

val bold = SpanStyle(fontWeight = FontWeight.Bold)

@Composable
fun ChatHelpView(addContact: (() -> Unit)? = null) {
  // Têkilî: help in four short steps, matching our own UI (golden button, invitation, radio)
  Column(
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Text(stringResource(MR.strings.thank_you_for_installing_simplex), lineHeight = 22.sp)
    HelpStep(MR.images.ic_person_add, stringResource(MR.strings.tekili_help_invite_title), stringResource(MR.strings.tekili_help_invite_text), addContact)
    HelpStep(MR.images.ic_qr_code_scanner, stringResource(MR.strings.tekili_help_join_title), stringResource(MR.strings.tekili_help_join_text))
    HelpStep(MR.images.ic_tekili_funk, stringResource(MR.strings.tekili_help_funk_title), stringResource(MR.strings.tekili_help_funk_text))
    HelpStep(MR.images.ic_lock, stringResource(MR.strings.tekili_help_safe_title), stringResource(MR.strings.tekili_help_safe_text))

    Column(
      Modifier.padding(vertical = 24.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Text(stringResource(MR.strings.markdown_in_messages), style = MaterialTheme.typography.h2)
      MarkdownHelpView()
    }
  }
}

@Composable
private fun HelpStep(icon: dev.icerock.moko.resources.ImageResource, title: String, text: String, onClick: (() -> Unit)? = null) {
  Row(
    Modifier.padding(top = 18.dp),
    verticalAlignment = Alignment.Top
  ) {
    TekiliDiamond(44.dp, MaterialTheme.colors.primary.copy(alpha = 0.13f)) {
      Icon(painterResource(icon), null, Modifier.size(20.dp), tint = tekiliTextGreen())
    }
    Spacer(Modifier.width(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(title, style = MaterialTheme.typography.h3, fontWeight = FontWeight.SemiBold)
      Text(text, lineHeight = 22.sp)
    }
  }
}

@Preview/*(
  uiMode = Configuration.UI_MODE_NIGHT_YES,
  showBackground = true,
  name = "Dark Mode"
)*/
@Composable
fun PreviewChatHelpLayout() {
  SimpleXTheme {
    ChatHelpView {}
  }
}
