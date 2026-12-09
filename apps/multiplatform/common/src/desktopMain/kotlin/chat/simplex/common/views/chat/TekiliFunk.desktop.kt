package chat.simplex.common.views.chat

import androidx.compose.runtime.Composable

@Composable
actual fun rememberTekiliMicRequest(): () -> Unit = {}

/** Têkilî: radio is only available on the phone for now (recording and AMR-WB encoder are missing on desktop). */
actual val tekiliFunkSupported: Boolean = false

actual fun createFunkAudioEngine(): FunkAudioEngine = object : FunkAudioEngine {
  override fun startCapture(onFrames: (ByteArray) -> Unit, onLevel: (Float) -> Unit): Boolean = false
  override fun stopCapture() {}
  override fun beginRx() {}
  override fun play(frames: ByteArray) {}
  override fun endRx(onIdle: () -> Unit) { onIdle() }
  override fun tone(tone: FunkTone) {}
  override fun flush() {}
  override fun release() {}
}
