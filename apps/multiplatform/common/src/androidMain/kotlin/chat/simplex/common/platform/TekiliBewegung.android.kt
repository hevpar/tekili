package chat.simplex.common.platform

import android.provider.Settings

actual fun tekiliReduceMotion(): Boolean =
  runCatching { Settings.Global.getFloat(androidAppContext.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
