package chat.simplex.common.platform

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

// Tor Browser for Android, stable and alpha (listed in <queries> of the manifest)
private val TOR_BROWSERS = listOf("org.torproject.torbrowser", "org.torproject.torbrowser_alpha")

actual fun tekiliOpenInTorBrowser(url: String): Boolean {
  val ctx = mainActivity.get() ?: androidAppContext
  val pkg = TOR_BROWSERS.firstOrNull {
    try { ctx.packageManager.getPackageInfo(it, 0); true } catch (e: PackageManager.NameNotFoundException) { false }
  } ?: return false
  val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg)
  if (ctx !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  return runCatching { ctx.startActivity(intent) }.isSuccess
}
