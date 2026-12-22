package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The settings of the app: the app of before without a choice, and every choice read back. */
class AppSettingsTest {
  @Test
  fun `nothing kept is the app of before, and nothing chosen writes nothing`() {
    val s = AppSettings.decode(null)
    assertEquals(AppPage.entries, s.bar(null) { true })
    assertEquals(AppPage.Home, s.start)
    assertEquals(IconStyle.Meridien, s.icons)
    assertEquals(Tap.Day, s.tapStrip)
    assertEquals(Tap.Details, s.tapRain)
    assertEquals(Idle.Stay, s.idle)
    assertEquals("{}", AppSettings.encode(s))
    assertEquals(s, AppSettings.decode("not json"))
  }

  @Test
  fun `every choice is read back`() {
    val s =
      AppSettings(
        order = moved(AppPage.entries, 3, 0), hidden = setOf(AppPage.Place), start = AppPage.Sea, icons = IconStyle.Badge,
        tapStrip = Tap.Nothing, tapRain = Tap.Day, idle = Idle.Cycle, idleMinutes = 5,
      )
    assertEquals(s, AppSettings.decode(AppSettings.encode(s)))
  }

  @Test
  fun `a value unknown here falls back, a page not named comes last`() {
    val s = AppSettings.decode("""{"order":["sea","moon","sea"],"icons":"gold","idle_minutes":3,"hidden":["home","details"],"start":"details"}""")
    assertEquals(listOf(AppPage.Sea, AppPage.Home, AppPage.Details, AppPage.Hours, AppPage.Place), s.order)
    assertEquals(setOf(AppPage.Details), s.hidden)
    assertEquals(AppPage.Home, s.start)
    assertEquals(IconStyle.Meridien, s.icons)
    assertEquals(1, s.idleMinutes)
  }

  @Test
  fun `the Accueil stays, the opening page taken out gives way to it, a page an alert opens is in the bar`() {
    val s = AppSettings(start = AppPage.Sea)
    assertEquals(s, s.show(AppPage.Home, false))
    val without = s.show(AppPage.Sea, false)
    assertEquals(AppPage.Home, without.start)
    assertFalse(AppPage.Sea in without.bar(AppPage.Home) { true })
    assertTrue(AppPage.Sea in without.bar(AppPage.Sea) { true })
    assertFalse(AppPage.Place in s.bar(AppPage.Place) { it != AppPage.Place })
  }

  @Test
  fun `the blocks of the Accueil keep their order, one of a later version finds its place`() {
    assertEquals(HomeLook.DEFAULT, HomeLook.decode("""{"hours":"clouds","days":"clouds"}"""))
    val look = HomeLook(order = moved(HomeBlock.entries, 5, 0), hoursShown = 24, daysShown = 5).show(HomeBlock.Season, false)
    assertEquals(look, HomeLook.decode(HomeLook.encode(look)))
    assertEquals(HomeBlock.Days, look.drawn.first())
    assertFalse(HomeBlock.Season in look.drawn)
    assertEquals(HomeBlock.entries, HomeLook.wholeOrder(HomeBlock.entries - HomeBlock.Season))
    assertEquals(72, HomeLook.decode("""{"hours_shown":999}""").hoursShown)
  }

  @Test
  fun `a place moved keeps the one shown, the first spot is the one drawn`() {
    fun place(n: String, lat: Double) = FollowedPlace(Place(n, lat, 1.0), listOf("a", "b", "c"))
    val c = Choices(listOf(place("A", 41.0), place("B", 42.0), place("C", 43.0)), 0)
    val next = c.move(0, 2)
    assertEquals(listOf("B", "C", "A"), next.places.map { it.place.name })
    assertEquals("A", next.currentPlace?.place?.name)
    assertEquals(c, c.move(0, 7))
    assertEquals(listOf("c", "a", "b"), c.moveSpot(1, 2, 0).places[1].spots)
  }
}
