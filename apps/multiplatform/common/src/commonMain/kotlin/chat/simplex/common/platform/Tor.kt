package chat.simplex.common.platform

import chat.simplex.common.model.ChatController
import chat.simplex.common.model.NetworkProxy
import chat.simplex.common.views.helpers.withBGApi
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Têkilî runs exclusively over Tor (fail-closed): the core always gets a SOCKS proxy on
 * 127.0.0.1:[TekiliTor.socksPort]; if no Tor is running there, there is no connection, never a fallback to the open network.
 *
 * This file is the platform-independent part: state, settings, built-in bridges.
 * Start/stop of the actual Tor process: `torStart`/`torStop` (Android: Tor.android.kt, desktop: Tor.desktop.kt).
 */
enum class TorState { OFF, STARTING, CONNECTED, ERROR }

data class TorStatus(
  val state: TorState,
  /** Bootstrap progress 0 to 100 (only meaningful while STARTING) */
  val progress: Int = 0,
  /** Short description of the Tor state (bootstrap phase or error text), never addresses or content */
  val detail: String? = null,
)

/** Which bridges Tor uses to enter the network (for countries where Tor is blocked). */
enum class TorBridgeMode {
  /** directly into the Tor network */
  NONE,
  /** built-in obfs4 bridges (list from Tor Browser/Orbot) */
  OBFS4,
  /** Snowflake (WebRTC via domain fronting), for heavily censored networks */
  SNOWFLAKE,
  /** the user's own bridge lines (e.g. from bridges.torproject.org) */
  CUSTOM;

  companion object {
    fun fromName(s: String?): TorBridgeMode = entries.firstOrNull { it.name == s } ?: NONE
  }
}

/** Têkilî: calls (WebRTC) do not go over Tor and are therefore disabled (fail-closed). */
const val TEKILI_CALLS_ENABLED = false
/** Têkilî: "Use from desktop" connects phone and computer in the home network, not over Tor; disabled. */
const val TEKILI_REMOTE_DESKTOP_ENABLED = false

/** Têkilî: do not show SimpleX blog links, name sales or investor pages. */
const val TEKILI_SHOW_SIMPLEX_EXTRAS = false
/** The only Têkilî website: onion service (reachable only in Tor Browser). */
const val TEKILI_ONION = "tekilig2i5n5uxlpegusjlc3zca4xctoykyy3x2qis5w3u46gxginbad.onion"
/** Têkilî website (downloads, source code notice). */
const val TEKILI_WEBSITE = "http://$TEKILI_ONION"

/** One hop of a Tor circuit (publicly known Tor relay, no user data). */
data class TorHop(val nick: String, val ip: String?, val country: String? = null) {
  /** Flag from the country code (e.g. "de" → 🇩🇪), empty if unknown. */
  val flag: String get() = country?.takeIf { it.length == 2 && it.all { c -> c in 'a'..'z' } }
    ?.uppercase()?.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }?.joinToString("") ?: ""
}

/** The circuit most recently built by Tor (usually three hops). */
data class TorRoute(val id: String, val hops: List<TorHop>, val builtAtMillis: Long)

object TekiliTor {
  /** Initial display value; the real SOCKS port is chosen freely by Tor ("auto") and taken over after confirmation. */
  const val DEFAULT_SOCKS_PORT = 9471

  /**
   * Dead address while Tor is not connected: nothing listens there, every connection fails immediately.
   * This way no other program can "occupy" the port and pose as Tor before Tor has bound it itself.
   */
  const val CLOSED_PORT = 1

  val status: MutableStateFlow<TorStatus> = MutableStateFlow(TorStatus(TorState.OFF))
  /** Port that the embedded Tor has actually bound according to the control channel (only valid when CONNECTED). */
  val socksPort: MutableStateFlow<Int> = MutableStateFlow(DEFAULT_SOCKS_PORT)

  val isConnected: Boolean get() = status.value.state == TorState.CONNECTED

  /** Newest Tor circuit (display only: shows that connections run over changing relays). */
  val route: MutableStateFlow<TorRoute?> = MutableStateFlow(null)
  /** How many different circuits have been shown since start (makes changes visible). */
  val routeChanges: MutableStateFlow<Int> = MutableStateFlow(0)

  fun setRoute(r: TorRoute?) {
    val old = route.value
    if (r != null && old != null && r.id != old.id) routeChanges.value = routeChanges.value + 1
    route.value = r
  }

  /**
   * The proxy the core must use: 127.0.0.1 (exactly the bind address from the torrc), the real port only
   * when Tor is connected, otherwise [CLOSED_PORT]. Auth ISOLATE = random SOCKS credentials per session (IsolateSOCKSAuth).
   */
  fun proxy(): NetworkProxy = NetworkProxy(host = "127.0.0.1", port = if (isConnected) socksPort.value else CLOSED_PORT)

  private val statusLock = Any()
  private var lastPushed: String? = null
  /** Push was postponed without an active user; startChat catches up (where the configuration is set fail-closed anyway). */
  @Volatile var pendingPush: Boolean = false

  fun setStatus(state: TorState, progress: Int = 0, detail: String? = null) {
    val changed = synchronized(statusLock) {
      val before = proxy().toProxyString()
      status.value = TorStatus(state, progress, detail)
      before != proxy().toProxyString()
    }
    if (changed) pushNetCfgToCore()
  }

  /**
   * Give the running core the current proxy address (real Tor port or dead address).
   * Runs serially on the API thread; if the core answers with an error, it is retried a few times.
   */
  fun pushNetCfgToCore() {
    if (ChatController.chatModel.chatRunning.value != true) return
    if (ChatController.chatModel.currentUser.value == null) { pendingPush = true; return } // the core accepts nothing without a user; done later in startChat
    pendingPush = false
    withBGApi {
      for (attempt in 1..5) {
        val cfg = ChatController.getNetCfg()
        val target = cfg.socksProxy
        if (ChatController.apiSetNetworkConfig(cfg, showAlertOnError = false)) { lastPushed = target; return@withBGApi }
        kotlinx.coroutines.delay(400L * attempt)
      }
      Log.e("TEKILI_TOR", "core did not accept network config")
    }
  }
}

/**
 * Starts the embedded Tor unless it is already running (idempotent, returns immediately).
 * [allowForeground]: Android may start Tor as a foreground service with a small notification while the app is in the
 * background (needed for the periodic fetch without the notification service).
 */
expect fun torStart(allowForeground: Boolean = false)

/** Stops Tor (e.g. when the chat is stopped or the background fetch has finished). */
expect fun torStop()

/** Restarts Tor, e.g. after the bridge settings changed. */
expect fun torRestart()

/** Asks Tor for new circuits (NEWNYM); existing connections continue, new ones use new circuits. */
expect fun torNewRoute()

/**
 * Built-in bridges as of 2026-10-30, taken from Orbot (`app/src/main/assets/builtin-bridges.json`),
 * identical to the Tor Browser list. The checksum of the source file was recorded when it was imported.
 * Renew on Tor Browser/Orbot updates.
 */
object TorBuiltInBridges {
  val obfs4: List<String> = listOf(
    "obfs4 212.83.43.74:443 39562501228A4D5E27FCA4C0C81A01EE23AE3EE4 cert=PBwr+S8JTVZo6MPdHnkTwXJPILWADLqfMGoVvhZClMq/Urndyd42BwX9YFJHZnBB3H0XCw iat-mode=1",
    "obfs4 146.57.248.225:22 10A6CD36A537FCE513A322361547444B393989F0 cert=K1gDtDAIcUfeLqbstggjIw2rtgIKqdIhUlHp82XRqNSq/mtAjp1BIC9vHKJ2FAEpGssTPw iat-mode=0",
    "obfs4 212.83.43.95:443 BFE712113A72899AD685764B211FACD30FF52C31 cert=ayq0XzCwhpdysn5o0EyDUbmSOx3X/oTEbzDMvczHOdBJKlvIdHHLJGkZARtT4dcBFArPPg iat-mode=1",
    "obfs4 51.222.13.177:80 5EDAC3B810E12B01F6FD8050D2FD3E277B289A08 cert=2uplIpLQ0q9+0qMFrK5pkaYRDOe460LL9WHBvatgkuRr/SL31wBOEupaMMJ6koRE6Ld0ew iat-mode=0",
    "obfs4 45.145.95.6:27015 C5B7CD6946FF10C5B3E89691A7D3F2C122D2117C cert=TD7PbUO0/0k6xYHMPW3vJxICfkMZNdkRrb63Zhl5j9dW3iRGiCx0A7mPhe5T2EDzQ35+Zw iat-mode=0",
    "obfs4 37.218.245.14:38224 D9A82D2F9C2F65A18407B1D2B764F130847F8B5D cert=bjRaMrr1BRiAW8IE9U5z27fQaYgOhX1UCmOpg2pFpoMvo6ZgQMzLsaTzzQNTlm7hNcb+Sg iat-mode=0",
    "obfs4 209.148.46.65:443 74FAD13168806246602538555B5521A0383A1875 cert=ssH+9rP8dG2NLDN2XuFw63hIO/9MNNinLmxQDpVa+7kTOa9/m+tGWT1SmSYpQ9uTBGa6Hw iat-mode=0",
  )

  private const val SNOWFLAKE_ARGS =
    "url=https://1098762253.rsc.cdn77.org/ fronts=app.datapacket.com,www.datapacket.com " +
      "ice=stun:stun.epygi.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.mixvoip.com:3478," +
      "stun:stun.telnyx.com:3478,stun:stun.hot-chilli.net:3478,stun:stun.fitauto.ru:3478,stun:stun.m-online.net:3478 " +
      "utls-imitate=hellorandomizedalpn"

  val snowflake: List<String> = listOf(
    "snowflake 192.0.2.4:80 8838024498816A039FCBBAB14E6F40A0843051FA fingerprint=8838024498816A039FCBBAB14E6F40A0843051FA $SNOWFLAKE_ARGS",
    "snowflake 192.0.2.3:80 2B280B23E1107BB62ABFC40DDCC8824814F80A72 fingerprint=2B280B23E1107BB62ABFC40DDCC8824814F80A72 $SNOWFLAKE_ARGS",
  )

  /** Snowflake broker, fronting domains and STUN servers, from the same bridge line. */
  const val SNOWFLAKE_BROKER = "https://1098762253.rsc.cdn77.org/"
  const val SNOWFLAKE_FRONTS = "app.datapacket.com,www.datapacket.com"
  const val SNOWFLAKE_ICE =
    "stun:stun.epygi.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.mixvoip.com:3478," +
      "stun:stun.telnyx.com:3478,stun:stun.hot-chilli.net:3478,stun:stun.fitauto.ru:3478,stun:stun.m-online.net:3478"

  /** Lines from the user input field: one bridge per line, with or without a leading "Bridge"/"bridge"; whitespace normalised. */
  fun parseCustom(text: String): List<String> =
    text.lines()
      .map { it.trim().removePrefix("Bridge ").removePrefix("bridge ").trim().split(Regex("\\s+")).joinToString(" ") }
      .filter { it.isNotEmpty() && !it.startsWith("#") }

  /** Transport name of a bridge line (obfs4, snowflake, webtunnel, meek_lite …); empty for "plain" bridges (IP:port fingerprint). */
  fun transportOf(line: String): String? {
    val first = line.trim().split(Regex("\\s+")).firstOrNull() ?: return null
    // A plain bridge starts with IP:port, a pluggable transport with its name
    return if (first.isEmpty() || first.first().isDigit() || first.startsWith("[")) null else first.lowercase()
  }

  private val knownTransports = setOf("obfs4", "obfs3", "obfs2", "scramblesuit", "meek_lite", "webtunnel", "snowflake")

  /** Valid bridge line: printable ASCII only without torrc special characters, known transport, address IP:port. */
  fun isValidLine(line: String): Boolean {
    if (line.any { it.code < 0x20 || it.code > 0x7e }) return false
    if (line.contains('\\') || line.contains('"') || line.contains('#')) return false
    val parts = line.trim().split(Regex("\\s+"))
    if (parts.size < 2) return false
    val t = transportOf(line)
    if (t != null && t !in knownTransports) return false
    val addrIdx = if (t == null) 0 else 1
    val addr = parts.getOrNull(addrIdx) ?: return false
    return Regex("^(\\[[0-9a-fA-F:]+]|[0-9.]+):[0-9]{1,5}$").matches(addr)
  }

  /**
   * Bridge lines for the selected mode. Returns null if the mode requires bridges but there is no (completely)
   * valid list; then Tor must NOT start without bridges (fail-closed for the bridge promise).
   */
  fun linesFor(mode: TorBridgeMode, customText: String?): List<String>? = when (mode) {
    TorBridgeMode.NONE -> emptyList()
    TorBridgeMode.OBFS4 -> obfs4
    TorBridgeMode.SNOWFLAKE -> snowflake
    TorBridgeMode.CUSTOM -> {
      val raw = parseCustom(customText ?: "")
      if (raw.isEmpty() || !raw.all { isValidLine(it) }) null else raw
    }
  }
}
