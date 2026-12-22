package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Place
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** An old position of « Ici » says of when it is, in the head of the card and on the widgets; a recent one says nothing. */
class HereAgeTest {
  private val paris = TimeZone.getTimeZone("Europe/Paris")

  /** Tuesday 15 December 2026, 14:05 in Paris. */
  private val read = 1_797_339_900L
  private val minute = 60L
  private val hour = 3600L
  private val here = Place("Biarritz", 43.48, -1.56, here = true)

  /** What is written, with plain spaces. */
  private fun String.plain() = replace('\u00a0', ' ').replace('\u202f', ' ')

  private fun note(ageS: Long, locating: Boolean = false) = HereAge.note(read, read + ageS, locating, paris)

  private fun label(ageS: Long, place: Place = here) = HereAge.label(place, read, read + ageS, paris).plain()

  @Before fun french() = LangRes.french()

  @After fun back() = LangRes.french()

  @Test
  fun `the head says nothing of a recent position, and the hour of an old one`() {
    assertNull(note(0))
    assertNull(note(29 * minute + 59))
    assertEquals("Position de 14 h 05, il y a 30 min", note(30 * minute)!!.text.plain())
    assertEquals("Position de 14 h 05, il y a 2 h", note(2 * hour)!!.text.plain())
    assertEquals("Position d'hier 14 h 05", note(20 * hour)!!.text.plain())
    assertEquals("Position du ven. 11 déc., 14 h 05", HereAge.note(read - 96 * hour, read, false, paris)!!.text.plain())
    assertFalse(note(2 * hour)!!.quiet)
    // The phone's clock put back a little: the position is recent. By hours: nobody knows when it was read.
    assertNull(note(-minute))
    assertEquals("Position pas relue récemment", note(-3 * hour)!!.text)
    assertNull(note(-3 * hour, locating = true))
  }

  @Test
  fun `while a new position is looked for the head says so, quietly`() {
    val n = note(2 * hour, locating = true)!!
    assertEquals("Position de 14 h 05, il y a 2 h · mise à jour…", n.text.plain())
    assertTrue(n.quiet)
    assertNull(note(minute, locating = true))
  }

  @Test
  fun `a position of unknown date is said once the search ended without a new one`() {
    assertNull(HereAge.note(null, read, locating = true, zone = paris))
    val n = HereAge.note(null, read, locating = false, zone = paris)!!
    assertEquals("Position pas relue récemment", n.text)
    assertFalse(n.quiet)
  }

  @Test
  fun `a widget names « Ici » with the hour of an old position`() {
    assertEquals("Ici · Biarritz", label(29 * minute))
    assertEquals("Ici à 14 h 05 · Biarritz", label(30 * minute))
    assertEquals("Ici hier 14 h 05 · Biarritz", label(20 * hour))
    assertEquals("Ici le 15 déc. · Biarritz", label(50 * hour))
    // Without a town, the hour alone; without a date, or for a place that does not follow the phone, the label as it is.
    assertEquals("Ici à 14 h 05", label(hour, here.copy(name = "")))
    assertEquals("Ici · Biarritz", HereAge.label(here, null, read, paris))
    assertEquals("Biarritz", label(50 * hour, here.copy(here = false)))
  }

  @Test
  fun `the same in English`() {
    LangRes.english()
    assertEquals("Position from 14:05, 2 h ago", note(2 * hour)!!.text.plain())
    assertEquals("Position from yesterday 14:05 · updating…", note(20 * hour, locating = true)!!.text.plain())
    assertEquals("Position not read recently", HereAge.note(null, read, false, paris)!!.text)
    assertEquals("Here at 14:05 · Biarritz", label(hour))
    assertEquals("Here yesterday 14:05 · Biarritz", label(20 * hour))
    assertEquals("Here on 15 Dec · Biarritz", label(50 * hour))
  }
}
