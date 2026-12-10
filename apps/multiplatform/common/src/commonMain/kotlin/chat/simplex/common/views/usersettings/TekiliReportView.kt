package chat.simplex.common.views.usersettings

import SectionBottomSpacer
import SectionItemView
import SectionTextFooter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.*
import chat.simplex.res.*
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Têkilî: form "Report a problem". Description up to [TekiliHelp.MAX_DESCRIPTION] characters and a visible
 * technical block that can be switched off. Sending: [TekiliHelp.send] (always incognito).
 */
@Composable
fun TekiliReportView(close: () -> Unit) {
  var description by rememberSaveable { mutableStateOf("") }
  var withTechnical by rememberSaveable { mutableStateOf(true) }
  var sending by remember { mutableStateOf(false) }
  var problem by remember { mutableStateOf<String?>(null) }
  val technical = remember { TekiliHelp.technicalBlock() }
  val tooShort = description.trim().length < 3

  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.tekili_report_problem))
    Column(Modifier.padding(horizontal = DEFAULT_PADDING)) {
      Text(stringResource(MR.strings.tekili_report_intro), color = MaterialTheme.colors.onBackground, lineHeight = 22.sp)
      Spacer(Modifier.height(DEFAULT_PADDING))
      OutlinedTextField(
        value = description,
        onValueChange = { description = it.take(TekiliHelp.MAX_DESCRIPTION); problem = null },
        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
        placeholder = { Text(stringResource(MR.strings.tekili_report_placeholder), color = MaterialTheme.colors.secondary) },
        enabled = !sending,
        shape = RoundedCornerShape(18.dp),
        textStyle = MaterialTheme.typography.body1.copy(color = MaterialTheme.colors.onBackground),
        colors = TextFieldDefaults.outlinedTextFieldColors(focusedBorderColor = tekiliTextGreen(), cursorColor = tekiliTextGreen()),
      )
      Text(
        "${description.length} / ${TekiliHelp.MAX_DESCRIPTION}",
        Modifier.fillMaxWidth().padding(top = 4.dp),
        color = MaterialTheme.colors.secondary,
        fontSize = 12.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.End
      )
    }
    Spacer(Modifier.height(DEFAULT_PADDING_HALF))
    PreferenceToggle(stringResource(MR.strings.tekili_report_tech_toggle), disabled = sending, checked = withTechnical) { withTechnical = it }
    if (withTechnical) {
      SelectionContainer {
        Text(
          technical,
          Modifier
            .padding(horizontal = DEFAULT_PADDING)
            .fillMaxWidth()
            .background(MaterialTheme.colors.secondary.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
            .padding(12.dp),
          fontFamily = FontFamily.Monospace,
          fontSize = 12.sp,
          lineHeight = 17.sp,
          color = MaterialTheme.colors.onBackground
        )
      }
    }
    SectionTextFooter(stringResource(MR.strings.tekili_report_tech_footer))

    Column(Modifier.padding(horizontal = DEFAULT_PADDING).padding(top = DEFAULT_PADDING)) {
      problem?.let {
        Text(it, color = MaterialTheme.colors.error, modifier = Modifier.padding(bottom = DEFAULT_PADDING_HALF))
      }
      fun submit(mode: TekiliHelp.Mode) {
        sending = true
        problem = null
        // exactly the block the user sees above, not a fresh one
        val text = TekiliHelp.message(description, if (withTechnical) technical else null)
        withBGApi {
          val outcome = TekiliHelp.send(text, mode)
          withContext(Dispatchers.Main) {
            sending = false
            when (outcome) {
              TekiliHelp.Outcome.SENT -> {
                close()
                AlertManager.shared.showAlertMsg(
                  generalGetString(MR.strings.tekili_report_sent_title),
                  generalGetString(MR.strings.tekili_report_sent_text)
                )
              }
              TekiliHelp.Outcome.PENDING -> {
                // queued in the core and sent by itself; closing prevents a second copy
                close()
                AlertManager.shared.showAlertMsg(
                  generalGetString(MR.strings.tekili_report_pending_title),
                  generalGetString(MR.strings.tekili_report_pending_text)
                )
              }
              TekiliHelp.Outcome.NOT_INCOGNITO -> showNotIncognitoAlert { submit(it) }
              TekiliHelp.Outcome.STILL_CONNECTING -> problem = generalGetString(MR.strings.tekili_report_connecting)
              TekiliHelp.Outcome.FAILED -> problem = generalGetString(MR.strings.tekili_report_failed)
            }
          }
        }
      }
      Button(
        onClick = {
          if (tooShort) {
            problem = generalGetString(MR.strings.tekili_report_empty)
            return@Button
          }
          submit(TekiliHelp.Mode.NORMAL)
        },
        enabled = !sending,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(50),
        elevation = null,
        colors = ButtonDefaults.buttonColors(backgroundColor = TekiliGreenDeep, contentColor = Color.White)
      ) {
        if (sending) {
          CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
          Spacer(Modifier.width(10.dp))
          Text(stringResource(MR.strings.tekili_report_sending), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        } else {
          Icon(painterResource(MR.images.ic_report), null, Modifier.size(20.dp))
          Spacer(Modifier.width(10.dp))
          Text(stringResource(MR.strings.tekili_report_send), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        }
      }
    }
    SectionTextFooter(stringResource(MR.strings.tekili_report_retention))
    SectionBottomSpacer()
  }
}

/** The existing Hevpar chat shows the own profile: open a new chat with a random name, or send with the profile. */
private fun showNotIncognitoAlert(choose: (TekiliHelp.Mode) -> Unit) {
  AlertManager.shared.showAlertDialogButtonsColumn(
    title = generalGetString(MR.strings.tekili_report_not_incognito_title),
    text = generalGetString(MR.strings.tekili_report_not_incognito_text),
    buttons = {
      Column {
        SectionItemView({
          AlertManager.shared.hideAlert()
          choose(TekiliHelp.Mode.NEW_INCOGNITO_CHAT)
        }) {
          Text(generalGetString(MR.strings.tekili_report_new_chat), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colors.primary)
        }
        SectionItemView({
          AlertManager.shared.hideAlert()
          choose(TekiliHelp.Mode.WITH_PROFILE)
        }) {
          Text(generalGetString(MR.strings.tekili_report_send_with_profile), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colors.primary)
        }
        SectionItemView({ AlertManager.shared.hideAlert() }) {
          Text(generalGetString(MR.strings.cancel_verb), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colors.primary)
        }
      }
    }
  )
}
