package chat.simplex.app

import chat.simplex.common.TekiliLockReminder
import chat.simplex.common.model.GroupMemberStatus
import chat.simplex.common.platform.TEKILI_LANGUAGE_FIXED
import chat.simplex.common.platform.TEKILI_LANGUAGE_SYSTEM
import chat.simplex.common.platform.tekiliResolveLanguage
import chat.simplex.common.views.TekiliIntroClock
import chat.simplex.common.platform.TEKILI_LANGUAGES
import chat.simplex.common.platform.TEKILI_LANGUAGE_CODES
import chat.simplex.common.platform.tekiliLanguageName
import chat.simplex.common.views.newchat.TekiliKanal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
    // clock set back: the day still runs, no second offer
    assertFalse(TekiliLockReminder.shouldOffer(false, false, now + day, now))
    assertFalse(TekiliLockReminder.shouldOffer(false, false, now + 1, now))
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
    // 250 people in all, the owner included: 249 members besides the owner fill the channel
    assertFalse(TekiliKanal.isFull(248))
    assertTrue(TekiliKanal.isFull(249))
    assertTrue(TekiliKanal.isFull(250))
    // unknown occupancy counts as full, never as empty
    assertTrue(TekiliKanal.isFull(null))
    assertEquals(0, TekiliKanal.freePlaces(null))
    assertEquals(1, TekiliKanal.freePlaces(248))
    assertEquals(249, TekiliKanal.freePlaces(0))
    assertEquals(0, TekiliKanal.freePlaces(300))
  }

  @Test
  fun channelPlaces() {
    // invited and joined members hold a place; whoever waits for review or has gone does not
    assertTrue(TekiliKanal.takesPlace(GroupMemberStatus.MemInvited))
    assertTrue(TekiliKanal.takesPlace(GroupMemberStatus.MemAccepted))
    assertTrue(TekiliKanal.takesPlace(GroupMemberStatus.MemConnected))
    assertFalse(TekiliKanal.takesPlace(GroupMemberStatus.MemPendingReview))
    assertFalse(TekiliKanal.takesPlace(GroupMemberStatus.MemLeft))
    assertFalse(TekiliKanal.takesPlace(GroupMemberStatus.MemRemoved))
    assertNull(TekiliKanal.takenPlaces(null))
    val list = List(248) { GroupMemberStatus.MemConnected } + GroupMemberStatus.MemInvited + GroupMemberStatus.MemPendingReview + GroupMemberStatus.MemLeft
    assertEquals(249, TekiliKanal.takenPlaces(list))
    assertTrue(TekiliKanal.isFull(TekiliKanal.takenPlaces(list)))
    assertFalse(TekiliKanal.isFull(TekiliKanal.takenPlaces(list.drop(1))))
  }

  @Test
  fun introEndsWithoutTor() {
    val c = TekiliIntroClock
    // at least 3.5 s, unless tapped
    assertTrue(c.keepWaiting(1000, skipped = false, torConnected = true, waitForTor = true))
    assertFalse(c.keepWaiting(1000, skipped = true, torConnected = true, waitForTor = true))
    assertFalse(c.keepWaiting(3500, skipped = false, torConnected = true, waitForTor = true))
    // waits for Tor, but never longer than 20 s
    assertTrue(c.keepWaiting(19_999, skipped = false, torConnected = false, waitForTor = true))
    assertFalse(c.keepWaiting(20_000, skipped = false, torConnected = false, waitForTor = true))
    assertFalse(c.keepWaiting(5000, skipped = false, torConnected = false, waitForTor = false))
  }

  @Test
  fun systemDefaultLanguage() {
    val S = TEKILI_LANGUAGE_SYSTEM; val F = TEKILI_LANGUAGE_FIXED
    // a language chosen in the Android settings
    assertEquals(TekiliLanguageChoiceOf(F, "de"), tekiliResolveLanguage(S, false, "de", "ku", "de", "en"))
    assertEquals(TekiliLanguageChoiceOf(F, null), tekiliResolveLanguage(null, false, "tr", "ku", "tr", "tr"))
    // "System default" chosen just now: the phone's language if the app has it, otherwise Kurmanji
    assertEquals(TekiliLanguageChoiceOf(S, "fr"), tekiliResolveLanguage(F, false, null, "de", "", "fr"))
    assertEquals(TekiliLanguageChoiceOf(S, "ku"), tekiliResolveLanguage(F, false, null, "de", "", "tr"))
    assertEquals(TekiliLanguageChoiceOf(S, "ku"), tekiliResolveLanguage(F, false, null, "de", "", null))
    // system mode stays stored: every later start and every change of the phone language follows the phone
    assertEquals(TekiliLanguageChoiceOf(S, "sv"), tekiliResolveLanguage(S, false, null, "", "", "sv"))
    assertEquals(TekiliLanguageChoiceOf(S, "el"), tekiliResolveLanguage(S, false, null, null, null, "el"))
    // very first start of a new installation, also before Android 13
    assertEquals(TekiliLanguageChoiceOf(S, "de"), tekiliResolveLanguage(null, true, null, null, "", "de"))
    assertEquals(TekiliLanguageChoiceOf(S, "ku"), tekiliResolveLanguage(null, true, null, null, null, "tr"))
    // an update keeps the language it had; a choice in the app stays
    assertEquals(TekiliLanguageChoiceOf(F, null), tekiliResolveLanguage(null, false, null, null, "", "fr"))
    assertEquals(TekiliLanguageChoiceOf(F, null), tekiliResolveLanguage(F, false, null, "", "", "fr"))
  }

  private fun TekiliLanguageChoiceOf(mode: String, code: String?) = chat.simplex.common.platform.TekiliLanguageChoice(mode, code)

  @Test
  fun languagesAsOnTheWebsite() {
    assertEquals(listOf("ku", "ckb", "de", "en", "el", "fr", "it", "nl", "ca", "sv"), TEKILI_LANGUAGES.map { it.first })
    assertEquals(TEKILI_LANGUAGES.size, TEKILI_LANGUAGE_CODES.size)
    assertEquals("کوردی (سۆرانی)", tekiliLanguageName("ckb"))
    assertEquals("Ελληνικά", tekiliLanguageName("el"))
    assertEquals("Kurdî (Kurmancî)", tekiliLanguageName("xx"))
  }
}
