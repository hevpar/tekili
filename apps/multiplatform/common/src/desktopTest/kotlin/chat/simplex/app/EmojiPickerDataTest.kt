package chat.simplex.app

import chat.simplex.common.views.chat.*
import chat.simplex.common.views.chat.item.isShortEmoji
import chat.simplex.common.views.helpers.*
import kotlin.test.*

// use this command for testing:
// ./gradlew desktopTest
class EmojiPickerDataTest {
  private val skinToneModifiers = 0x1F3FB..0x1F3FF

  @Test
  fun testBundledDataHasAllCategoriesInOrder() {
    assertEquals(EmojiCategory.entries.toList(), emojiSections.map { it.category })
    emojiSections.forEach { assertTrue(it.emojis.isNotEmpty(), "empty category ${it.category}") }
    assertEquals(1872, emojiSections.sumOf { it.emojis.size })
  }

  @Test
  fun testBundledDataEntries() {
    val all = emojiSections.flatMap { it.emojis }
    assertEquals(all.size, all.map { it.emoji }.toSet().size, "duplicate emoji")
    all.forEach {
      assertTrue(it.emoji.isNotEmpty() && it.name.isNotBlank(), "bad entry $it")
      assertFalse(it.emoji.codePoints().anyMatch { cp -> cp in skinToneModifiers }, "skin tone variant ${it.name}")
    }
    assertEquals(listOf(KURDISTAN_FLAG, KURDISH_TRICOLOR), emojiSections.first().emojis.map { it.emoji })
    assertEquals(EmojiData("😀", "grinning face"), emojiSections[1].emojis.first())
    assertEquals(EmojiData("🏴󠁧󠁢󠁷󠁬󠁳󠁿", "flag: Wales"), emojiSections.last().emojis.last())
  }

  @Test
  fun testParseEmojiData() {
    val sections = parseEmojiData(sequenceOf("@Smileys & Emotion", "😀\tgrinning face", "", "@Flags", "🏁\tchequered flag", "#️⃣\tkeycap: #"))
    assertEquals(
      listOf(
        EmojiSection(EmojiCategory.Smileys, listOf(EmojiData("😀", "grinning face"))),
        EmojiSection(EmojiCategory.Flags, listOf(EmojiData("🏁", "chequered flag"), EmojiData("#️⃣", "keycap: #"))),
      ),
      sections
    )
  }

  @Test
  fun testTekiliFlags() {
    assertEquals(TekiliFlagKind.Kurdistan, tekiliFlagKind(KURDISTAN_FLAG))
    assertEquals(TekiliFlagKind.Tricolor, tekiliFlagKind(KURDISH_TRICOLOR))
    assertEquals(6, KURDISTAN_FLAG.codePointCount(0, KURDISTAN_FLAG.length))
    val text = "a $KURDISTAN_FLAG b $KURDISH_TRICOLOR"
    assertEquals(
      listOf(TekiliFlagKind.Kurdistan to 2, TekiliFlagKind.Tricolor to 17),
      findTekiliFlags(text).map { it.kind to it.range.first }
    )
    assertEquals(1, tekiliEmojiCount(KURDISTAN_FLAG))
    assertEquals(3, tekiliEmojiCount(KURDISTAN_FLAG + KURDISH_TRICOLOR + "😀"))
    assertTrue(searchEmoji(emojiSections, "kurd").size == 2)
    assertTrue(isShortEmoji(KURDISTAN_FLAG) && isShortEmoji(KURDISH_TRICOLOR) && isShortEmoji(KURDISTAN_FLAG.repeat(5)))
    assertFalse(isShortEmoji(KURDISTAN_FLAG.repeat(6)) || isShortEmoji(text))
  }

  @Test
  fun testParseUnknownGroupFails() {
    assertFailsWith<IllegalArgumentException> { parseEmojiData(sequenceOf("@Component", "🏻\tlight skin tone")) }
  }

  @Test
  fun testSearchEmoji() {
    assertEquals(listOf("❤️"), searchEmoji(emojiSections, "red heart").map { it.emoji })
    assertEquals(searchEmoji(emojiSections, "red heart"), searchEmoji(emojiSections, "  RED Heart "))
    val flags = searchEmoji(emojiSections, "flag: ")
    assertTrue(flags.size > 250, "found ${flags.size} flags")
    assertTrue(searchEmoji(emojiSections, "no such emoji name").isEmpty())
  }
}
