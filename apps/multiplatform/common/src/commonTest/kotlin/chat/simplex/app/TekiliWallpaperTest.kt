package chat.simplex.app

import chat.simplex.common.platform.TekiliCleanup
import chat.simplex.common.ui.theme.*
import chat.simplex.common.views.helpers.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// ./gradlew :common:testReleaseUnitTest --tests chat.simplex.app.TekiliWallpaperTest
// (only plain values here: the Android unit test runs without an app context, so no PresetWallpaper or theme state)
class TekiliWallpaperTest {
  private val haus = TekiliCleanup.hausWallpaper
  private val kilim = ThemeWallpaper(preset = TEKILI_KILIM)

  @Test
  fun defaultIsHausPhoto() {
    assertTrue(tekiliWallpaperType().isTekiliHaus())
    assertEquals(TEKILI_WALLPAPER, haus.imageFile)
    assertTrue(WallpaperType.from(haus).isTekiliHaus())
  }

  @Test
  fun untouchedKilimBecomesHaus() {
    val before = listOf(
      ThemeOverrides("L", DefaultTheme.LIGHT, wallpaper = kilim),
      ThemeOverrides("D", DefaultTheme.DARK, wallpaper = kilim),
    )
    val after = TekiliCleanup.withHausDefault(before, neverMigrated = false)
    assertEquals(listOf(haus, haus), after.map { it.wallpaper })
    assertEquals(listOf("L", "D"), after.map { it.themeId })
  }

  @Test
  fun ownChoicesStay() {
    val before = listOf(
      ThemeOverrides("own", DefaultTheme.LIGHT, wallpaper = ThemeWallpaper(imageFile = "photo.jpg")),
      ThemeOverrides("cats", DefaultTheme.DARK, wallpaper = ThemeWallpaper(preset = "cats")),
      ThemeOverrides("scaled", DefaultTheme.BLACK, wallpaper = kilim.copy(scale = 0.8f)),
      ThemeOverrides("tinted", DefaultTheme.SIMPLEX, wallpaper = kilim.copy(tint = "#ff112233")),
      ThemeOverrides("none", DefaultTheme.DARK, wallpaper = null),
      ThemeOverrides("hausAlready", DefaultTheme.BLACK, wallpaper = haus),
    )
    assertEquals(before, TekiliCleanup.withHausDefault(before, neverMigrated = false))
  }

  @Test
  fun kilimNextToOwnImageIsAChoice() {
    val before = listOf(
      ThemeOverrides("own", DefaultTheme.LIGHT, wallpaper = ThemeWallpaper(imageFile = "photo.jpg")),
      ThemeOverrides("kilim", DefaultTheme.LIGHT, wallpaper = kilim),
      ThemeOverrides("kilimDark", DefaultTheme.DARK, wallpaper = kilim),
    )
    val after = TekiliCleanup.withHausDefault(before, neverMigrated = false)
    assertEquals(kilim, after[1].wallpaper)
    assertEquals(haus, after[2].wallpaper)
  }

  @Test
  fun emptyWallpaperOnlyOnFirstMigration() {
    val before = listOf(ThemeOverrides("none", DefaultTheme.LIGHT, wallpaper = null))
    assertEquals(before, TekiliCleanup.withHausDefault(before, neverMigrated = false))
    assertEquals(haus, TekiliCleanup.withHausDefault(before, neverMigrated = true)[0].wallpaper)
  }

  @Test
  fun hausIsDimmedInDarkThemes() {
    val t = tekiliWallpaperType()
    for (dark in listOf(DefaultTheme.DARK, DefaultTheme.SIMPLEX, DefaultTheme.BLACK)) {
      assertTrue(t.defaultTintColor(dark).alpha >= 0.6f, "$dark")
    }
    assertEquals(0f, t.defaultTintColor(DefaultTheme.LIGHT).alpha) // light: the photo stays clear
  }
}
