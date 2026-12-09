package chat.simplex.app

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.work.*
import chat.simplex.common.platform.TekiliTor
import chat.simplex.common.platform.torStart
import chat.simplex.common.platform.getWorkManagerInstance
import chat.simplex.common.views.helpers.AlertManager
import chat.simplex.common.views.helpers.generalGetString
import chat.simplex.res.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit

/**
 * Têkilî: the app's own update function (changes nothing in the SimpleX core).
 * Reads the update file of our own onion website (nuve/guherto.json) twice a day. If there is a higher versionCode, a
 * notification appears, and a dialog when the app is opened. "Niha nû bike" downloads the APK inside the app, checks SHA-256,
 * package name, version code and the Têkilî signing certificate fingerprint, and then opens the Android installer.
 * All requests go exclusively through the embedded Tor (SOCKS 127.0.0.1, name resolution inside the proxy);
 * without a connected Tor nothing is checked or downloaded (fail-closed).
 */
object TekiliNuvekirin {
  // Têkilî: updates only from our own onion website; the connection never leaves the Tor network
  private const val ONION = "tekilig2i5n5uxlpegusjlc3zca4xctoykyy3x2qis5w3u46gxginbad.onion"
  private const val FEED = "http://$ONION/nuve/guherto.json"
  private const val ERLAUBT = "http://$ONION/download/"
  private const val SIGNATUR_SHA256 = "74dc750783b6fb8d3a3025b1fb60fd398a1c51304fdfb9a3a7b4720329b11c4c"
  private const val KANAL = "tekili_nuvekirin"
  private const val ARBEIT = "tekili_nuvekirin_kontrol"
  private const val MAX_APK = 250L * 1024 * 1024
  private const val ABSTAND_MS = 6L * 60 * 60 * 1000   // when the app is opened, ask at most every 6 h
  const val EXTRA = "tekili_nuvekirin"

  data class Guherto(val code: Long, val nav: String, val url: String, val sha256: String, val not: String)

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  private fun prefs(ctx: Context) = ctx.getSharedPreferences("tekili_nuvekirin", Context.MODE_PRIVATE)
  private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
  private fun toast(ctx: Context, t: String) = Toast.makeText(ctx, t, Toast.LENGTH_LONG).show()
  private fun logFehler(e: Throwable) = android.util.Log.e("TEKILI_UPDATE", "check failed: ${e.javaClass.simpleName}: ${e.message?.take(120)}")

  /** HTTP client over Tor: the target host is passed unresolved to the SOCKS proxy (no local DNS lookup). */
  private fun torClient(leseZeit: Long): OkHttpClient? {
    // wait up to 60 s for Tor (cold start, background run)
    if (!TekiliTor.isConnected) {
      runCatching { torStart(allowForeground = true) }
      var waited = 0
      while (!TekiliTor.isConnected && waited < 60_000) { Thread.sleep(500); waited += 500 }
    }
    if (!TekiliTor.isConnected) return null
    return OkHttpClient.Builder()
      .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", TekiliTor.socksPort.value)))
      .connectTimeout(90, TimeUnit.SECONDS).readTimeout(leseZeit, TimeUnit.SECONDS) // building an onion circuit takes a bit longer
      .followRedirects(false).followSslRedirects(false)
      .build()
  }

  private fun eigeneVersion(ctx: Context): Long {
    val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
  }

  /** Schedule the background check (twice a day, only with network). */
  fun planBike(ctx: Context) {
    if (prefs(ctx).getString("amade", null) == null) File(ctx.filesDir, "nuvekirin").deleteRecursively()
    val req = PeriodicWorkRequestBuilder<Karker>(12, TimeUnit.HOURS)
      .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
      .build()
    ctx.getWorkManagerInstance().enqueueUniquePeriodicWork(ARBEIT, ExistingPeriodicWorkPolicy.KEEP, req)
  }

  class Karker(ctx: Context, p: WorkerParameters): CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
      val g = withContext(Dispatchers.IO) { runCatching { kontrol(applicationContext) }.onFailure { logFehler(it) }.getOrNull() }
      if (g != null) agahdari(applicationContext, g)
      return Result.success()
    }
  }

  /** Newer version on the Têkilî site? Fixed address only, only https, response at most 64 KB. */
  fun kontrol(ctx: Context): Guherto? {
    val client = torClient(20) ?: run { logFehler(IllegalStateException("tor-not-connected")); return null }
    client.newCall(Request.Builder().url(FEED).header("Cache-Control", "no-cache").build()).execute().use { antwort ->
      if (antwort.code != 200) { logFehler(IllegalStateException("http-${antwort.code}")); return null }
      val inp = antwort.body?.byteStream() ?: return null
      val bytes = inp.use {
        val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (true) { val n = it.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > 65536) return null }
        out.toByteArray()
      }
      val j = JSONObject(String(bytes, Charsets.UTF_8))
      prefs(ctx).edit().putLong("zuletzt", System.currentTimeMillis()).apply() // only after a successful fetch
      val code = j.getLong("versionCode")
      if (code <= eigeneVersion(ctx)) return null
      val abi = if (Build.SUPPORTED_ABIS.contains("arm64-v8a")) "arm64-v8a" else "armeabi-v7a"
      val a = j.getJSONObject("apk").getJSONObject(abi)
      val url = a.getString("url"); val sha = a.getString("sha256").lowercase(Locale.ROOT)
      if (!url.startsWith(ERLAUBT) || url.contains("..") || !Regex("[0-9a-f]{64}").matches(sha)) return null
      return Guherto(code, j.optString("versionName").take(40), url, sha, j.optString("not").take(500))
    }
  }

  /** Notification, only once per version. */
  fun agahdari(ctx: Context, g: Guherto) {
    val sp = prefs(ctx)
    if (sp.getLong("agahdari", 0) == g.code) return
    if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(KANAL, generalGetString(MR.strings.tekili_update_channel), NotificationManager.IMPORTANCE_DEFAULT))
    val intent = Intent(ctx, MainActivity::class.java).putExtra(EXTRA, true)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val pi = PendingIntent.getActivity(ctx, 7301, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val n = NotificationCompat.Builder(ctx, KANAL)
      .setSmallIcon(R.drawable.ntf_icon)
      .setContentTitle(generalGetString(MR.strings.tekili_update_available))
      .setContentText(String.format(generalGetString(MR.strings.tekili_update_tap_to_install), g.nav))
      .setContentIntent(pi).setAutoCancel(true).build()
    nm.notify(7301, n)
    sp.edit().putLong("agahdari", g.code).apply()
  }

  /** When the app is opened: ask once a day (always when coming from the notification). */
  fun liSerDestpeke(act: Activity, jiAgahdariye: Boolean) {
    val sp = prefs(act)
    if (!jiAgahdariye && System.currentTimeMillis() - sp.getLong("zuletzt", 0) < ABSTAND_MS) return
    scope.launch {
      val g = withContext(Dispatchers.IO) { runCatching { kontrol(act.applicationContext) }.onFailure { logFehler(it) }.getOrNull() } ?: return@launch
      val roj = "${g.code}-" + SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
      if (!jiAgahdariye && sp.getString("pace", "") == roj) return@launch
      sp.edit().putString("pace", roj).apply()
      val not = if (g.not.isNotBlank()) "\n\n${g.not}" else ""
      AlertManager.shared.showAlertDialog(
        title = generalGetString(MR.strings.tekili_update_available),
        text = String.format(generalGetString(MR.strings.tekili_update_dialog_text), g.nav, not),
        confirmText = generalGetString(MR.strings.tekili_update_now),
        onConfirm = { dakeVeSazBike(act, g) },
        dismissText = generalGetString(MR.strings.tekili_update_later),
        parseHtml = false
      )
    }
  }

  /** Continue after returning from the Android settings ("install unknown apps"). */
  fun liSerVegere(act: Activity) {
    val sp = prefs(act)
    sp.getString("amade", null)?.let { pfad ->
      sp.edit().remove("amade").apply()
      val f = File(pfad); if (f.exists()) sazBike(act, f)
      return
    }
    if (!sp.getBoolean("destur", false)) return
    if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) return
    sp.edit().putBoolean("destur", false).apply()
    liSerDestpeke(act, true)
  }

  private fun dakeVeSazBike(act: Activity, g: Guherto) {
    if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
      prefs(act).edit().putBoolean("destur", true).apply()
      toast(act, generalGetString(MR.strings.tekili_update_allow_install))
      runCatching { act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName))) }
      return
    }
    toast(act, generalGetString(MR.strings.tekili_update_downloading))
    scope.launch {
      val pel = withContext(Dispatchers.IO) { runCatching { dakeVePistrastBike(act.applicationContext, g) }.getOrNull() }
      if (pel == null) { toast(act, generalGetString(MR.strings.tekili_update_failed)); return@launch }
      // If the app is in the background by now, Android silently blocks the start; then install on the next launch.
      val sichtbar = (act as? FragmentActivity)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true
      if (sichtbar && !act.isFinishing) sazBike(act, pel) else prefs(act).edit().putString("amade", pel.path).apply()
    }
  }

  private fun sazBike(act: Activity, pel: File) {
    val uri = FileProvider.getUriForFile(act, act.packageName + ".provider", pel)
    runCatching {
      act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { toast(act, generalGetString(MR.strings.tekili_update_install_failed)) }
  }

  /** Downloads the APK, checks SHA-256, package name, version code and signature. On any error: delete the file, return null. */
  private fun dakeVePistrastBike(ctx: Context, g: Guherto): File? {
    val dir = File(ctx.filesDir, "nuvekirin").apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    val pel = File(dir, "Tekili.apk")
    if (!g.url.startsWith(ERLAUBT)) return null
    val client = torClient(120) ?: return null // over Tor only
    client.newCall(Request.Builder().url(g.url).build()).execute().use { antwort ->
      if (antwort.code != 200) return null
      val inp = antwort.body?.byteStream() ?: return null
      val md = MessageDigest.getInstance("SHA-256"); var tev = 0L
      inp.use {
        pel.outputStream().use { out ->
          val buf = ByteArray(65536)
          while (true) {
            val n = it.read(buf); if (n < 0) break
            tev += n; if (tev > MAX_APK) { pel.delete(); return null }
            md.update(buf, 0, n); out.write(buf, 0, n)
          }
        }
      }
      if (hex(md.digest()) != g.sha256) { pel.delete(); return null }
    }

    val pm = ctx.packageManager
    val pi = if (Build.VERSION.SDK_INT >= 28) pm.getPackageArchiveInfo(pel.path, PackageManager.GET_SIGNING_CERTIFICATES)
             else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(pel.path, PackageManager.GET_SIGNATURES)
    if (pi == null) { pel.delete(); return null }
    val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    var sigs = if (Build.VERSION.SDK_INT >= 28) pi.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") pi.signatures
    if (sigs.isNullOrEmpty()) sigs = @Suppress("DEPRECATION") pm.getPackageArchiveInfo(pel.path, PackageManager.GET_SIGNATURES)?.signatures
    // Without signer information nothing is installed (the pinned fingerprint also protects if the website were taken over).
    val signaturOk = !sigs.isNullOrEmpty() && sigs.all { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) == SIGNATUR_SHA256 }
    if (pi.packageName != ctx.packageName || code <= eigeneVersion(ctx) || !signaturOk) { pel.delete(); return null }
    return pel
  }
}
