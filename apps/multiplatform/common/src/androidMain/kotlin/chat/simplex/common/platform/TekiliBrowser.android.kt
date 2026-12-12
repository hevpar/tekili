package chat.simplex.common.platform

import android.content.Intent
import android.net.Uri

// Tor Browser for Android, stable first, then alpha (both listed in <queries> of the manifest)
private val TOR_BROWSERS = listOf("org.torproject.torbrowser", "org.torproject.torbrowser_alpha")

/**
 * Tries the Tor Browsers in this order and stops at the first one that opens the page. One that is missing, switched
 * off or fails to start is skipped. False only when none of them could open it.
 */
actual fun tekiliOpenInTorBrowser(url: String): Boolean {
  val ctx = mainActivity.get() ?: androidAppContext
  for (pkg in TOR_BROWSERS) {
    val enabled = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).enabled }.getOrDefault(false)
    if (!enabled) continue
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg)
    if (ctx !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { ctx.startActivity(intent) }.isSuccess) return true
  }
  return false
}
