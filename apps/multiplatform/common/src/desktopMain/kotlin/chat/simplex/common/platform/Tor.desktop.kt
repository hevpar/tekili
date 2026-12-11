package chat.simplex.common.platform

import chat.simplex.common.model.ChatController.appPrefs
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Embedded Tor for the desktop version (Linux x86_64 and Windows x86_64).
 *
 * The Tor files come from the Tor Project's signed "Tor Expert Bundle" 16.0 (tor 0.4.9.x + lyrebird for
 * obfs4/Snowflake/webtunnel/meek) and are stored as resources under /tor/<platform> with a checksum list.
 * On start they are extracted into the data folder, verified against the checksums and started as a separate process.
 * The core only gets the SOCKS port once Tor has confirmed "Opening Socks listener on 127.0.0.1:<port>" and is
 * fully connected (fail-closed, see TekiliTor.proxy).
 */
private object DesktopTor {
  private const val TAG = "TEKILI_TOR"

  /** Tor files per platform; null = no embedded Tor, the app then stays offline (fail-closed). */
  private class TorFiles(val resDir: String, val tor: String, val lyrebird: String, val all: List<String>)

  private val torFiles: TorFiles? by lazy {
    when (desktopPlatform) {
      DesktopPlatform.LINUX_X86_64 -> TorFiles("/tor/linux-x86_64", "tor", "lyrebird",
        listOf("tor", "libcrypto.so.3", "libevent-2.1.so.7", "libssl.so.3", "lyrebird"))
      // The Windows build of the Expert Bundle is statically linked: no DLLs next to it
      DesktopPlatform.WINDOWS_X86_64 -> TorFiles("/tor/windows-x86_64", "tor.exe", "lyrebird.exe",
        listOf("tor.exe", "lyrebird.exe"))
      else -> null
    }
  }

  private val torDir: File get() = File(dataDir, "tor")
  private val binDir: File get() = File(torDir, "bin")
  private val stateDir: File get() = File(torDir, "data")
  private val torrc: File get() = File(torDir, "torrc")

  private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
  private val lock = Any()
  private var process: Process? = null
  private var starting = false
  private val allProcesses = mutableListOf<Process>()
  private var hookInstalled = false

  private fun supported(): Boolean = torFiles?.let { resource(it, "PRUEFSUMMEN.sha256") != null } == true

  private fun resource(tf: TorFiles, name: String) = Class.forName("chat.simplex.common.AppKt").getResource("${tf.resDir}/$name")

  private fun sha256(f: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    f.inputStream().use { inp ->
      val buf = ByteArray(1 shl 16)
      while (true) { val n = inp.read(buf); if (n < 0) break; md.update(buf, 0, n) }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  /** Extract the files (if missing or modified) and verify them against the bundled checksum list. */
  private fun ensureBinaries(): Boolean {
    val tf = torFiles ?: return false
    val sums = resource(tf, "PRUEFSUMMEN.sha256")?.readText()
      ?.lines()?.mapNotNull { l -> l.trim().split(Regex("\\s+")).takeIf { it.size == 2 }?.let { it[1] to it[0] } }?.toMap()
      ?: return false
    binDir.mkdirs()
    for (name in tf.all) {
      val expected = sums[name] ?: return false
      val target = File(binDir, name)
      if (!target.exists() || sha256(target) != expected) {
        val src = resource(tf, name) ?: return false
        src.openStream().use { inp -> target.outputStream().use { inp.copyTo(it) } }
        if (sha256(target) != expected) {
          Log.e(TAG, "Tor file $name has wrong checksum")
          target.delete()
          return false
        }
      }
      target.setExecutable(true, true)
      target.setReadable(true, true)
      target.setWritable(true, true)
    }
    return true
  }

  /** null = bridges required but no valid list, so do not start */
  private fun bridgeLines(): List<String>? = TorBuiltInBridges.linesFor(TorBridgeMode.fromName(appPrefs.torBridgeMode.get()), appPrefs.torCustomBridges.get())

  private fun writeTorrc() {
    val tf = torFiles ?: throw IllegalStateException("desktop-tor-missing")
    // Windows: relative to the working directory (torDir), because a user folder with a space would split the exec line
    val lyrebird = if (desktopPlatform.isWindows()) "bin\\${tf.lyrebird}" else File(binDir, tf.lyrebird).absolutePath
    val lines = bridgeLines() ?: throw IllegalStateException("bridges-invalid")
    val sb = StringBuilder()
    sb.appendLine("DataDirectory ${stateDir.absolutePath}")
    sb.appendLine("SocksPort 127.0.0.1:auto IsolateSOCKSAuth")
    sb.appendLine("SafeSocks 1")
    sb.appendLine("ControlPort 0")
    sb.appendLine("DNSPort 0")
    sb.appendLine("TransPort 0")
    sb.appendLine("ClientOnly 1")
    sb.appendLine("AvoidDiskWrites 1")
    sb.appendLine("SafeLogging 1")
    sb.appendLine("Log notice stdout")
    sb.appendLine("RunAsDaemon 0")
    if (lines.isNotEmpty()) {
      sb.appendLine("UseBridges 1")
      val transports = lines.mapNotNull { TorBuiltInBridges.transportOf(it) }.toSet()
      val lyrebirdTransports = transports.filter { it in setOf("obfs4", "obfs3", "obfs2", "meek_lite", "scramblesuit", "webtunnel") }
      if (lyrebirdTransports.isNotEmpty()) sb.appendLine("ClientTransportPlugin ${lyrebirdTransports.joinToString(",")} exec $lyrebird")
      if (transports.contains("snowflake")) sb.appendLine("ClientTransportPlugin snowflake exec $lyrebird")
      for (l in lines) sb.appendLine("Bridge $l")
    } else {
      sb.appendLine("UseBridges 0")
    }
    stateDir.mkdirs()
    torrc.writeText(sb.toString())
  }

  fun start() {
    synchronized(lock) {
      val st = TekiliTor.status.value.state
      if (starting || (process?.isAlive == true && (st == TorState.STARTING || st == TorState.CONNECTED))) return
      if (!supported()) {
        TekiliTor.setStatus(TorState.ERROR, detail = "desktop-tor-missing")
        return
      }
      starting = true
      TekiliTor.setStatus(TorState.STARTING, 0)
    }
    scope.launch {
      try {
        if (bridgeLines() == null) {
          TekiliTor.setStatus(TorState.ERROR, detail = "bridges-invalid")
          return@launch
        }
        if (!ensureBinaries()) {
          TekiliTor.setStatus(TorState.ERROR, detail = "tor-files")
          return@launch
        }
        writeTorrc() // SocksPort auto: Tor picks a free loopback port, readLog reads the real one from "Opened Socks listener … (ready)"
        val tf = torFiles ?: throw IllegalStateException("desktop-tor-missing")
        val pb = ProcessBuilder(File(binDir, tf.tor).absolutePath, "-f", torrc.absolutePath)
          .directory(torDir)
          .redirectErrorStream(true)
        if (desktopPlatform.isLinux()) pb.environment()["LD_LIBRARY_PATH"] = binDir.absolutePath
        val p = pb.start()
        synchronized(lock) { process = p; allProcesses.add(p) }
        installShutdownHook()
        thread(name = "tekili-tor-log", isDaemon = true) { readLog(p) }
      } catch (e: Exception) {
        Log.e(TAG, "Tor start failed: ${e.javaClass.simpleName}")
        TekiliTor.setStatus(TorState.ERROR, detail = e.message?.takeIf { it == "bridges-invalid" } ?: e.javaClass.simpleName)
      } finally {
        synchronized(lock) { starting = false }
      }
    }
  }

  private fun readLog(p: Process) {
    val reBoot = Regex("Bootstrapped (\\d+)%(?: \\(([^)]*)\\))?: ?(.*)")
    // only the confirmation "ready" counts, not the mere opening
    val reSocks = Regex("Opened Socks listener connection \\(ready\\) on 127\\.0\\.0\\.1:(\\d+)")
    var boundPort: Int? = null // per process, never shared
    try {
      p.inputStream.bufferedReader().useLines { lines ->
        for (line in lines) {
          if (synchronized(lock) { process !== p }) break // stale process: take over nothing any more
          reSocks.find(line)?.let { boundPort = it.groupValues[1].toIntOrNull() }
          val m = reBoot.find(line)
          if (m != null) {
            val pct = m.groupValues[1].toIntOrNull() ?: 0
            if (pct >= 100 && boundPort != null) {
              TekiliTor.socksPort.value = boundPort!!
              TekiliTor.setStatus(TorState.CONNECTED, 100)
            } else if (TekiliTor.status.value.state == TorState.STARTING) {
              TekiliTor.setStatus(TorState.STARTING, pct, m.groupValues[3].ifBlank { null })
            }
          } else if (line.contains("[err]")) {
            Log.e(TAG, "tor reported an error") // Text may contain bridge addresses; keep it out of the log
          }
        }
      }
    } catch (_: Exception) {}
    val code = runCatching { p.waitFor() }.getOrDefault(-1)
    val wasCurrent = synchronized(lock) { if (process === p) { process = null; true } else false }
    if (wasCurrent && TekiliTor.status.value.state != TorState.OFF) {
      TekiliTor.setStatus(if (code == 0) TorState.OFF else TorState.ERROR, detail = if (code == 0) null else "exit-$code")
    }
  }

  fun stop() {
    val p = synchronized(lock) { val x = process; process = null; x }
    TekiliTor.setStatus(TorState.OFF)
    if (p != null) {
      p.destroy()
      scope.launch {
        delay(3000)
        if (p.isAlive) p.destroyForcibly()
      }
    }
  }

  fun restart() {
    stop()
    scope.launch { delay(800); start() }
  }

  private fun installShutdownHook() {
    if (hookInstalled) return
    hookInstalled = true
    Runtime.getRuntime().addShutdownHook(Thread { synchronized(lock) { allProcesses.forEach { runCatching { it.destroy() } } } })
  }
}

actual fun torStart(allowForeground: Boolean) = DesktopTor.start()

actual fun torStop() = DesktopTor.stop()

actual fun torRestart() = DesktopTor.restart()

// Desktop: no control channel (ControlPort 0); circuits are not shown here
actual fun torNewRoute() {}
