package chat.simplex.common.platform

import androidx.compose.ui.graphics.ImageBitmap
import chat.simplex.res.*

actual fun tekiliHausBitmap(landscape: Boolean): ImageBitmap? =
  (if (landscape) MR.images.wallpaper_tekili_haus_quer else MR.images.wallpaper_tekili_haus).toComposeImageBitmap()
