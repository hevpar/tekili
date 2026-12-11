package chat.simplex.app

/**
 * Têkilî: progress arithmetic of the in-app update, without Android classes so that it can be tested on the JVM.
 * Sizes are shown in MB of 1 000 000 bytes, as Android itself shows file sizes.
 */
object TekiliNuvekirinPesve {
  const val MB = 1_000_000L
  const val NAVBER_MS = 500L

  /** Whole MB, rounded; never negative. Rounding keeps the loaded value at or below the total. */
  fun mb(bytes: Long): Long = if (bytes <= 0) 0 else (bytes + MB / 2) / MB

  /** Text of the download line, e.g. "Downloading: 34 of 88 MB (39 %)"; the percent sign is added here, string resources cannot hold it. */
  fun nivis(tev: Long, hemu: Long, biMezinahi: String, beMezinahi: String): String {
    val ji100 = ji100(tev, hemu) ?: return String.format(beMezinahi, mb(tev))
    return String.format(biMezinahi, mb(tev), mb(hemu)) + " ($ji100 %)"
  }

  /** Percent 0..100, or null when the server did not send a size (indeterminate progress). */
  fun ji100(tev: Long, hemu: Long): Int? = if (hemu <= 0) null else (tev.coerceAtLeast(0) * 100 / hemu).coerceIn(0, 100).toInt()

  /**
   * Update the display at most every [NAVBER_MS]: with a known size only when the percentage moved,
   * without a size whenever the interval has passed (the loaded MB keep growing).
   */
  fun diveNuBike(niha: Long, dem: Long, ji100Niha: Int?, ji100Bere: Int?): Boolean =
    niha - dem >= NAVBER_MS && (ji100Niha == null || ji100Niha != ji100Bere)
}
