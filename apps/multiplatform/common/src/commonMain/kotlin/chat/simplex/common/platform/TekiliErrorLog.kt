package chat.simplex.common.platform

import chat.simplex.common.model.*
import chat.simplex.common.model.ChatController.appPrefs

/**
 * Têkilî: small error memory for "Report a problem".
 *
 * Keeps at most [MAX] entries for at most [KEEP_SECONDS] (7 days), only on this device.
 * Stored is only what helps to find a bug and cannot identify anybody: the hour (not the minute), kind,
 * command type (e.g. "apiSendMessages") and error class names (e.g. "Agent.BROKER.TIMEOUT"). Never message
 * texts, names, addresses, server names, links or exception messages. The same error within one hour is one
 * entry with a count. Answers the app expects in normal use (see [expected]) are not errors and are not kept.
 * The user sees everything before sending and can leave it out.
 */
object TekiliErrorLog {
  const val MAX = 20
  const val KEEP_SECONDS = 7L * 24 * 3600
  private const val HOUR = 3600L

  data class Entry(val time: Long, val kind: String, val detail: String, val count: Int)

  private val lock = Any()

  /** Error answer of the core to a command. */
  fun api(cmdType: String, err: ChatError) {
    if (expected(cmdType, err)) return
    record("api", "$cmdType ${errorName(err)}")
  }

  /** Answers that are part of normal use: no address yet, no profile yet (first start). */
  private fun expected(cmdType: String, err: ChatError): Boolean = when {
    err is ChatError.ChatErrorChat && err.errorType is ChatErrorType.NoActiveUser -> true
    err is ChatError.ChatErrorStore && err.storeError is StoreError.UserContactLinkNotFound -> cmdType == "apiShowMyAddress"
    else -> false
  }

  /** Crash caught by the global handler: exception class and the place in Têkilî's own code. */
  fun crash(e: Throwable) {
    val frame = e.stackTrace.firstOrNull { it.className.startsWith("chat.simplex.") }
    val where = frame?.let { " @ ${it.fileName ?: "?"}:${it.lineNumber}" } ?: ""
    record("crash", "${e.javaClass.name}$where")
  }

  fun entries(now: Long = nowSeconds()): List<Entry> = synchronized(lock) {
    load().filter { now - it.time <= KEEP_SECONDS }
  }

  /** Start of the hour; older entries were kept to the second and are shown the same way. */
  private fun hour(t: Long): Long = t - t.mod(HOUR)

  fun clear() = synchronized(lock) { appPrefs.tekiliErrorLog.set(null) }

  private fun record(kind: String, detail: String) {
    try {
      synchronized(lock) {
        val now = nowSeconds()
        val h = hour(now)
        val d = clean(detail)
        val list = load().filter { now - it.time <= KEEP_SECONDS }.toMutableList()
        val i = list.indexOfLast { it.time == h && it.kind == kind && it.detail == d }
        if (i >= 0) {
          list[i] = list[i].copy(count = list[i].count + 1)
        } else {
          list.add(Entry(h, kind, d, 1))
        }
        save(list.takeLast(MAX))
      }
    } catch (e: Throwable) {
      // the error memory must never cause an error itself
      Log.e(TAG, "TekiliErrorLog: ${e.javaClass.simpleName}")
    }
  }

  private fun errorName(err: ChatError): String = when (err) {
    is ChatError.ChatErrorChat -> "Chat.${name(err.errorType)}"
    is ChatError.ChatErrorAgent -> "Agent." + when (val a = err.agentError) {
      is AgentErrorType.CMD -> "CMD.${name(a.cmdErr)}"
      is AgentErrorType.CONN -> "CONN.${name(a.connErr)}"
      is AgentErrorType.SMP -> "SMP.${name(a.smpErr)}"
      is AgentErrorType.XFTP -> "XFTP.${name(a.xftpErr)}"
      is AgentErrorType.PROXY -> "PROXY.${name(a.proxyErr)}"
      is AgentErrorType.BROKER -> "BROKER.${name(a.brokerErr)}"
      is AgentErrorType.AGENT -> "AGENT.${name(a.agentErr)}"
      else -> name(a)
    }
    is ChatError.ChatErrorStore -> "Store.${name(err.storeError)}"
    is ChatError.ChatErrorDatabase -> "Database.${name(err.databaseError)}"
    is ChatError.ChatErrorRemoteHost -> "RemoteHost.${name(err.remoteHostError)}"
    is ChatError.ChatErrorRemoteCtrl -> "RemoteCtrl.${name(err.remoteCtrlError)}"
    is ChatError.ChatErrorInvalidJSON -> "InvalidJSON"
  }

  /** Only the name of the class or enum value, never its content. */
  private fun name(x: Any): String = if (x is Enum<*>) x.name else (x::class.simpleName ?: "?")

  /** Only characters that class names, command types and file names use. */
  private fun clean(s: String): String = s.filter { it.isLetterOrDigit() || it in " ._:@\$-" }.take(160)

  private fun load(): List<Entry> {
    val raw = appPrefs.tekiliErrorLog.get() ?: return emptyList()
    return raw.split("\n").mapNotNull { line ->
      val p = line.split("\t")
      if (p.size != 4) null else {
        val t = p[0].toLongOrNull(); val n = p[3].toIntOrNull()
        if (t == null || n == null) null else Entry(hour(t), p[1], p[2], n)
      }
    }
  }

  private fun save(list: List<Entry>) {
    appPrefs.tekiliErrorLog.set(if (list.isEmpty()) null else list.joinToString("\n") { "${it.time}\t${it.kind}\t${it.detail}\t${it.count}" })
  }

  private fun nowSeconds(): Long = System.currentTimeMillis() / 1000
}
