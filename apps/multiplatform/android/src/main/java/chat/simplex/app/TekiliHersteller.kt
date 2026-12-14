package chat.simplex.app

import android.content.ComponentName
import android.content.Intent
import chat.simplex.common.platform.Log
import chat.simplex.common.platform.TAG
import chat.simplex.common.platform.TekiliVendor
import chat.simplex.common.platform.androidAppContext

/*
 * Têkilî: phone makers that stop background apps with their own block, on top of Android's battery optimization.
 * The pages below are the known ones for "autostart" or "background apps". Each is only started when Android
 * resolves it to an exported, enabled activity of that maker's package (listed in <queries> of the manifest),
 * so the app never relies on a guess; otherwise the caller opens the app's own settings page.
 */

fun tekiliVendorOf(manufacturer: String?, brand: String?): TekiliVendor? {
  val names = listOfNotNull(manufacturer, brand).map { it.lowercase() }
  fun any(vararg keys: String) = names.any { n -> keys.any { n.contains(it) } }
  return when {
    any("xiaomi", "redmi", "poco") -> TekiliVendor.XIAOMI
    any("huawei", "honor") -> TekiliVendor.HUAWEI
    any("oppo", "realme", "oneplus") -> TekiliVendor.OPPO
    any("vivo", "iqoo") -> TekiliVendor.VIVO
    any("samsung") -> TekiliVendor.SAMSUNG
    else -> null
  }
}

val TEKILI_VENDOR_PAGES: Map<TekiliVendor, List<ComponentName>> = mapOf(
  TekiliVendor.XIAOMI to listOf(
    ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
  ),
  TekiliVendor.HUAWEI to listOf(
    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
    ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
  ),
  TekiliVendor.OPPO to listOf(
    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
    ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
    ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
    ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
    ComponentName("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
  ),
  TekiliVendor.VIVO to listOf(
    ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
    ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
  ),
  TekiliVendor.SAMSUNG to listOf(
    ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
    ComponentName("com.samsung.android.sm", "com.samsung.android.sm.battery.ui.BatteryActivity"),
  ),
)

/** Starts [component] only if it exists, is enabled and exported; any failure counts as "not started". */
fun tekiliStartExportedActivity(component: ComponentName): Boolean = runCatching {
  val pm = androidAppContext.packageManager
  val info = pm.getActivityInfo(component, 0)
  if (!info.exported || !info.enabled || !info.applicationInfo.enabled) return false
  androidAppContext.startActivity(Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  true
}.getOrElse {
  Log.i(TAG, "Têkilî: maker page not available: ${it.javaClass.simpleName}")
  false
}
