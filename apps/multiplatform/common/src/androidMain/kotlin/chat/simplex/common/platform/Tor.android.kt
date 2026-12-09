package chat.simplex.common.platform

import IPtProxy.Controller
import IPtProxy.IPtProxy
import IPtProxy.OnTransportEvents
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import chat.simplex.common.model.ChatController.appPrefs
import chat.simplex.common.views.helpers.generalGetString
import chat.simplex.res.*
import kotlinx.coroutines.*
import org.torproject.jni.TorService
import java.io.File

/**
 * Embedded Tor for Têkilî (Android).
 *
 * Technique: `org.torproject.jni.TorService` (Guardian Project, the same library as Orbot) runs Tor as a thread
 * inside the app process. Bridges (obfs4, Snowflake) come from IPtProxy, also in process.
 * The core (libsimplex) talks to Tor only via SOCKS on 127.0.0.1:[TekiliTor.socksPort]; Tor resolves host names.
 *
 * Fail-closed: nothing is ever switched to "direct" here. If Tor is not running, the proxy stays configured and the core
 * cannot connect.
 */
class TekiliTorService : TorService() {
  private var foreground = false

  override fun onCreate() {
    // In the background (without the app's notification service) a service may only run as a foreground service.
    if (startAsForeground) {
      foreground = true
      ServiceCompat.startForeground(
        this, NTF_ID, torNotification(this),
        if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING else 0
      )
    }
    super.onCreate()
  }

  override fun onDestroy() {
    super.onDestroy()
    if (foreground) ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
  }

  companion object {
    const val NTF_ID = 6790
    const val CHANNEL_ID = "chat.tekili.app.TOR"
    @Volatile var startAsForeground = false

    private fun torNotification(ctx: Context): Notification {
      val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(CHANNEL_ID, generalGetString(MR.strings.tor_notification_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        nm.createNotificationChannel(channel)
      }
      return NotificationCompat.Builder(ctx, CHANNEL_ID)
        .setSmallIcon(ctx.applicationInfo.icon)
        .setContentTitle(generalGetString(MR.strings.tor_notification_title))
        .setContentText(generalGetString(MR.strings.tor_notification_text))
        .setSilent(true)
        .setShowWhen(false)
        .setOngoing(true)
        .build()
    }
  }
}

private object AndroidTor {
  private const val TAG = "TEKILI_TOR"
  private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
  private var receiverRegistered = false
  private var bound = false
  private var service: TorService? = null
  private var pollJob: Job? = null
  private var starting = false
  private var stopRequested = false
  private var ptController: Controller? = null
  private var runningTransports: MutableSet<String> = mutableSetOf()
  private val lock = Any()

  private val ctx: Context get() = androidAppContext

  private val connection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
      service = (binder as? TorService.LocalBinder)?.service
      startPolling()
    }

    override fun onServiceDisconnected(name: ComponentName?) {
      service = null
    }
  }

  private val receiver = object : BroadcastReceiver() {
    override fun onReceive(c: Context?, intent: Intent?) {
      when (intent?.action) {
        TorService.ACTION_STATUS -> when (intent.getStringExtra(TorService.EXTRA_STATUS)) {
          TorService.STATUS_STARTING -> if (TekiliTor.status.value.state != TorState.CONNECTED) TekiliTor.setStatus(TorState.STARTING, TekiliTor.status.value.progress)
          TorService.STATUS_ON -> {
            pollJob?.cancel()
            scope.launch { markConnected() }
          }
          TorService.STATUS_STOPPING, TorService.STATUS_OFF -> {
            pollJob?.cancel()
            synchronized(lock) { starting = false }
            if (TekiliTor.status.value.state != TorState.ERROR) TekiliTor.setStatus(TorState.OFF)
            Log.d(TAG, "Tor off")
          }
        }
        TorService.ACTION_ERROR -> {
          val msg = intent.getStringExtra(Intent.EXTRA_TEXT)
          Log.e(TAG, "Tor error reported by service") // Text may contain bridge addresses; keep it out of the log
          synchronized(lock) { starting = false }
          TekiliTor.setStatus(TorState.ERROR, detail = msg?.take(160))
        }
      }
    }
  }

  private fun ensureReceiver() {
    if (receiverRegistered) return
    receiverRegistered = true
    val filter = IntentFilter().apply {
      addAction(TorService.ACTION_STATUS)
      addAction(TorService.ACTION_ERROR)
    }
    LocalBroadcastManager.getInstance(ctx).registerReceiver(receiver, filter)
  }

  fun start(allowForeground: Boolean) {
    synchronized(lock) {
      val st = TekiliTor.status.value.state
      if (starting || st == TorState.STARTING || st == TorState.CONNECTED) return
      starting = true
      stopRequested = false
    }
    TekiliTor.setStatus(TorState.STARTING, 0)
    scope.launch {
      try {
        ensureReceiver()
        if (bridgeLines(bridgeMode()) == null) {
          synchronized(lock) { starting = false }
          TekiliTor.setStatus(TorState.ERROR, detail = "bridges-invalid")
          return@launch
        }
        // Tor picks a free loopback port itself ("auto"); the real port comes from our own control channel (markConnected).
        // This way startup never fails because another app (or a second Têkilî build) occupies a fixed port.
        startTransports()
        writeTorrc()
        TekiliTorService.startAsForeground = allowForeground && !isAppOnForeground
        val intent = Intent(ctx, TekiliTorService::class.java)
        if (TekiliTorService.startAsForeground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          ctx.startForegroundService(intent)
        } else {
          ctx.startService(intent)
        }
        bound = ctx.bindService(intent, connection, Context.BIND_AUTO_CREATE)
      } catch (e: Throwable) {
        Log.e(TAG, "Tor start failed: ${e.javaClass.simpleName}")
        synchronized(lock) { starting = false }
        TekiliTor.setStatus(TorState.ERROR, detail = e.javaClass.simpleName)
      }
    }
  }

  fun stop() {
    synchronized(lock) { stopRequested = true; starting = false }
    pollJob?.cancel()
    scope.launch {
      try {
        if (bound) {
          runCatching { ctx.unbindService(connection) }
          bound = false
        }
        service = null
        ctx.stopService(Intent(ctx, TekiliTorService::class.java))
        stopTransports()
      } catch (e: Throwable) {
        Log.e(TAG, "Tor stop failed: ${e.javaClass.simpleName}")
      }
      TekiliTor.setStatus(TorState.OFF)
    }
  }

  fun restart(allowForeground: Boolean) {
    stop()
    scope.launch {
      // TorService holds a lock until onDestroy; wait briefly until the old service is really gone
      var waited = 0
      while (waited < 8000 && TekiliTor.status.value.state != TorState.OFF) { delay(200); waited += 200 }
      delay(500)
      start(allowForeground)
    }
  }

  /** Poll bootstrap progress over the control channel until Tor reports "ON". */
  private var routeJob: Job? = null
  private val ipCache = HashMap<String, String?>()
  private val countryCache = HashMap<String, String?>()
  private val reCirc = Regex("""^(\d+) BUILT (\S+)(.*)$""")
  private val reCreated = Regex("""TIME_CREATED=(\S+)""")
  private val rePurpose = Regex("""PURPOSE=(\S+)""")

  /** While Tor is connected: read the newest built circuit from our own control channel every 4 s. */
  fun startRouteWatch() {
    if (routeJob?.isActive == true) return
    routeJob = scope.launch {
      while (isActive) {
        if (TekiliTor.isConnected && isAppOnForeground) {
          runCatching { readRoute() }
        }
        delay(4000)
      }
    }
  }

  private fun readRoute() {
    val svc = service ?: return
    val text = svc.getInfo("circuit-status") ?: return
    var best: Triple<String, String, List<String>>? = null // id, created, fingerprints
    for (line in text.lines()) {
      val m = reCirc.find(line.trim()) ?: continue
      val purpose = rePurpose.find(m.groupValues[3])?.groupValues?.get(1) ?: ""
      if (purpose != "GENERAL" && !purpose.startsWith("HS_CLIENT")) continue
      val created = reCreated.find(m.groupValues[3])?.groupValues?.get(1) ?: ""
      val fps = m.groupValues[2].split(',').map { it.substringBefore('~').substringBefore('=').removePrefix("$") }
      if (fps.isEmpty()) continue
      if (best == null || created > best.second) best = Triple(m.groupValues[1], created, fps)
    }
    val b = best ?: return
    if (TekiliTor.route.value?.id == b.first) return
    val hops = b.third.map { fp ->
      val ip = ipCache.getOrPut(fp) {
        runCatching { svc.getInfo("ns/id/$fp") }.getOrNull()
          ?.lines()?.firstOrNull { it.startsWith("r ") }
          ?.let { Regex("""\b(\d{1,3}(?:\.\d{1,3}){3})\b""").find(it)?.value }
      }
      val nick = runCatching { text.lines().first { it.startsWith(b.first + " ") } }.getOrNull()
        ?.let { Regex("""\$""" + fp + """[~=]([A-Za-z0-9]+)""").find(it)?.groupValues?.get(1) } ?: ""
      // Country from Tor's own GeoIP database (offline, GeoIPFile in the torrc)
      val country = ip?.let { addr -> countryCache.getOrPut(addr) {
        runCatching { svc.getInfo("ip-to-country/$addr") }.getOrNull()?.trim()?.lowercase()?.takeIf { it.length == 2 && it != "??" }
      } }
      TorHop(nick, ip, country)
    }
    TekiliTor.setRoute(TorRoute(b.first, hops, System.currentTimeMillis()))
  }

  fun newRoute() {
    scope.launch {
      runCatching { service?.torControlConnection?.signal("NEWNYM") }
      delay(1500)
      runCatching { readRoute() }
    }
  }

  private fun startPolling() {
    pollJob?.cancel()
    pollJob = scope.launch {
      var noAnswer = 0
      while (isActive && TekiliTor.status.value.state == TorState.STARTING) {
        val info = runCatching { service?.getInfo("status/bootstrap-phase") }.getOrNull()
        if (info != null) {
          noAnswer = 0
          val progress = Regex("PROGRESS=(\\d+)").find(info)?.groupValues?.get(1)?.toIntOrNull()
          val summary = Regex("SUMMARY=\"([^\"]*)\"").find(info)?.groupValues?.get(1)
          if (progress != null) TekiliTor.setStatus(TorState.STARTING, progress, summary)
          if (progress == 100) {
            markConnected()
            break
          }
        } else if (++noAnswer > 90) {
          // 60 s without an answer from the control channel
          TekiliTor.setStatus(TorState.ERROR, detail = "no-control")
          break
        }
        delay(700)
      }
    }
  }

  /**
   * Tor reports "connected": query the actually bound SOCKS port over the control channel (proof that really
   * our Tor is listening there), then set CONNECTED; only then does the core get the real port (see TekiliTor.proxy).
   */
  private suspend fun markConnected() {
    // Fail-closed: CONNECTED only exists once the control channel confirms the bound port 127.0.0.1:N.
    var port: Int? = null
    for (attempt in 1..20) {
      val bound = runCatching { service?.getInfo("net/listeners/socks") }.getOrNull()
      port = bound?.let { Regex("127\\.0\\.0\\.1:(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
      if (port != null) break
      if (bound != null) {
        Log.e(TAG, "Tor socks listener unexpected")
        TekiliTor.setStatus(TorState.ERROR, detail = "socks-bind")
        return
      }
      delay(500)
    }
    if (port == null || port !in 1..65535) {
      Log.e(TAG, "Tor control channel gave no socks listener")
      TekiliTor.setStatus(TorState.ERROR, detail = "no-control")
      return
    }
    TekiliTor.socksPort.value = port
    TekiliTor.setStatus(TorState.CONNECTED, 100)
    Log.d(TAG, "Tor connected")
    startRouteWatch()
  }

  /** Copy the GeoIP file from the app assets into the data folder once (Tor needs a file path). */
  private fun geoipFile(): File? = runCatching {
    val f = File(ctx.filesDir, "tor_geoip")
    if (!f.exists() || f.length() < 1_000_000) {
      ctx.assets.open("tor/geoip").use { inp -> f.outputStream().use { inp.copyTo(it) } }
    }
    f
  }.getOrNull()

  private fun bridgeMode(): TorBridgeMode = TorBridgeMode.fromName(appPrefs.torBridgeMode.get())

  /** null = bridges required but no valid list, so do not start */
  private fun bridgeLines(mode: TorBridgeMode): List<String>? = TorBuiltInBridges.linesFor(mode, appPrefs.torCustomBridges.get())

  private fun transportsFor(lines: List<String>): Set<String> =
    lines.mapNotNull { TorBuiltInBridges.transportOf(it) }.toSet()

  private fun controller(): Controller {
    ptController?.let { return it }
    val dir = File(ctx.filesDir, "tor_pt").apply { mkdirs() }
    val c = Controller(dir.absolutePath, false, false, "ERROR", object : OnTransportEvents {
      override fun connected(name: String?) { Log.d(TAG, "transport ${name ?: "?"} connected") }
      override fun error(name: String?, e: Exception?) { Log.e(TAG, "transport ${name ?: "?"} error: ${e?.javaClass?.simpleName}") }
      override fun stopped(name: String?, e: Exception?) { Log.d(TAG, "transport ${name ?: "?"} stopped") }
    })
    ptController = c
    return c
  }

  private fun startTransports() {
    stopTransports()
    val mode = bridgeMode()
    val lines = bridgeLines(mode) ?: return
    val transports = transportsFor(lines)
    if (transports.isEmpty()) return
    val c = controller()
    if (transports.contains(IPtProxy.Snowflake)) {
      c.snowflakeBrokerUrl = TorBuiltInBridges.SNOWFLAKE_BROKER
      c.snowflakeFrontDomains = TorBuiltInBridges.SNOWFLAKE_FRONTS
      c.snowflakeIceServers = TorBuiltInBridges.SNOWFLAKE_ICE
      c.snowflakeAmpCacheUrl = ""
      c.snowflakeSqsUrl = ""
      c.snowflakeSqsCreds = ""
    }
    for (t in transports) {
      try {
        c.start(t, null)
        runningTransports.add(t)
      } catch (e: Exception) {
        Log.e(TAG, "transport $t could not start: ${e.javaClass.simpleName}")
      }
    }
  }

  private fun stopTransports() {
    val c = ptController ?: return
    for (t in runningTransports.toList()) runCatching { c.stop(t) }
    runningTransports.clear()
  }

  /**
   * The app's torrc. The service writes a `torrc-defaults` next to it with SOCKSPort/HTTPTunnelPort;
   * entries here take precedence. Only loopback is opened, no DNS/transparent port, no HTTP tunnel.
   */
  private fun writeTorrc() {
    val mode = bridgeMode()
    val lines = bridgeLines(mode) ?: throw IllegalStateException("bridges-invalid")
    val sb = StringBuilder()
    sb.appendLine("SocksPort 127.0.0.1:auto IsolateSOCKSAuth")
    sb.appendLine("SafeSocks 1")
    geoipFile()?.let { sb.appendLine("GeoIPFile ${it.absolutePath}") }
    sb.appendLine("HTTPTunnelPort 0")
    sb.appendLine("DNSPort 0")
    sb.appendLine("TransPort 0")
    sb.appendLine("ClientOnly 1")
    sb.appendLine("AvoidDiskWrites 1")
    sb.appendLine("SafeLogging 1")
    sb.appendLine("Log notice stdout")
    if (lines.isNotEmpty()) {
      sb.appendLine("UseBridges 1")
      val c = ptController
      for (t in transportsFor(lines)) {
        val port = c?.port(t) ?: 0L
        if (port in 1L..65535L) sb.appendLine("ClientTransportPlugin $t socks5 127.0.0.1:$port")
      }
      for (l in lines) sb.appendLine("Bridge $l")
    } else {
      sb.appendLine("UseBridges 0")
    }
    val f = TorService.getTorrc(ctx)
    f.parentFile?.mkdirs()
    f.writeText(sb.toString())
  }
}

actual fun torStart(allowForeground: Boolean) = AndroidTor.start(allowForeground)

actual fun torStop() = AndroidTor.stop()

actual fun torRestart() = AndroidTor.restart(allowForeground = true)

actual fun torNewRoute() = AndroidTor.newRoute()
