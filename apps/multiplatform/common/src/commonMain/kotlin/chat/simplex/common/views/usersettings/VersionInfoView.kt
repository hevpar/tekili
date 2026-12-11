package chat.simplex.common.views.usersettings

import chat.simplex.common.platform.TEKILI_SHOW_SIMPLEX_EXTRAS

import SectionBottomSpacer
import SectionDividerSpaced
import SectionView
import itemHPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.icerock.moko.resources.compose.stringResource
import chat.simplex.common.BuildConfigCommon
import chat.simplex.common.model.ChatModel
import chat.simplex.common.model.CoreVersionInfo
import chat.simplex.common.platform.ColumnWithScrollBar
import chat.simplex.common.platform.appPlatform
import chat.simplex.common.platform.chatModel
import chat.simplex.common.ui.theme.DEFAULT_PADDING_HALF
import chat.simplex.common.views.helpers.AppBarTitle
import chat.simplex.res.*

@Composable
fun VersionInfoView(
  showSettingsModal: (@Composable (ChatModel) -> Unit) -> (() -> Unit),
  withAuth: (title: String, desc: String, block: () -> Unit) -> Unit,
) {
  val versionInfo = remember { mutableStateOf<CoreVersionInfo?>(null) }
  LaunchedEffect(Unit) {
    versionInfo.value = chatModel.controller.apiGetVersion()
  }
  // Têkilî: developer tools (console etc.) are hidden; seven taps on the version info show them
  // until the view is closed. Whoever has turned on developer options permanently always sees them.
  val devTools = remember { chatModel.controller.appPrefs.developerTools.state }
  var tipp by remember { mutableStateOf(0) }
  ColumnWithScrollBar {
    AppBarTitle(stringResource(MR.strings.app_version_title))
    SectionView {
      Column(Modifier.clickable { if (tipp < 7) tipp += 1 }.padding(horizontal = itemHPadding, vertical = DEFAULT_PADDING_HALF)) {
        if (appPlatform.isAndroid) {
          Text(String.format(stringResource(MR.strings.app_version_name), BuildConfigCommon.ANDROID_VERSION_NAME))
          Text(String.format(stringResource(MR.strings.app_version_code), BuildConfigCommon.ANDROID_VERSION_CODE))
        } else {
          Text(String.format(stringResource(MR.strings.app_version_name), BuildConfigCommon.DESKTOP_VERSION_NAME))
          Text(String.format(stringResource(MR.strings.app_version_code), BuildConfigCommon.DESKTOP_VERSION_CODE))
        }
        versionInfo.value?.let { info ->
          Text(String.format(stringResource(MR.strings.core_version), info.version))
          val simplexmqCommit = if (info.simplexmqCommit.length >= 7) info.simplexmqCommit.substring(startIndex = 0, endIndex = 7) else info.simplexmqCommit
          if (TEKILI_SHOW_SIMPLEX_EXTRAS) Text(String.format(stringResource(MR.strings.core_simplexmq_version), info.simplexmqVersion, simplexmqCommit)) // Têkilî: no name of the underlying project in the version display
        }
      }
    }
    SectionDividerSpaced()
    SectionView(stringResource(MR.strings.tekili_developer_title)) {
      Text(stringResource(MR.strings.tekili_developer_text), Modifier.padding(horizontal = itemHPadding, vertical = DEFAULT_PADDING_HALF))
    }
    if (devTools.value || tipp >= 7) {
      SectionDividerSpaced()
      AdvancedSettingsAppSection(showSettingsModal, withAuth)
    }
    SectionBottomSpacer()
  }
}
