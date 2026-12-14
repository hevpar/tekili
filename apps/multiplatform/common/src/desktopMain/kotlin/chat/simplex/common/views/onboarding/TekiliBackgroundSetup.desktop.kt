package chat.simplex.common.views.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

// the desktop never shows the setup screen; nothing to ask
@Composable
actual fun rememberTekiliNtfRequester(onResult: () -> Unit): TekiliNtfRequester = remember {
  object : TekiliNtfRequester {
    override val systemDialogPossible = false
    override fun request() {}
  }
}

@Composable
actual fun rememberTekiliResumed(): State<Boolean> = remember { mutableStateOf(true) }
