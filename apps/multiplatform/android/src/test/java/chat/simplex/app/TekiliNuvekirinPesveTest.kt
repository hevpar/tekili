package chat.simplex.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TekiliNuvekirinPesveTest {
  private val apk = 87_763_078L

  @Test
  fun mb() {
    assertEquals(0, TekiliNuvekirinPesve.mb(-1))
    assertEquals(0, TekiliNuvekirinPesve.mb(0))
    assertEquals(0, TekiliNuvekirinPesve.mb(499_999))
    assertEquals(1, TekiliNuvekirinPesve.mb(500_000))
    assertEquals(88, TekiliNuvekirinPesve.mb(apk))
  }

  @Test
  fun ji100() {
    assertNull(TekiliNuvekirinPesve.ji100(1000, -1))
    assertNull(TekiliNuvekirinPesve.ji100(1000, 0))
    assertEquals(0, TekiliNuvekirinPesve.ji100(0, apk))
    assertEquals(39, TekiliNuvekirinPesve.ji100(34_500_000, apk))
    assertEquals(100, TekiliNuvekirinPesve.ji100(apk, apk))
    // more bytes than announced never shows more than 100
    assertEquals(100, TekiliNuvekirinPesve.ji100(apk + 5, apk))
  }

  @Test
  fun loadedNeverAboveTotal() {
    var tev = 0L
    while (tev <= apk) {
      assertTrue(TekiliNuvekirinPesve.mb(tev) <= TekiliNuvekirinPesve.mb(apk))
      tev += 65_536
    }
  }

  @Test
  fun diveNuBike() {
    // too early, even if the percentage moved
    assertFalse(TekiliNuvekirinPesve.diveNuBike(1_499, 1_000, 40, 39))
    // interval passed, percentage moved
    assertTrue(TekiliNuvekirinPesve.diveNuBike(1_500, 1_000, 40, 39))
    // interval passed, same percentage: nothing new to show
    assertFalse(TekiliNuvekirinPesve.diveNuBike(5_000, 1_000, 40, 40))
    // unknown size: every interval
    assertTrue(TekiliNuvekirinPesve.diveNuBike(1_500, 1_000, null, null))
    assertFalse(TekiliNuvekirinPesve.diveNuBike(1_200, 1_000, null, null))
    // first update right after the start
    assertTrue(TekiliNuvekirinPesve.diveNuBike(123_456_789, 0, 0, null))
  }

  @Test
  fun nivis() {
    val bi = "Wird geladen: %1\$d von %2\$d MB"
    val be = "Wird geladen: %d MB"
    assertEquals("Wird geladen: 35 von 88 MB (39 %)", TekiliNuvekirinPesve.nivis(34_500_000, apk, bi, be))
    assertEquals("Wird geladen: 35 MB", TekiliNuvekirinPesve.nivis(34_500_000, -1, bi, be))
    assertEquals("Wird geladen: 0 von 88 MB (0 %)", TekiliNuvekirinPesve.nivis(0, apk, bi, be))
  }
}
