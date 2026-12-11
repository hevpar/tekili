package chat.simplex.common.platform

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import chat.simplex.res.*

/**
 * The picture sits in drawable-xxxhdpi. Decoded the usual way, Android shrinks it to the screen density first
 * (about 0.66 on a 420 dpi phone) and the FILL scaling then enlarges it again, which made the photo soft.
 * Decoding with inScaled = false keeps every pixel.
 */
actual fun tekiliHausBitmap(landscape: Boolean): ImageBitmap? = runCatching {
  val res = if (landscape) MR.images.wallpaper_tekili_haus_quer else MR.images.wallpaper_tekili_haus
  val options = BitmapFactory.Options().apply { inScaled = false }
  BitmapFactory.decodeResource(androidAppContext.resources, res.drawableResId, options)?.asImageBitmap()
}.onFailure { Log.e(TAG, "Têkilî: house photo not loaded: ${it.javaClass.simpleName}") }.getOrNull()
