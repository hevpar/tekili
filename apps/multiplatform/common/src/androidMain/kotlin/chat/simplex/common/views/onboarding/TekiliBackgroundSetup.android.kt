package chat.simplex.common.views.onboarding

import android.Manifest
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.platform.*
import com.google.accompanist.permissions.*

@Composable
actual fun rememberTekiliNtfRequester(onResult: () -> Unit): TekiliNtfRequester {
  val currentOnResult by rememberUpdatedState(onResult)
  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) currentOnResult() }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  if (Build.VERSION.SDK_INT < 33) {
    // no runtime question before Android 13: notifications can only be switched on in the settings
    return remember {
      object : TekiliNtfRequester {
        override val systemDialogPossible = false
        override fun request() = platform.androidTekiliFixBackground(TekiliBackgroundProblem.NOTIFICATIONS_OFF)
      }
    }
  }
  val requests by remember { appPrefs.tekiliNtfRequests.state }
  val state = rememberPermissionState(Manifest.permission.POST_NOTIFICATIONS) { _ ->
    appPrefs.tekiliNtfRequests.set(appPrefs.tekiliNtfRequests.get() + 1)
    currentOnResult()
  }
  // Android shows its window until it was refused twice: before the first question, and while it asks for a reason
  val rationale = (state.status as? PermissionStatus.Denied)?.shouldShowRationale == true
  // granted but switched off in the settings: only the settings can switch it on again
  val possible = !state.status.isGranted && (requests == 0 || rationale)
  return object : TekiliNtfRequester {
    override val systemDialogPossible = possible
    override fun request() {
      if (possible) {
        runCatching { state.launchPermissionRequest() }.onFailure { platform.androidTekiliFixBackground(TekiliBackgroundProblem.NOTIFICATIONS_OFF) }
      } else {
        platform.androidTekiliFixBackground(TekiliBackgroundProblem.NOTIFICATIONS_OFF)
      }
    }
  }
}

@Composable
actual fun rememberTekiliResumed(): State<Boolean> {
  val lifecycleOwner = LocalLifecycleOwner.current
  val resumed = remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, _ -> resumed.value = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  return resumed
}
