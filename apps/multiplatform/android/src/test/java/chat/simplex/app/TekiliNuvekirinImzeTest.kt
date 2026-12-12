package chat.simplex.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class TekiliNuvekirinImzeTest {
  private val par = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
  private val mifte = Base64.getEncoder().encodeToString(par.public.encoded)
  private val json = "{\n \"versionCode\": 39512,\n \"not\": \"Guhertina nû\"\n}".toByteArray(Charsets.UTF_8)

  private fun imze(data: ByteArray): String = Base64.getEncoder().encodeToString(
    Signature.getInstance("SHA256withECDSA").run { initSign(par.private); update(data); sign() })

  @Test
  fun signedAnnouncement() {
    assertTrue(TekiliNuvekirinImze.rast(json, imze(json), mifte))
    // with a line break at the end, as base64 may write it
    assertTrue(TekiliNuvekirinImze.rast(json, imze(json) + "\n", mifte))
  }

  @Test
  fun changedOrForgedAnnouncement() {
    val sig = imze(json)
    assertFalse(TekiliNuvekirinImze.rast(json + ' '.code.toByte(), sig, mifte))
    val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    assertFalse(TekiliNuvekirinImze.rast(json, sig, Base64.getEncoder().encodeToString(other.public.encoded)))
    assertFalse(TekiliNuvekirinImze.rast(json, "", mifte))
    assertFalse(TekiliNuvekirinImze.rast(json, "kein base64 !", mifte))
    assertFalse(TekiliNuvekirinImze.rast(json, sig, ""))
  }

  @Test
  fun versionChecks() {
    assertTrue(TekiliNuvekirinImze.derbasDibe(39512, 39511, 39512))
    assertFalse(TekiliNuvekirinImze.derbasDibe(39511, 39511, 0))
    // an older announcement than the highest seen is ignored
    assertFalse(TekiliNuvekirinImze.derbasDibe(39512, 39509, 39513))
    assertTrue(TekiliNuvekirinImze.apkLiHevDike(39512, 39512))
    assertFalse(TekiliNuvekirinImze.apkLiHevDike(39513, 39512))
    assertFalse(TekiliNuvekirinImze.apkLiHevDike(39511, 39512))
  }

  @Test
  fun keyRequired() {
    assertTrue(TekiliNuvekirinImze.mifteDurist(mifte))
    // empty or broken key: nothing is accepted
    assertFalse(TekiliNuvekirinImze.mifteDurist(""))
    assertFalse(TekiliNuvekirinImze.mifteDurist("MFkw"))
    assertFalse(TekiliNuvekirinImze.rast(json, imze(json), ""))
  }

  @Test
  fun highestOnlyRises() {
    assertTrue(TekiliNuvekirinImze.bilindtirinNu(39513, 39512) == 39513L)
    assertTrue(TekiliNuvekirinImze.bilindtirinNu(39511, 39512) == 39512L)
  }

  @Test
  fun pauses() {
    val h6 = 6L * 3600_000; val m30 = 30L * 60_000; val t = 1_800_000_000_000L
    assertTrue(TekiliNuvekirinImze.diveKontrolBike(t, t - h6, 0, h6, m30))
    assertFalse(TekiliNuvekirinImze.diveKontrolBike(t, t - h6 + 1, 0, h6, m30))
    // after a failure not again within 30 minutes
    assertFalse(TekiliNuvekirinImze.diveKontrolBike(t, 0, t - m30 + 1, h6, m30))
    assertTrue(TekiliNuvekirinImze.diveKontrolBike(t, 0, t - m30, h6, m30))
  }

  @Test
  fun fileNames() {
    assertTrue(TekiliNuvekirinImze.koda(TekiliNuvekirinImze.navêPelê(39512) + ".apk") == 39512L)
    assertTrue(TekiliNuvekirinImze.koda("Tekili.apk") == null)
    assertTrue(TekiliNuvekirinImze.koda("Tekili-39512.part") == null)
    assertTrue(TekiliNuvekirinImze.koda("../Tekili-1.apk") == null)
  }
}
