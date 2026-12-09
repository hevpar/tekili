package chat.simplex.common.views.chat

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import androidx.compose.runtime.Composable
import chat.simplex.common.platform.Log
import chat.simplex.common.platform.androidAppContext
import chat.simplex.common.views.helpers.keepScreenOn
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "TEKILI_FUNK"
private const val MIME = "audio/amr-wb"
private const val SR = 16000
private const val FRAME = 320                 // 20 ms
private const val BITRATE = 15850             // AMR-WB mode 4: well intelligible, ≈ 2 kB per second
private const val CHUNK_BYTES = 1300          // ≈ 0.6 s of audio per chunk
private const val PREBUFFER_MS = 900
private const val REBUFFER_MS = 500
private const val MAX_FRAMES_PER_CHUNK = 400  // 8 s of audio: more does not fit into a real message
private const val MAX_QUEUED_MS = 20_000      // more than 20 s of audio never waits for playback (flood protection)

/** Frame size per AMR-WB frame type including the header byte (RFC 4867, storage format). */
private val AMR_WB_SIZES = intArrayOf(18, 24, 33, 37, 41, 47, 51, 59, 61, 6, 1, 1, 1, 1, 1, 1)

@Composable
actual fun rememberTekiliMicRequest(): () -> Unit {
  val permissionsState = rememberMultiplePermissionsState(listOf(Manifest.permission.RECORD_AUDIO))
  return { permissionsState.launchMultiplePermissionRequest() }
}

actual val tekiliFunkSupported: Boolean by lazy {
  runCatching {
    val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
    val fmt = MediaFormat.createAudioFormat(MIME, SR, 1)
    list.findEncoderForFormat(fmt) != null && list.findDecoderForFormat(fmt) != null
  }.getOrDefault(false)
}

actual fun createFunkAudioEngine(): FunkAudioEngine = AndroidFunkAudio()

private fun sysProp(key: String): String = runCatching {
  Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String
}.getOrDefault("")

private sealed class PlayItem {
  class Pcm(val data: ShortArray, val local: Boolean = false) : PlayItem()
  class RxEnd(val onIdle: () -> Unit) : PlayItem()
}

private class AndroidFunkAudio : FunkAudioEngine {
  // Debug log and test tone only if "setprop debug.tekili.funk 1" was set on the test device via adb (an app cannot set this itself)
  private val debuggable = sysProp("debug.tekili.funk") == "1"
  private val audioManager = androidAppContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  private val queue = LinkedBlockingQueue<PlayItem>()
  private val queuedMs = AtomicInteger(0)
  // one thread, at most 32 pending tasks; anything beyond is dropped (flood protection)
  private val decodeExec = java.util.concurrent.ThreadPoolExecutor(
    1, 1, 0L, TimeUnit.MILLISECONDS, java.util.concurrent.ArrayBlockingQueue<Runnable>(32), java.util.concurrent.ThreadPoolExecutor.DiscardPolicy()
  )
  @Volatile private var wantCapture = false
  @Volatile private var released = false
  @Volatile private var capturing = false
  @Volatile private var rxOpen = false
  private var captureThread: Thread? = null
  private var decoder: MediaCodec? = null
  private var decPts = 0L
  private var focusRequest: AudioFocusRequest? = null

  private val track: AudioTrack by lazy {
    val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
    AudioTrack.Builder()
      .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
      .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
      .setBufferSizeInBytes(max(minBuf, SR)) // ≥ 0.5 s
      .setTransferMode(AudioTrack.MODE_STREAM)
      .build().also { it.play() }
  }

  private val playThread = Thread({ playLoop() }, "tekili-funk-play").apply { isDaemon = true; start() }

  init {
    keepScreenOn(true)
    runCatching {
      val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .build()
      audioManager.requestAudioFocus(req)
      focusRequest = req
    }
    if (debuggable) decodeExec.execute { selfTest() }
  }

  // ---------- Playback ----------

  private fun playLoop() {
    var waitingFor = PREBUFFER_MS // ms that should be buffered before playback starts (or resumes)
    var waitSince = 0L
    while (!released) {
      try {
        val head = queue.peek()
        if (head == null) {
          if (rxOpen && waitingFor == 0) waitingFor = REBUFFER_MS // line stalls: collect some audio first
          Thread.sleep(20)
          continue
        }
        if (head is PlayItem.Pcm && !head.local) {
          if (capturing) { Thread.sleep(30); continue } // half duplex: while I am talking, the other side's audio waits
          if (waitingFor > 0) {
            val t = System.currentTimeMillis()
            if (waitSince == 0L) waitSince = t
            if (rxOpen && queuedMs.get() < waitingFor && t - waitSince < 1600) {
              Thread.sleep(20)
              continue
            }
            waitingFor = 0
            waitSince = 0L
          }
        }
        when (val item = queue.poll() ?: continue) {
          is PlayItem.Pcm -> {
            if (!item.local) queuedMs.addAndGet(-(item.data.size * 1000 / SR))
            writeNow(item.data)
          }
          is PlayItem.RxEnd -> {
            writeNow(toneRoger())
            waitingFor = PREBUFFER_MS
            waitSince = 0L
            runCatching { item.onIdle() }
          }
        }
      } catch (e: InterruptedException) {
        break
      } catch (e: Throwable) {
        Log.e(TAG, "play: ${e.javaClass.simpleName}: ${e.message}")
      }
    }
  }

  private fun writeNow(pcm: ShortArray) {
    var off = 0
    while (off < pcm.size && !released) {
      val n = track.write(pcm, off, pcm.size - off)
      if (n <= 0) break
      off += n
    }
  }

  override fun beginRx() {
    if (!rxOpen) {
      if (debuggable) android.util.Log.d(TAG, "beginn")
      rxOpen = true
      queue.put(PlayItem.Pcm(toneRxStart(), local = true))
    }
  }

  override fun play(frames: ByteArray) {
    if (released) return
    if (debuggable) android.util.Log.d(TAG, "an ${frames.size} B")
    decodeExec.execute {
      try {
        val pcm = decode(frames)
        if (pcm.isNotEmpty() && queuedMs.get() < MAX_QUEUED_MS) {
          if (debuggable) android.util.Log.d(TAG, "rx ${frames.size} B → ${pcm.size * 1000 / SR} ms, rms=${"%.0f".format(rms(pcm))}, f≈${"%.0f".format(freq(pcm))} Hz")
          queuedMs.addAndGet(pcm.size * 1000 / SR)
          queue.put(PlayItem.Pcm(pcm))
        }
      } catch (e: Throwable) {
        Log.e(TAG, "decode: ${e.javaClass.simpleName}: ${e.message}")
        runCatching { decoder?.release() }
        decoder = null
      }
    }
  }

  override fun endRx(onIdle: () -> Unit) {
    // on the same thread as decoding, so that the end lands after the last chunk
    runCatching {
      decodeExec.execute {
        rxOpen = false
        queue.put(PlayItem.RxEnd(onIdle))
      }
    }
  }

  private fun decode(bytes: ByteArray): ShortArray {
    val dec = decoder ?: MediaCodec.createDecoderByType(MIME).also {
      it.configure(MediaFormat.createAudioFormat(MIME, SR, 1), null, null, 0)
      it.start()
      decoder = it
      decPts = 0
    }
    val out = ArrayList<ShortArray>()
    val info = MediaCodec.BufferInfo()
    fun drain(timeoutUs: Long) {
      while (true) {
        val o = dec.dequeueOutputBuffer(info, timeoutUs)
        if (o >= 0) {
          if (info.size > 0) {
            val b = dec.getOutputBuffer(o)!!
            b.position(info.offset); b.limit(info.offset + info.size)
            val s = ShortArray(info.size / 2)
            b.order(ByteOrder.nativeOrder()).asShortBuffer().get(s)
            out.add(s)
          }
          dec.releaseOutputBuffer(o, false)
        } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || o == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
          continue
        } else break
      }
    }
    var i = 0
    var frames = 0
    while (i < bytes.size) {
      val ft = (bytes[i].toInt() shr 3) and 0x0F
      val size = AMR_WB_SIZES[ft]
      if (i + size > bytes.size || frames >= MAX_FRAMES_PER_CHUNK) break
      if (ft > 8) { i += size; continue } // speech frames only; silence and empty frames (tiny, but 20 ms of audio) are skipped
      var fed = false
      var tries = 0
      while (!fed && tries < 50) {
        val idx = dec.dequeueInputBuffer(10_000)
        if (idx >= 0) {
          val b = dec.getInputBuffer(idx)!!
          b.clear()
          b.put(bytes, i, size)
          dec.queueInputBuffer(idx, 0, size, decPts, 0)
          decPts += 20_000
          fed = true
        } else {
          drain(0)
          tries++
        }
      }
      drain(0)
      i += size
      frames++
    }
    // briefly wait for what the decoder still holds
    val want = frames * FRAME
    var have = out.sumOf { it.size }
    var waits = 0
    while (have < want && waits < 20) {
      drain(5_000)
      have = out.sumOf { it.size }
      waits++
    }
    val all = ShortArray(have)
    var p = 0
    out.forEach { System.arraycopy(it, 0, all, p, it.size); p += it.size }
    return all
  }

  // ---------- Recording ----------

  @SuppressLint("MissingPermission")
  override fun startCapture(onFrames: (ByteArray) -> Unit, onLevel: (Float) -> Unit): Boolean {
    if (capturing || released) return false
    wantCapture = true
    val testTone = debuggable && sysProp("debug.tekili.funk.tone") == "1" // test device only: tone instead of microphone
    val rec: AudioRecord? = if (testTone) null else try {
      val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
      AudioRecord(MediaRecorder.AudioSource.MIC, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf, FRAME * 2 * 10)).also {
        if (it.state != AudioRecord.STATE_INITIALIZED) { it.release(); return false }
        runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(it.audioSessionId)?.enabled = true }
        runCatching { if (AutomaticGainControl.isAvailable()) AutomaticGainControl.create(it.audioSessionId)?.enabled = true }
        it.startRecording()
      }
    } catch (e: Throwable) {
      Log.e(TAG, "mic: ${e.javaClass.simpleName}: ${e.message}")
      return false
    }
    val enc = try {
      newEncoder()
    } catch (e: Throwable) {
      Log.e(TAG, "encoder: ${e.javaClass.simpleName}: ${e.message}")
      runCatching { rec?.stop(); rec?.release() }
      return false
    }
    if (!wantCapture || released) {
      // released in the meantime: do not start at all
      runCatching { rec?.stop() }; runCatching { rec?.release() }
      runCatching { enc.stop() }; runCatching { enc.release() }
      return false
    }
    capturing = true
    captureThread = Thread({
      val pcm = ShortArray(FRAME)
      val chunk = ByteArrayOutputStream()
      val info = MediaCodec.BufferInfo()
      var pts = 0L
      var t = 0
      var sent = 0
      fun drain(timeoutUs: Long) {
        while (true) {
          val o = enc.dequeueOutputBuffer(info, timeoutUs)
          if (o >= 0) {
            if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
              val b = enc.getOutputBuffer(o)!!
              b.position(info.offset); b.limit(info.offset + info.size)
              val a = ByteArray(info.size)
              b.get(a)
              chunk.write(a)
            }
            enc.releaseOutputBuffer(o, false)
          } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || o == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
            continue
          } else break
        }
      }
      try {
        while (capturing && wantCapture && !released) {
          val n = if (rec != null) rec.read(pcm, 0, FRAME) else {
            for (k in 0 until FRAME) { pcm[k] = (sin(2 * PI * 600 * (t + k) / SR) * 9000).toInt().toShort() }
            t += FRAME
            Thread.sleep(20)
            FRAME
          }
          if (n <= 0) continue
          onLevel(min(1f, (rms(pcm, n) / 5000.0).toFloat()))
          val idx = enc.dequeueInputBuffer(20_000)
          if (idx >= 0) {
            val b = enc.getInputBuffer(idx)!!
            b.clear()
            b.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, 0, n)
            enc.queueInputBuffer(idx, 0, n * 2, pts, 0)
            pts += n * 1_000_000L / SR
          }
          drain(0)
          if (chunk.size() >= CHUNK_BYTES) {
            sent += chunk.size()
            onFrames(chunk.toByteArray())
            chunk.reset()
          }
        }
        var waits = 0
        while (waits < 6) { drain(10_000); waits++ }
        if (chunk.size() > 0) {
          sent += chunk.size()
          onFrames(chunk.toByteArray())
        }
        if (debuggable) android.util.Log.d(TAG, "tx fertig: $sent B in ${pts / 1000} ms")
      } catch (e: Throwable) {
        Log.e(TAG, "capture: ${e.javaClass.simpleName}: ${e.message}")
      } finally {
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        runCatching { enc.stop() }
        runCatching { enc.release() }
        capturing = false
      }
    }, "tekili-funk-rec").apply { start() }
    return true
  }

  override fun stopCapture() {
    // always applies, also to a recording that is just starting
    wantCapture = false
    val t = captureThread
    capturing = false
    runCatching { t?.join(1500) }
    captureThread = null
  }

  override fun flush() {
    queue.clear()
    queuedMs.set(0)
    rxOpen = false
  }

  private fun newEncoder(): MediaCodec {
    val fmt = MediaFormat.createAudioFormat(MIME, SR, 1)
    fmt.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
    fmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, FRAME * 2 * 4)
    return MediaCodec.createEncoderByType(MIME).also {
      it.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      it.start()
    }
  }

  // ---------- Tones ----------

  override fun tone(tone: FunkTone) {
    if (released) return
    val pcm = when (tone) {
      FunkTone.PttDown -> sweep(760.0, 1180.0, 70, 0.22)
      FunkTone.PttUp -> sweep(1180.0, 760.0, 70, 0.22)
      FunkTone.RxStart -> toneRxStart()
      FunkTone.Roger -> toneRoger()
      FunkTone.Connected -> sweep(660.0, 660.0, 90, 0.25) + silence(40) + sweep(990.0, 990.0, 140, 0.25)
      FunkTone.Ended -> sweep(700.0, 700.0, 110, 0.22) + silence(40) + sweep(470.0, 470.0, 180, 0.22)
      FunkTone.Calling -> sweep(880.0, 880.0, 120, 0.16) + silence(120) + sweep(880.0, 880.0, 120, 0.16)
    }
    queue.put(PlayItem.Pcm(pcm, local = true))
  }

  private fun toneRxStart() = noise(45, 0.05) + sweep(900.0, 1250.0, 60, 0.18)
  private fun toneRoger() = sweep(1250.0, 1250.0, 70, 0.2) + silence(25) + sweep(940.0, 940.0, 110, 0.2) + noise(50, 0.04)

  private fun sweep(f0: Double, f1: Double, ms: Int, amp: Double): ShortArray {
    val n = SR * ms / 1000
    val a = ShortArray(n)
    var ph = 0.0
    for (i in 0 until n) {
      val f = f0 + (f1 - f0) * i / n
      ph += 2 * PI * f / SR
      val env = min(1.0, min(i, n - i) / (SR * 0.008)) // fade in and out over 8 ms so nothing clicks
      a[i] = (sin(ph) * amp * env * Short.MAX_VALUE).toInt().toShort()
    }
    return a
  }

  private fun noise(ms: Int, amp: Double): ShortArray {
    val n = SR * ms / 1000
    val r = java.util.Random(7)
    return ShortArray(n) { (r.nextGaussian() * amp * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort() }
  }

  private fun silence(ms: Int) = ShortArray(SR * ms / 1000)

  // ---------- Helpers ----------

  private fun rms(a: ShortArray, n: Int = a.size): Double {
    if (n == 0) return 0.0
    var s = 0.0
    for (i in 0 until n) s += a[i].toDouble() * a[i]
    return sqrt(s / n)
  }

  /** Rough pitch via zero crossings, only for the debug log. */
  private fun freq(a: ShortArray): Double {
    if (a.size < 2) return 0.0
    var z = 0
    for (i in 1 until a.size) if ((a[i - 1] < 0) != (a[i] < 0)) z++
    return z / 2.0 * SR / a.size
  }

  /** Debug builds only: tone → encoder → decoder, result into the log. */
  private fun selfTest() {
    try {
      val enc = newEncoder()
      val info = MediaCodec.BufferInfo()
      val bytes = ByteArrayOutputStream()
      val pcm = ShortArray(FRAME)
      var pts = 0L
      fun drain(t: Long) {
        while (true) {
          val o = enc.dequeueOutputBuffer(info, t)
          if (o >= 0) {
            if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
              val b = enc.getOutputBuffer(o)!!
              b.position(info.offset); b.limit(info.offset + info.size)
              val a = ByteArray(info.size); b.get(a); bytes.write(a)
            }
            enc.releaseOutputBuffer(o, false)
          } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue else break
        }
      }
      for (f in 0 until 50) {
        for (k in 0 until FRAME) pcm[k] = (sin(2 * PI * 440 * (f * FRAME + k) / SR) * 9000).toInt().toShort()
        val idx = enc.dequeueInputBuffer(50_000)
        if (idx >= 0) {
          val b = enc.getInputBuffer(idx)!!
          b.clear(); b.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm)
          enc.queueInputBuffer(idx, 0, FRAME * 2, pts, 0)
          pts += 20_000
        }
        drain(0)
      }
      repeat(10) { drain(10_000) }
      enc.stop(); enc.release()
      val enc0 = bytes.toByteArray()
      val dec = decode(enc0)
      runCatching { decoder?.stop(); decoder?.release() }
      decoder = null
      android.util.Log.d(TAG, "selftest: 1000 ms Ton 440 Hz → ${enc0.size} B → ${dec.size * 1000 / SR} ms, rms=${"%.0f".format(rms(dec))}, f≈${"%.0f".format(freq(dec))} Hz")
    } catch (e: Throwable) {
      Log.e(TAG, "selftest: ${e.javaClass.simpleName}: ${e.message}")
    }
  }

  override fun release() {
    if (released) return
    stopCapture()
    released = true
    keepScreenOn(false)
    queue.clear()
    runCatching { playThread.interrupt() }
    runCatching { playThread.join(500) }
    runCatching { decodeExec.shutdownNow(); decodeExec.awaitTermination(300, TimeUnit.MILLISECONDS) }
    runCatching { decoder?.stop() }
    runCatching { decoder?.release() }
    decoder = null
    runCatching { track.pause(); track.flush(); track.release() }
    runCatching { focusRequest?.let { audioManager.abandonAudioFocusRequest(it) } }
  }
}
