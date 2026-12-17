package chat.simplex.app

import SectionItemView
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.work.*
import chat.simplex.common.platform.TekiliTor
import chat.simplex.common.platform.torStart
import chat.simplex.common.platform.getWorkManagerInstance
import chat.simplex.common.ui.theme.DEFAULT_PADDING
import chat.simplex.common.views.helpers.AlertManager
import chat.simplex.common.views.helpers.generalGetString
import chat.simplex.res.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import okhttp3.Call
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
 * The announcement itself is signed (guherto.json.sig, see [TekiliNuvekirinImze]); without a valid signature nothing is
 * shown. An announcement lower than the highest one seen so far is ignored, and the APK must carry exactly the announced
 * version code (since 39515 the one of the APK for this device, from "apkAbi").
 * All requests go exclusively through the embedded Tor (SOCKS 127.0.0.1, name resolution inside the proxy);
 * without a connected Tor nothing is checked or downloaded (fail-closed).
 * Built with -Ptekili.self_update=false (F-Droid) the whole function is off: no check, no download, no dialog, no
 * background job, no install permission. Updates then come from F-Droid.
 */
object TekiliNuvekirin {
  /** false in the F-Droid build (gradle.properties tekili.self_update). */
  val aktiv: Boolean = BuildConfig.TEKILI_SELF_UPDATE
  // Têkilî: updates only from our own onion website; the connection never leaves the Tor network
  private const val ONION = "tekilig2i5n5uxlpegusjlc3zca4xctoykyy3x2qis5w3u46gxginbad.onion"
  private const val FEED = "http://$ONION/nuve/guherto.json"
  private const val FEED_IMZE = "$FEED.sig"
  /**
   * Public key for the signature of the announcement (ECDSA P-256, X.509/SPKI, Base64), from
   * werkzeug/ankuendigung-schluessel.sh. Empty or invalid means: no announcement is accepted.
   */
  private const val ANKUENDIGUNG_SCHLUESSEL = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE2mh3pnO+DFr2RCtrB4OUOc30iRouKOZTV/X9NGGREL/fsBc0CyZFwZZL6NLhJSA1JqKyBcds3wbFAB6cFUjDSA=="
  private const val ERLAUBT = "http://$ONION/download/"
  private const val SIGNATUR_SHA256 = "74dc750783b6fb8d3a3025b1fb60fd398a1c51304fdfb9a3a7b4720329b11c4c"
  private const val KANAL = "tekili_nuvekirin"
  private const val ARBEIT = "tekili_nuvekirin_kontrol"
  private const val MAX_APK = 250L * 1024 * 1024
  private const val ABSTAND_MS = 6L * 60 * 60 * 1000   // when the app is opened, ask at most every 6 h after a good check
  private const val ABSTAND_PISTI_SERNEKETINE_MS = 30L * 60 * 1000 // and at most every 30 min after a failed one
  private val HOECHST = Any() // one lock for the highest announced version, background check and app start alike
  const val EXTRA = "tekili_nuvekirin"
  private const val AGAHDARI = 7301
  private const val AGAHDARI_PESVE = 7302

  data class Guherto(val code: Long, val nav: String, val url: String, val sha256: String, val not: String)

  /** Download state, shown in the progress dialog and in the ongoing notification. */
  sealed class Rews {
    object GireDide: Rews()
    data class TeDaxistin(val tev: Long, val hemu: Long): Rews() // hemu <= 0: the server sent no size
    object TeKontrolkirin: Rews()
    object Qediya: Rews()
    object Tekcu: Rews()
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
  private val rews = MutableStateFlow<Rews?>(null)
  private var kar: Job? = null           // the running download; only one at a time
  @Volatile private var betal = false    // set by "Cancel", read by the download thread
  @Volatile private var bang: Call? = null
  private var dialogVekiri = false        // main thread only
  private fun prefs(ctx: Context) = ctx.getSharedPreferences("tekili_nuvekirin", Context.MODE_PRIVATE)
  private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
  private fun toast(ctx: Context, t: String) = Toast.makeText(ctx, t, Toast.LENGTH_LONG).show()
  private fun logFehler(e: Throwable) = android.util.Log.e("TEKILI_UPDATE", "check failed: ${e.javaClass.simpleName}: ${e.message?.take(120)}")

  /** HTTP client over Tor: the target host is passed unresolved to the SOCKS proxy (no local DNS lookup). */
  private fun torClient(leseZeit: Long, betalDibe: Boolean = false): OkHttpClient? {
    // wait up to 60 s for Tor (cold start, background run)
    if (!TekiliTor.isConnected) {
      runCatching { torStart(allowForeground = true) }
      var waited = 0
      while (!TekiliTor.isConnected && waited < 60_000 && !(betalDibe && betal)) { Thread.sleep(500); waited += 500 }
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
    if (!aktiv) { ctx.getWorkManagerInstance().cancelUniqueWork(ARBEIT); return }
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

  /** A small file from the fixed address, at most [max] bytes; null on any other answer than 200. */
  private fun bixwine(client: OkHttpClient, url: String, max: Int): ByteArray? {
    client.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { antwort ->
      if (antwort.code != 200) { logFehler(IllegalStateException("http-${antwort.code}")); return null }
      val inp = antwort.body?.byteStream() ?: return null
      return inp.use {
        val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (true) { val n = it.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) return null }
        out.toByteArray()
      }
    }
  }

  /** Raises the highest announced version seen, never lowers it, and returns the value from before. */
  private fun bilindtirinBilindBike(ctx: Context, code: Long): Long = synchronized(HOECHST) {
    val sp = prefs(ctx)
    val berê = sp.getLong("bilindtirin", 0)
    val nû = TekiliNuvekirinImze.bilindtirinNu(berê, code)
    if (nû != berê) sp.edit().putLong("bilindtirin", nû).commit()
    berê
  }

  private fun bilindtirin(ctx: Context): Long = synchronized(HOECHST) { prefs(ctx).getLong("bilindtirin", 0) }

  /** A failed check: the next try from the app start waits [ABSTAND_PISTI_SERNEKETINE_MS]. */
  private fun serneket(ctx: Context, sedem: String) {
    logFehler(IllegalStateException(sedem))
    prefs(ctx).edit().putLong("serneketin", System.currentTimeMillis()).apply()
  }

  /** Newer version on the Têkilî site? Fixed address only, response at most 64 KB, signed announcement only. */
  fun kontrol(ctx: Context): Guherto? = if (!aktiv) null else try {
    kontrolBike(ctx)
  } catch (e: Exception) {
    prefs(ctx).edit().putLong("serneketin", System.currentTimeMillis()).apply()
    throw e
  }

  private fun kontrolBike(ctx: Context): Guherto? {
    // without a valid key nothing is accepted, so nothing needs to be fetched
    if (!TekiliNuvekirinImze.mifteDurist(ANKUENDIGUNG_SCHLUESSEL)) { serneket(ctx, "announcement-key-invalid"); return null }
    val client = torClient(20) ?: run { serneket(ctx, "tor-not-connected"); return null }
    val bytes = bixwine(client, FEED, 65536) ?: run { serneket(ctx, "announcement-missing"); return null }
    // the log only says what failed, never what the files contain
    val imze = bixwine(client, FEED_IMZE, 1024) ?: run { serneket(ctx, "announcement-signature-missing"); return null }
    if (!TekiliNuvekirinImze.rast(bytes, String(imze, Charsets.US_ASCII), ANKUENDIGUNG_SCHLUESSEL)) {
      serneket(ctx, "announcement-signature-invalid"); return null
    }
    val sp = prefs(ctx)
    sp.edit().putLong("zuletzt", System.currentTimeMillis()).apply() // only after a valid signature
    val j = JSONObject(String(bytes, Charsets.UTF_8))
    val abi = if (Build.SUPPORTED_ABIS.contains("arm64-v8a")) "arm64-v8a" else "armeabi-v7a"
    // Since 39515 every APK has its own versionCode (× 10 + ABI), announced in "apkAbi". "apk" with the common versionCode
    // on top stays for the versions up to 39514, which take only an APK carrying exactly that code; for armeabi-v7a it
    // may therefore point to a bridge APK with the arm64 code. This version never takes that one.
    val a = (j.optJSONObject("apkAbi") ?: j.getJSONObject("apk")).getJSONObject(abi)
    val code = TekiliNuvekirinImze.kodaApk(if (a.has("versionCode")) a.getLong("versionCode") else null, j.getLong("versionCode"))
    val berê = bilindtirinBilindBike(ctx, code)
    if (code < berê) { logFehler(IllegalStateException("announcement-older-than-seen")); return null }
    if (!TekiliNuvekirinImze.derbasDibe(code, eigeneVersion(ctx), berê)) return null
    val url = a.getString("url"); val sha = a.getString("sha256").lowercase(Locale.ROOT)
    if (!url.startsWith(ERLAUBT) || url.contains("..") || !Regex("[0-9a-f]{64}").matches(sha)) return null
    return Guherto(code, j.optString("versionName").take(40), url, sha, j.optString("not").take(500))
  }

  /** Notification manager with the update channel, or null without notification permission. */
  private fun kanal(ctx: Context): NotificationManager? {
    if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return null
    val nm = ctx.getSystemService(NotificationManager::class.java) ?: return null
    if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(KANAL, generalGetString(MR.strings.tekili_update_channel), NotificationManager.IMPORTANCE_DEFAULT))
    return nm
  }

  /** Opens the app; with [nuvekirin] the update flow (dialog or, during a download, the progress dialog). */
  private fun vekirin(ctx: Context, kod: Int, nuvekirin: Boolean): PendingIntent {
    val intent = Intent(ctx, MainActivity::class.java).apply { if (nuvekirin) putExtra(EXTRA, true) }
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(ctx, kod, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  }

  /** Notification, only once per version. */
  fun agahdari(ctx: Context, g: Guherto) {
    val sp = prefs(ctx)
    if (sp.getLong("agahdari", 0) == g.code) return
    val nm = kanal(ctx) ?: return
    val n = NotificationCompat.Builder(ctx, KANAL)
      .setSmallIcon(R.drawable.ntf_icon)
      .setContentTitle(generalGetString(MR.strings.tekili_update_available))
      .setContentText(String.format(generalGetString(MR.strings.tekili_update_tap_to_install), g.nav))
      .setContentIntent(vekirin(ctx, AGAHDARI, true)).setAutoCancel(true).build()
    nm.notify(AGAHDARI, n)
    sp.edit().putLong("agahdari", g.code).apply()
  }

  private fun rewsNivis(r: Rews?): String = when (r) {
    is Rews.TeDaxistin -> TekiliNuvekirinPesve.nivis(r.tev, r.hemu,
      generalGetString(MR.strings.tekili_update_progress), generalGetString(MR.strings.tekili_update_progress_unknown))
    Rews.TeKontrolkirin, Rews.Qediya -> generalGetString(MR.strings.tekili_update_verifying)
    Rews.Tekcu -> generalGetString(MR.strings.tekili_update_failed)
    Rews.GireDide, null -> generalGetString(MR.strings.tekili_update_connecting)
  }

  /** Sets the download state and mirrors it in the notification. Called from the download thread as well. */
  @Synchronized
  private fun rewsBike(ctx: Context, r: Rews?) {
    if (betal && r != null) return // after "Cancel" no late progress may bring the notification back
    rews.value = r
    val nm = kanal(ctx) ?: return
    when (r) {
      Rews.GireDide, is Rews.TeDaxistin, Rews.TeKontrolkirin -> {
        val text = rewsNivis(r)
        val b = NotificationCompat.Builder(ctx, KANAL)
          .setSmallIcon(R.drawable.ntf_icon)
          .setContentTitle(generalGetString(MR.strings.tekili_update_progress_title))
          .setContentText(text)
          .setStyle(NotificationCompat.BigTextStyle().bigText(text + "\n" + generalGetString(MR.strings.tekili_update_via_tor)))
          .setCategory(NotificationCompat.CATEGORY_PROGRESS)
          .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
          // if the process dies mid-download, the notification must not stay forever; every update renews this
          .setTimeoutAfter(5 * 60_000L)
          .setContentIntent(vekirin(ctx, AGAHDARI_PESVE, true))
          .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        val ji100 = (r as? Rews.TeDaxistin)?.let { TekiliNuvekirinPesve.ji100(it.tev, it.hemu) }
        if (ji100 != null) b.setProgress(100, ji100, false) else b.setProgress(0, 0, true)
        nm.notify(AGAHDARI_PESVE, b.build())
      }
      Rews.Tekcu -> nm.notify(AGAHDARI_PESVE, NotificationCompat.Builder(ctx, KANAL)
        .setSmallIcon(R.drawable.ntf_icon)
        .setContentTitle(generalGetString(MR.strings.tekili_update_progress_title))
        .setContentText(generalGetString(MR.strings.tekili_update_failed))
        .setContentIntent(vekirin(ctx, AGAHDARI_PESVE, false)).setAutoCancel(true)
        .setVisibility(NotificationCompat.VISIBILITY_SECRET).build())
      Rews.Qediya, null -> nm.cancel(AGAHDARI_PESVE)
    }
  }

  /** Verified APK while the app was in the background: installs on the next start, the notification leads there. */
  private fun amadeAgahdari(ctx: Context) {
    val nm = kanal(ctx) ?: return
    nm.notify(AGAHDARI_PESVE, NotificationCompat.Builder(ctx, KANAL)
      .setSmallIcon(R.drawable.ntf_icon)
      .setContentTitle(generalGetString(MR.strings.tekili_update_progress_title))
      .setContentText(generalGetString(MR.strings.tekili_update_ready_tap))
      .setContentIntent(vekirin(ctx, AGAHDARI_PESVE, false)).setAutoCancel(true)
      .setVisibility(NotificationCompat.VISIBILITY_SECRET).build())
  }

  @Synchronized
  private fun betalBike(ctx: Context) {
    betal = true
    bang?.cancel()
    rews.value = null
    kanal(ctx)?.cancel(AGAHDARI_PESVE)
  }

  private fun pesveNisanDe(ctx: Context) {
    if (dialogVekiri) return
    dialogVekiri = true
    // without notifications there is no way back to the dialog, so it can then only be closed by "Cancel"
    val biAgahdari = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    AlertManager.shared.showAlertDialogButtonsColumn(
      title = generalGetString(MR.strings.tekili_update_progress_title),
      dismissible = biAgahdari,
      onDismissRequest = { if (biAgahdari) dialogVekiri = false }, // only hides the dialog, the download goes on with the notification
      buttons = { PesveNaverok(ctx, biAgahdari) }
    )
  }

  @Composable
  private fun PesveNaverok(ctx: Context, biAgahdari: Boolean) {
    val r = rews.collectAsState().value
    // the dialog can also go through hideAllAlerts() or another hideAlert(); the flag follows what is really shown
    DisposableEffect(Unit) { dialogVekiri = true; onDispose { dialogVekiri = false } }
    fun vesere() { dialogVekiri = false; AlertManager.shared.hideAlert() }
    // only the topmost alert is composed, so hiding here never closes another dialog
    LaunchedEffect(r) { if (r == Rews.Qediya || r == null) vesere() }
    Column(Modifier.fillMaxWidth().padding(horizontal = DEFAULT_PADDING), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(rewsNivis(r), Modifier.fillMaxWidth(), fontSize = 16.sp, textAlign = TextAlign.Center, color = MaterialTheme.colors.secondary)
      if (r != Rews.Tekcu) {
        Spacer(Modifier.height(DEFAULT_PADDING))
        val ji100 = (r as? Rews.TeDaxistin)?.let { TekiliNuvekirinPesve.ji100(it.tev, it.hemu) }
        if (ji100 != null) LinearProgressIndicator(progress = ji100 / 100f, Modifier.fillMaxWidth())
        else LinearProgressIndicator(Modifier.fillMaxWidth())
        Spacer(Modifier.height(DEFAULT_PADDING))
        Text(generalGetString(MR.strings.tekili_update_via_tor), Modifier.fillMaxWidth(), fontSize = 14.sp, textAlign = TextAlign.Center, color = MaterialTheme.colors.secondary)
      }
      Spacer(Modifier.height(DEFAULT_PADDING))
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = DEFAULT_PADDING),
      horizontalArrangement = if (r == Rews.Tekcu) Arrangement.Center else Arrangement.SpaceBetween) {
      if (r == Rews.Tekcu) {
        TextButton(onClick = { vesere() }) { Text(generalGetString(MR.strings.ok)) }
      } else {
        TextButton(onClick = { vesere(); betalBike(ctx) }) { Text(generalGetString(MR.strings.cancel_verb)) }
        if (biAgahdari) TextButton(onClick = { vesere() }) { Text(generalGetString(MR.strings.hide_verb)) }
      }
    }
  }

  /** When the app is opened: ask once a day (always when coming from the notification). */
  fun liSerDestpeke(act: Activity, jiAgahdariye: Boolean) {
    if (!aktiv) return
    if (kar?.isActive == true) { if (jiAgahdariye && !betal) pesveNisanDe(act.applicationContext); return }
    val sp = prefs(act)
    if (!jiAgahdariye && !TekiliNuvekirinImze.diveKontrolBike(System.currentTimeMillis(), sp.getLong("zuletzt", 0), sp.getLong("serneketin", 0), ABSTAND_MS, ABSTAND_PISTI_SERNEKETINE_MS)) return
    scope.launch {
      val g = withContext(Dispatchers.IO) { runCatching { kontrol(act.applicationContext) }.onFailure { logFehler(it) }.getOrNull() } ?: return@launch
      val roj = "${g.code}-" + SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date())
      if (!jiAgahdariye && sp.getString("pace", "") == roj) return@launch
      sp.edit().putString("pace", roj).apply()
      nuvekirinNisanDe(act, g)
    }
  }

  // Têkilî: F-Droid (full or basic) with our own repository; it updates Têkilî faster than the download over Tor
  private val FDROID = listOf("org.fdroid.fdroid", "org.fdroid.basic")
  const val FDROID_DAXISTIN = "https://hevpar.github.io/daxistin.html"

  /** Package name of an installed F-Droid, or null. Needs the <queries> entries in the manifest (Android 11+). */
  fun fdroidPaket(ctx: Context): String? = FDROID.firstOrNull { paket ->
    runCatching { ctx.packageManager.getPackageInfo(paket, 0) }.isSuccess
  }

  /** Opens the Têkilî page in F-Droid; if F-Droid does not take the details link, at least F-Droid itself. */
  fun biFdroidVeke(act: Activity, paket: String): Boolean {
    val rupel = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${act.packageName}")).setPackage(paket)
    if (runCatching { act.startActivity(rupel) }.isSuccess) return true
    val destpek = act.packageManager.getLaunchIntentForPackage(paket) ?: return false
    return runCatching { act.startActivity(destpek) }.isSuccess
  }

  /**
   * The update dialog. With F-Droid installed the first way is F-Droid, the download over Tor stays the second way.
   * Without F-Droid a short hint says where to add our F-Droid source; the address is shown as text only, nothing is opened.
   */
  private fun nuvekirinNisanDe(act: Activity, g: Guherto) {
    val not = if (g.not.isNotBlank()) "\n\n${g.not}" else ""
    val fdroid = fdroidPaket(act)
    val text = String.format(generalGetString(MR.strings.tekili_update_dialog_text), g.nav, not) + "\n\n" +
        if (fdroid != null) generalGetString(MR.strings.tekili_update_fdroid_hint)
        else String.format(generalGetString(MR.strings.tekili_update_no_fdroid), FDROID_DAXISTIN)
    AlertManager.shared.showAlertDialogButtonsColumn(
      title = generalGetString(MR.strings.tekili_update_available),
      text = text,
      parseHtml = false,
      buttons = {
        Column {
          if (fdroid != null) {
            DialogBisk(generalGetString(MR.strings.tekili_update_via_fdroid)) {
              if (!biFdroidVeke(act, fdroid)) toast(act, generalGetString(MR.strings.tekili_update_fdroid_failed))
            }
            DialogBisk(generalGetString(MR.strings.tekili_update_via_tor_button)) { dakeVeSazBike(act, g) }
          } else {
            DialogBisk(generalGetString(MR.strings.tekili_update_now)) { dakeVeSazBike(act, g) }
          }
          DialogBisk(generalGetString(MR.strings.tekili_update_later)) {}
        }
      }
    )
  }

  @Composable
  private fun DialogBisk(nivis: String, kar: () -> Unit) {
    SectionItemView({
      AlertManager.shared.hideAlert()
      kar()
    }) {
      Text(nivis, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colors.primary)
    }
  }

  /** Continue after returning from the Android settings ("install unknown apps"). */
  fun liSerVegere(act: Activity) {
    if (!aktiv) return
    if (kar?.isActive == true) return // an APK is being written right now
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
    if (!aktiv) return
    // an old "amade" entry would point to an APK that the next good download removes
    prefs(act).edit().remove("amade").apply()
    if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
      prefs(act).edit().putBoolean("destur", true).apply()
      toast(act, generalGetString(MR.strings.tekili_update_allow_install))
      runCatching { act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName))) }
      return
    }
    val ctx = act.applicationContext
    if (kar?.isActive == true) { if (!betal) pesveNisanDe(ctx); return }
    betal = false
    kanal(ctx)?.cancel(AGAHDARI)
    rewsBike(ctx, Rews.GireDide)
    // called from the confirm button, which hides the topmost alert right after; show the progress dialog after that
    scope.launch { pesveNisanDe(ctx) }
    kar = scope.launch {
      val pel = withContext(Dispatchers.IO) { runCatching { dakeVePistrastBike(ctx, g) { rewsBike(ctx, it) } }.onFailure { logFehler(it) }.getOrNull() }
      if (pel == null) {
        if (betal) { rewsBike(ctx, null); return@launch }
        rewsBike(ctx, Rews.Tekcu)
        if (!dialogVekiri) toast(act, generalGetString(MR.strings.tekili_update_failed))
        return@launch
      }
      if (betal) { pel.delete(); rewsBike(ctx, null); return@launch } // "Cancel" at the very end: no installer
      rewsBike(ctx, Rews.Qediya)
      // If the app is in the background by now, Android silently blocks the start; then install on the next launch.
      val sichtbar = (act as? FragmentActivity)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true
      if (sichtbar && !act.isFinishing) sazBike(act, pel) else { prefs(act).edit().putString("amade", pel.path).apply(); amadeAgahdari(ctx) }
    }
  }

  /**
   * Hands the verified APK to the Android installer. Right before that the version in its file name is compared once more
   * with the highest announced version: an older one is not installed.
   */
  private fun sazBike(act: Activity, pel: File) {
    val code = TekiliNuvekirinImze.koda(pel.name)
    if (code == null || code < bilindtirin(act)) {
      logFehler(IllegalStateException("apk-older-than-announced"))
      pel.delete()
      toast(act, generalGetString(MR.strings.tekili_update_install_failed))
      return
    }
    val uri = FileProvider.getUriForFile(act, act.packageName + ".provider", pel)
    runCatching {
      act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { toast(act, generalGetString(MR.strings.tekili_update_install_failed)) }
  }

  /** Downloads the APK, checks SHA-256, package name, version code and signature. On any error: delete the file, return null. */
  private fun dakeVePistrastBike(ctx: Context, g: Guherto, pesve: (Rews) -> Unit): File? {
    val dir = File(ctx.filesDir, "nuvekirin").apply { mkdirs() }
    // half-written downloads go; finished ones stay until the next good download
    dir.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
    val navê = TekiliNuvekirinImze.navêPelê(g.code)
    val pel = File(dir, "$navê.part")
    if (!g.url.startsWith(ERLAUBT)) return null
    val client = torClient(120, betalDibe = true) ?: return null // over Tor only
    if (betal) return null
    val call = client.newCall(Request.Builder().url(g.url).build())
    bang = call
    if (betal) { bang = null; return null } // "Cancel" came before the call existed
    try {
      call.execute().use { antwort ->
        if (antwort.code != 200) return null
        val body = antwort.body ?: return null
        val hemu = body.contentLength() // -1 when unknown
        if (hemu > MAX_APK) return null
        val inp = body.byteStream()
        val md = MessageDigest.getInstance("SHA-256"); var tev = 0L
        var dem = 0L; var ji100Bere: Int? = null
        pesve(Rews.TeDaxistin(0, hemu))
        inp.use {
          pel.outputStream().use { out ->
            val buf = ByteArray(65536)
            while (true) {
              val n = it.read(buf); if (n < 0) break
              tev += n; if (tev > MAX_APK || betal) { pel.delete(); return null }
              md.update(buf, 0, n); out.write(buf, 0, n)
              val niha = SystemClock.elapsedRealtime(); val ji100 = TekiliNuvekirinPesve.ji100(tev, hemu)
              if (TekiliNuvekirinPesve.diveNuBike(niha, dem, ji100, ji100Bere)) { dem = niha; ji100Bere = ji100; pesve(Rews.TeDaxistin(tev, hemu)) }
            }
          }
        }
        pesve(Rews.TeKontrolkirin)
        if (hex(md.digest()) != g.sha256) { pel.delete(); return null }
      }
    } catch (e: Exception) {
      pel.delete(); throw e // cancelled or broken connection: no partial file stays behind
    } finally {
      bang = null
    }

    // checked bytes get their own file per version
    val fertig = File(dir, "$navê.apk")
    fertig.delete()
    if (!pel.renameTo(fertig)) { pel.delete(); return null }
    val pm = ctx.packageManager
    val pi = if (Build.VERSION.SDK_INT >= 28) pm.getPackageArchiveInfo(fertig.path, PackageManager.GET_SIGNING_CERTIFICATES)
             else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(fertig.path, PackageManager.GET_SIGNATURES)
    if (pi == null) { fertig.delete(); return null }
    val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    var sigs = if (Build.VERSION.SDK_INT >= 28) pi.signingInfo?.apkContentsSigners else @Suppress("DEPRECATION") pi.signatures
    if (sigs.isNullOrEmpty()) sigs = @Suppress("DEPRECATION") pm.getPackageArchiveInfo(fertig.path, PackageManager.GET_SIGNATURES)?.signatures
    // Without signer information nothing is installed (the pinned fingerprint also protects if the website were taken over).
    val signaturOk = !sigs.isNullOrEmpty() && sigs.all { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) == SIGNATUR_SHA256 }
    // exactly the announced version, nothing older and nothing else
    if (pi.packageName != ctx.packageName || code <= eigeneVersion(ctx) || !TekiliNuvekirinImze.apkLiHevDike(code, g.code) || !signaturOk) { fertig.delete(); return null }
    if (betal) { fertig.delete(); return null }
    // the previous downloads are no longer needed
    dir.listFiles()?.filter { it.name != fertig.name }?.forEach { it.delete() }
    return fertig
  }
}
