package chat.simplex.app

import chat.simplex.common.TekiliLockReminder
import chat.simplex.common.platform.TEKILI_LANGUAGES
import chat.simplex.common.platform.TEKILI_LANGUAGE_CODES
import chat.simplex.common.platform.tekiliLanguageName
import chat.simplex.common.views.newchat.TekiliKanal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// ./gradlew :common:testReleaseUnitTest --tests chat.simplex.app.TekiliLockKanalTest
class TekiliLockKanalTest {
  private val day = TekiliLockReminder.INTERVAL_MS
  private val now = 1_800_000_000_000L

  @Test
  fun lockOfferedOnceAfterSetup() {
    assertTrue(TekiliLockReminder.shouldOffer(performLA = false, reminderOff = false, lastAskedAt = 0L, now = now))
  }

  @Test
  fun lockReminderAtMostOnceADay() {
    assertFalse(TekiliLockReminder.shouldOffer(false, false, now - 1000, now))
    assertFalse(TekiliLockReminder.shouldOffer(false, false, now - day + 1, now))
    assertTrue(TekiliLockReminder.shouldOffer(false, false, now - day, now))
    // clock set back: offer again instead of never
    assertTrue(TekiliLockReminder.shouldOffer(false, false, now + day, now))
  }

  @Test
  fun noReminderWithLockOrWhenSwitchedOff() {
    assertFalse(TekiliLockReminder.shouldOffer(performLA = true, reminderOff = false, lastAskedAt = 0L, now = now))
    assertFalse(TekiliLockReminder.shouldOffer(performLA = false, reminderOff = true, lastAskedAt = 0L, now = now))
  }

  @Test
  fun channelLimits() {
    assertEquals(3, TekiliKanal.MAX_OWN)
    assertEquals(250, TekiliKanal.MAX_SUBSCRIBERS)
    assertFalse(TekiliKanal.isFull(249))
    assertTrue(TekiliKanal.isFull(250))
    assertTrue(TekiliKanal.isFull(251))
  }

  @Test
  fun languagesAsOnTheWebsite() {
    assertEquals(listOf("ku", "ckb", "de", "en", "el", "fr", "it", "nl", "ca", "sv"), TEKILI_LANGUAGES.map { it.first })
    assertEquals(TEKILI_LANGUAGES.size, TEKILI_LANGUAGE_CODES.size)
    assertEquals("کوردی (سۆرانی)", tekiliLanguageName("ckb"))
    assertEquals("Ελληνικά", tekiliLanguageName("el"))
    assertEquals("Kurdî (Kurmancî)", tekiliLanguageName("xx"))
  }
}
