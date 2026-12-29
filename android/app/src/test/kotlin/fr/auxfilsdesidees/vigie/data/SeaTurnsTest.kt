package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The way of the tide on the pins of the spots: that of the pills of the beaches beside them, at the minute and not at the hour of the read. */
class SeaTurnsTest {
  private val hour = 1_798_527_600L // 2026-12-29 7:00 UTC, 8:00 in France: the hour of the read
  private fun at(h: Int, m: Int) = hour + (h - 8) * 3_600 + m * 60L

  // The Landes that morning: low water at 2:05, high water at 8:19, low water at 14:29.
  private val landes = listOf(TideExtreme(at(2, 5), false, -1.2), TideExtreme(at(8, 19), true, 1.3), TideExtreme(at(14, 29), false, -1.1))
  private val turns = SeaTurns(mapOf(PlaceMarks.beachId(43.664, -1.444) to landes, PlaceMarks.beachId(48.2, -4.5) to landes.map { it.copy(timeUtc = it.timeUtc - 9 * 3_600) }))
  private val hossegor = pin(43.67, -1.45)

  private fun pin(lat: Double, lon: Double, text: String? = "2,6 m · 10 s", tide: String? = "rising", stage: String? = "high", tideHour: Long? = hour) =
    MapPin("s", "Spot", null, lat, lon, "good", 0, text, tide, stage = stage, tideHour = tideHour)

  private fun SeaTurns.one(pin: MapPin, now: Long) = follow(listOf(pin), now).single()

  @Test
  fun `one read of 8 h rises at 8 h 15 and falls at 8 h 25 and at 9 h 02`() {
    assertEquals(listOf("rising", "falling", "falling"), listOf(at(8, 15), at(8, 25), at(9, 2)).map { turns.one(hossegor, it).tide })
    // The pill of the beach beside it says the same.
    for (t in listOf(at(8, 15), at(8, 25), at(9, 2))) assertEquals(PlaceMarks.tideMark(landes, t)!!.rising, turns.one(hossegor, t).tide == "rising")
  }

  @Test
  fun `the third follows, and the figure of shore fishing with it`() {
    fun third(h: Int, m: Int) = turns.one(hossegor, at(h, m)).stage
    assertEquals(listOf("high", "high", "mid", "low"), listOf(third(8, 25), third(9, 2), third(11, 24), third(13, 30)))
    val fishing = pin(43.67, -1.45, text = SeaMap.thirdWord("high")).copy(textIsThird = true)
    assertEquals(Lang.pick("mi-marée", "mid-tide"), turns.one(fishing, at(11, 24)).text)
    // Shown past its hour before the turns are read: no figure, then the right one.
    val waiting = SeaTurns().one(fishing, at(9, 2))
    assertNull(waiting.text)
    assertEquals(Lang.pick("tiers haut", "high third"), turns.one(waiting, at(9, 2)).text)
    assertEquals("the swell stays", "2,6 m · 10 s", turns.one(hossegor, at(11, 24)).text)
  }

  @Test
  fun `followed again and again, a pin has the way of the last minute`() {
    val late = turns.one(hossegor, at(11, 24))
    assertEquals(turns.one(hossegor, at(8, 15)), turns.one(late, at(8, 15)))
  }

  @Test
  fun `without the turns a pin keeps the way of its hour while it lasts, then has none`() {
    for (known in listOf(SeaTurns(), turns)) {
      // Far from any beach of the list; and with turns, a time past them.
      val alone = pin(46.0, -1.2)
      assertEquals(alone, known.one(alone, at(8, 59)))
      assertNull(known.one(alone, at(9, 0)).tide)
      assertNull(known.one(alone, at(9, 0)).stage)
    }
    assertNull(turns.one(hossegor, at(20, 0)).tide)
  }

  @Test
  fun `a pin without a tide has none`() {
    val none = pin(43.67, -1.45, tide = null, stage = null, tideHour = null)
    assertEquals(none, turns.one(none, at(9, 2)))
  }

  @Test
  fun `a sea that hardly moves has a way and no third`() {
    val flat = SeaTurns(mapOf(PlaceMarks.beachId(43.67, -1.45) to landes.map { it.copy(heightM = it.heightM / 100) }))
    assertEquals("falling" to null, flat.one(hossegor, at(9, 2)).let { it.tide to it.stage })
  }

  @Test
  fun `the id of a beach gives its point back`() {
    assertEquals(43.664 to -1.444, PlaceMarks.pointOf(PlaceMarks.beachId(43.664, -1.444)))
    for (id in listOf("", "ski-a", "beach@", "beach@43", "beach@a,b")) assertNull(id, PlaceMarks.pointOf(id))
  }
}
