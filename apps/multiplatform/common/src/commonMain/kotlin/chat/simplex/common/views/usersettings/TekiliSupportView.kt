package chat.simplex.common.views.usersettings

import SectionBottomSpacer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.simplex.common.BuildConfigCommon
import chat.simplex.common.platform.*
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.*
import chat.simplex.common.views.newchat.QRCode
import chat.simplex.res.*
import dev.icerock.moko.resources.StringResource
import dev.icerock.moko.resources.compose.painterResource
import dev.icerock.moko.resources.compose.stringResource

/**
 * Têkilî: "Support". Donation addresses are build values (gradle.properties tekili.spende.xmr / .btc / .sol, checked in
 * common/build.gradle.kts). Nothing is loaded or sent: the page only shows the addresses, a QR code and a copy button.
 */
object TekiliSupport {
  val xmr: String = BuildConfigCommon.TEKILI_SPENDE_XMR
  val btc: String = BuildConfigCommon.TEKILI_SPENDE_BTC
  val sol: String = BuildConfigCommon.TEKILI_SPENDE_SOL
  val configured: Boolean get() = xmr.isNotEmpty() || btc.isNotEmpty() || sol.isNotEmpty()
}

@Composable
fun TekiliSupportView() {
  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.tekili_support))
    Column(Modifier.padding(horizontal = DEFAULT_PADDING)) {
      Text(stringResource(MR.strings.tekili_support_intro), color = MaterialTheme.colors.onBackground, lineHeight = 22.sp)
      Spacer(Modifier.height(10.dp))
      Text(stringResource(MR.strings.tekili_support_privacy), color = MaterialTheme.colors.secondary, lineHeight = 21.sp)
    }
    // Monero first: it is the private way
    if (TekiliSupport.xmr.isNotEmpty()) {
      DonationCard("Monero", MR.strings.tekili_support_xmr_text, TekiliSupport.xmr, "monero:${TekiliSupport.xmr}", privateBadge = true)
    }
    // Bitcoin and Solana are public; the hint to Monero only makes sense when a Monero address is there
    val publicHint = if (TekiliSupport.xmr.isNotEmpty()) MR.strings.tekili_support_use_monero else null
    if (TekiliSupport.btc.isNotEmpty()) {
      DonationCard("Bitcoin", MR.strings.tekili_support_btc_text, TekiliSupport.btc, "bitcoin:${TekiliSupport.btc}", privateBadge = false, hint = publicHint)
    }
    if (TekiliSupport.sol.isNotEmpty()) {
      DonationCard("Solana", MR.strings.tekili_support_sol_text, TekiliSupport.sol, "solana:${TekiliSupport.sol}", privateBadge = false, hint = publicHint)
    }
    SectionBottomSpacer()
  }
}

@Composable
private fun DonationCard(name: String, text: StringResource, address: String, qrContent: String, privateBadge: Boolean, hint: StringResource? = null) {
  val clipboard = LocalClipboardManager.current
  Column(
    Modifier.padding(horizontal = DEFAULT_PADDING).padding(top = DEFAULT_PADDING).fillMaxWidth()
      .background(MaterialTheme.colors.secondary.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
      .border(1.dp, MaterialTheme.colors.secondary.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
      .padding(14.dp)
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(name, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, color = MaterialTheme.colors.onBackground)
      if (privateBadge) {
        Spacer(Modifier.width(10.dp))
        Text(
          stringResource(MR.strings.tekili_support_xmr_private),
          Modifier.background(TekiliGreen.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
          color = tekiliTextGreen(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold
        )
      }
    }
    Spacer(Modifier.height(6.dp))
    Text(
      if (hint == null) stringResource(text) else stringResource(text) + " " + stringResource(hint),
      color = MaterialTheme.colors.onBackground, lineHeight = 21.sp
    )
    Spacer(Modifier.height(10.dp))
    QRCode(qrContent, small = true, padding = PaddingValues(vertical = DEFAULT_PADDING_HALF), withLogo = false)
    SelectionContainer {
      Text(
        address,
        Modifier.fillMaxWidth().background(MaterialTheme.colors.background, RoundedCornerShape(14.dp)).padding(12.dp),
        fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colors.onBackground
      )
    }
    Spacer(Modifier.height(10.dp))
    Button(
      onClick = {
        clipboard.setText(AnnotatedString(address))
        showToast(generalGetString(MR.strings.copied))
      },
      modifier = Modifier.heightIn(min = 44.dp),
      shape = RoundedCornerShape(50),
      elevation = null,
      colors = ButtonDefaults.buttonColors(backgroundColor = TekiliGreenDeep, contentColor = Color.White)
    ) {
      Icon(painterResource(MR.images.ic_content_copy), null, Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text(stringResource(MR.strings.tekili_support_copy), fontWeight = FontWeight.SemiBold)
    }
  }
}
