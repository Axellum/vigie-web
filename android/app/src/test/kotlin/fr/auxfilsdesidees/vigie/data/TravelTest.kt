package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The journeys of « Ici » (sketch B of the voyage plan): a welcome when it is named in another territory far enough, the way
 * back offered when the welcome gave the bell, and nothing for a border crossed near home or a place the site did not name.
 */
class TravelTest {
  private val lorient = Place("Lorient", 47.75, -3.37, "Bretagne", here = true)
  private val quimper = Place("Quimper", 48.0, -4.1, "Bretagne", here = true)
  private val sainteAnne = Place("Sainte-Anne", 14.44, -60.88, "Martinique", here = true)
  private val fortDeFrance = Place("Fort-de-France", 14.6, -61.07, "Martinique", here = true)
  private val basseTerre = Place("Basse-Terre", 16.0, -61.73, "Guadeloupe", here = true)
  private val nantes = Place("Nantes", 47.22, -1.55, "Pays de la Loire", here = true)
  private val pontchateau = Place("Pontchâteau", 47.44, -2.09, "Pays de la Loire", here = true)
  private val redon = Place("Redon", 47.65, -2.08, "Bretagne", here = true)

  /** « Ici » at home in Lorient, its offset read: the start of every journey here. */
  private val atHome = Travel().arrive("Bretagne", lorient, null).read(47.75, -3.37, 3600)

  @Test
  fun `the first naming keeps the point, and a move in the same territory is no journey`() {
    assertEquals(Travel(last = Mark("Bretagne", "Lorient", 47.75, -3.37, 3600)), atHome)
    val moved = atHome.arrive("Bretagne", quimper, null)
    assertNull(moved.home)
    assertEquals(TravelCard.NONE, moved.card)
    assertEquals(Mark("Bretagne", "Quimper", 48.0, -4.1), moved.last)
  }

  @Test
  fun `another territory far away begins a journey from the place left, with its clock`() {
    val there = atHome.arrive("Martinique", sainteAnne, null)
    assertEquals(TravelCard.WELCOME, there.card)
    assertEquals("Martinique", there.there)
    assertEquals(Mark("Bretagne", "Lorient", 47.75, -3.37, 3600), there.home)
    assertEquals(Mark("Martinique", "Sainte-Anne", 14.44, -60.88), there.last)
  }

  @Test
  fun `a border crossed near the last point is no journey`() {
    // Redon is in Brittany, Pontchâteau 23 km away in the Pays de la Loire.
    val atRedon = Travel().arrive("Bretagne", redon, null)
    val crossed = atRedon.arrive("Pays de la Loire", pontchateau, null)
    assertNull(crossed.home)
    assertEquals(TravelCard.NONE, crossed.card)
    assertEquals("Pays de la Loire", crossed.last?.territory)
  }

  @Test
  fun `a place the site did not name changes nothing, and its naming at the next opening begins the journey`() {
    val unnamed = atHome.arrive(null, sainteAnne.copy(name = "", region = null), null)
    assertEquals(atHome, unnamed)
    val named = unnamed.arrive("Martinique", sainteAnne, null)
    assertEquals(TravelCard.WELCOME, named.card)
    assertEquals("Lorient", named.home?.name)
  }

  @Test
  fun `moving there keeps the journey and its card, a new territory far from home welcomes again`() {
    val there = atHome.arrive("Martinique", sainteAnne, null)
    assertEquals(there.copy(last = Mark("Martinique", "Fort-de-France", 14.6, -61.07)), there.arrive("Martinique", fortDeFrance, null))
    val belled = there.belledHere()
    val next = belled.arrive("Guadeloupe", basseTerre, Bell.YELLOW)
    assertEquals(TravelCard.WELCOME, next.card)
    assertEquals("Guadeloupe", next.there)
    // The bell was given in Martinique: the way back will say so.
    assertEquals("Martinique", next.belled)
    assertEquals("Lorient", next.home?.name)
  }

  @Test
  fun `back home with the bell given on arriving, the card asks, then the journey is over`() {
    val back = atHome.arrive("Martinique", sainteAnne, null).belledHere().arrive("Bretagne", quimper, Bell.YELLOW)
    assertEquals(TravelCard.BACK, back.card)
    assertEquals("Martinique", back.there)
    assertEquals(Travel(last = Mark("Bretagne", "Quimper", 48.0, -4.1)), back.over())
  }

  @Test
  fun `back home without that bell, the journey ends without a card`() {
    val notBelled = atHome.arrive("Martinique", sainteAnne, null).later()
    assertEquals(Travel(last = Mark("Bretagne", "Quimper", 48.0, -4.1)), notBelled.arrive("Bretagne", quimper, Bell.ORANGE))
    // The bell given on arriving was taken away meanwhile in « Mes lieux ».
    val removed = atHome.arrive("Martinique", sainteAnne, null).belledHere()
    assertEquals(TravelCard.NONE, removed.arrive("Bretagne", quimper, null).card)
    assertNull(removed.arrive("Bretagne", quimper, null).home)
  }

  @Test
  fun `the airport of the way back near home is no welcome, home then asks`() {
    // From a home at Redon, Pontchâteau (23 km, another region) is on the way back; Nantes, 150 km from Lorient, is a journey.
    val trip = Travel().arrive("Bretagne", redon, null).arrive("Martinique", sainteAnne, null).belledHere()
    val airport = trip.arrive("Pays de la Loire", pontchateau, Bell.YELLOW)
    assertEquals(TravelCard.NONE, airport.card)
    assertEquals("Martinique", airport.there)
    assertEquals(TravelCard.BACK, airport.arrive("Bretagne", redon, Bell.YELLOW).card)
    val there = atHome.arrive("Martinique", sainteAnne, Bell.YELLOW).belledHere()
    assertEquals(TravelCard.WELCOME, there.arrive("Pays de la Loire", nantes, Bell.YELLOW).card)
  }

  @Test
  fun `leaving again before answering the way back drops that card`() {
    val back = atHome.arrive("Martinique", sainteAnne, null).belledHere().arrive("Bretagne", lorient, Bell.YELLOW)
    assertEquals(TravelCard.BACK, back.card)
    assertEquals(TravelCard.NONE, back.arrive("Martinique", sainteAnne, Bell.YELLOW).card)
  }

  @Test
  fun `the offset read goes with its own point only, and stays when the same point is named again`() {
    val moved = atHome.arrive("Bretagne", quimper, null)
    assertEquals(moved, moved.read(47.75, -3.37, 3600))
    assertEquals(7200, moved.read(48.0, -4.1, 7200).last?.offsetS)
    assertEquals(3600, atHome.arrive("Bretagne", lorient, null).last?.offsetS)
  }

  @Test
  fun `the answers of the welcome card`() {
    val there = atHome.arrive("Martinique", sainteAnne, null)
    assertEquals(there.copy(card = TravelCard.NONE), there.later())
    assertEquals(there.copy(card = TravelCard.NONE, belled = "Martinique"), there.belledHere())
  }
}
