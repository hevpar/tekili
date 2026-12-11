package chat.simplex.common.platform

import androidx.compose.ui.graphics.ImageBitmap

/**
 * Têkilî: the built-in house photo, decoded at its own pixel size.
 * [landscape] picks the wide picture (tablets, phones turned sideways, desktop); otherwise the tall one for upright phones.
 */
expect fun tekiliHausBitmap(landscape: Boolean): ImageBitmap?
