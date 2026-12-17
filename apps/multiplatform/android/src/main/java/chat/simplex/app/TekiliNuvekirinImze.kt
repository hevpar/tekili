package chat.simplex.app

import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Têkilî: checks for the update announcement, kept apart from Android so that they can be tested on the computer.
 *
 * Next to nuve/guherto.json lies guherto.json.sig: Base64 of an ECDSA P-256 signature with SHA-256 over the exact bytes of
 * the JSON file (made with openssl dgst -sha256 -sign by update-bereitstellen.sh). The public key is fixed in the app.
 */
object TekiliNuvekirinImze {
  /** True when [imzeBase64] is a valid signature of [json] for the public key [mifteBase64] (X.509/SPKI, Base64). */
  fun rast(json: ByteArray, imzeBase64: String, mifteBase64: String): Boolean = runCatching {
    val mifte = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(mifteBase64.trim())))
    val imze = Base64.getDecoder().decode(imzeBase64.trim())
    if (imze.isEmpty() || imze.size > 200) return false
    Signature.getInstance("SHA256withECDSA").run {
      initVerify(mifte)
      update(json)
      verify(imze)
    }
  }.getOrDefault(false)

  /**
   * Is the announced [code] worth showing? Higher than the installed version, and not lower than the highest
   * announcement seen so far (an old, replayed announcement is ignored).
   */
  fun derbasDibe(code: Long, eigene: Long, bilindtirin: Long): Boolean = code > eigene && code >= bilindtirin

  /**
   * The versionCode announced for this device: the one of its APK ([abi], since 39515 one per ABI) or, in older
   * announcements, the common one.
   */
  fun kodaApk(abi: Long?, hevpar: Long): Long = abi ?: hevpar

  /** The downloaded APK must carry exactly the versionCode of the announcement. */
  fun apkLiHevDike(apkCode: Long, ragihandin: Long): Boolean = apkCode == ragihandin

  /** Is [mifteBase64] a usable P-256 public key? Without one no announcement is accepted. */
  fun mifteDurist(mifteBase64: String): Boolean = runCatching {
    val k = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(mifteBase64.trim())))
    k is ECPublicKey && k.params.curve.field.fieldSize == 256
  }.getOrDefault(false)

  /** The highest announced version only ever goes up. */
  fun bilindtirinNu(berê: Long, code: Long): Long = maxOf(berê, code)

  /**
   * May the app start check again? Not earlier than [abstand] after the last good check and not earlier than
   * [abstandSerneketin] after the last failed one.
   */
  fun diveKontrolBike(niha: Long, zuletzt: Long, serneketin: Long, abstand: Long, abstandSerneketin: Long): Boolean =
    niha - zuletzt >= abstand && niha - serneketin >= abstandSerneketin

  /** File name of a checked download, one per version. */
  fun navêPelê(code: Long): String = "Tekili-$code"

  /** Version in the name of a checked download, or null. */
  fun koda(navê: String): Long? = Regex("Tekili-([0-9]{1,12})\\.apk").matchEntire(navê)?.groupValues?.get(1)?.toLongOrNull()
}
