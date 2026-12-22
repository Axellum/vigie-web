package fr.auxfilsdesidees.vigie.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val NBSP = '\u00A0'

/** The sentences at the head of the pages: what is known, and nothing else. */
class PageWordsTest {
  @Test
  fun `the sea says its state, its waves and its wind, and leaves out what is not known`() {
    assertEquals("Mer très forte, vagues de 3,8${NBSP}m, vent de 28${NBSP}km/h.", PageWords.sea(3.78, 28.2))
    assertEquals("Vent de 12${NBSP}km/h.", PageWords.sea(null, 12.0))
    assertEquals("Mer belle, vagues de 0,3${NBSP}m.", PageWords.sea(0.3, null))
    assertNull(PageWords.sea(null, null))
  }

  @Test
  fun `the risks are counted, one or several, of one kind or of two`() {
    assertEquals("5 risques naturels et 1 technologique sont recensés ici.", PageWords.risks(5, 1))
    assertEquals("1 risque naturel est recensé ici.", PageWords.risks(1, 0))
    assertEquals("2 risques technologiques sont recensés ici.", PageWords.risks(0, 2))
    assertNull(PageWords.risks(0, 0))
  }

  @Test
  fun `a day is written the same in every strip`() {
    // 2026-12-23, a Wednesday.
    assertEquals("Mer 23", Words.dayAndDate(20_810))
  }
}
