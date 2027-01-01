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
  fun `a unit of the wind chosen in the settings replaces the one touched on the map before`() {
    val kept = mutableMapOf(AppSettingsStore.MAP_WIND_KEY to "kn")
    val kv =
      object : KeyValue {
        override fun read(key: String): String? = kept[key]

        override fun write(key: String, value: String) {
          kept[key] = value
        }
      }
    val store = AppSettingsStore(kv)
    // Another setting leaves the map alone.
    store.set(store.settings.value.copy(temp = TempUnit.F))
    assertEquals("kn", kept[AppSettingsStore.MAP_WIND_KEY])
    store.set(store.settings.value.copy(wind = WindUnit.Mph))
    assertEquals(null, WindUnit.of(kept[AppSettingsStore.MAP_WIND_KEY]))
  }

  @Test
  fun `every choice is read back`() {
    val s =
      AppSettings(
        order = moved(AppPage.entries, 3, 0), hidden = setOf(AppPage.Place), start = AppPage.Sea, icons = IconStyle.Badge,
        tapStrip = Tap.Nothing, tapRain = Tap.Day, idle = Idle.Cycle, idleMinutes = 5, seaTable = true,
        detailsFull = true, iconCertainty = true,
      )
    assertEquals(s, AppSettings.decode(AppSettings.encode(s)))
  }

  @Test
  fun `the certainty of the icons is off until it is asked for`() {
    assertFalse(AppSettings.DEFAULT.iconCertainty)
    assertFalse(AppSettings.decode("""{"icons":"badge"}""").iconCertainty)
    assertFalse("icon_certainty" in AppSettings.encode(AppSettings.DEFAULT))
  }

  @Test
  fun `the Details keep all their blocks at a calm place only once it is asked for`() {
    assertFalse(AppSettings.DEFAULT.detailsFull)
    // what an earlier version wrote names nothing of it
    assertFalse(AppSettings.decode("""{"icons":"badge","tap_rain":"day"}""").detailsFull)
    assertFalse("details_full" in AppSettings.encode(AppSettings.DEFAULT))
    assertTrue(AppSettings.decode(AppSettings.encode(AppSettings(detailsFull = true))).detailsFull)
    assertFalse(AppSettings.decode("""{"details_full":"maybe"}""").detailsFull)
  }

  @Test
  fun `the table of the Mer page is off until asked for, for who comes from an older version too, and stays once chosen`() {
    assertFalse(AppSettings.DEFAULT.seaTable)
    assertFalse(AppSettings.decode("""{"icons":"badge","tap_rain":"day"}""").seaTable)
    assertFalse("sea_table" in AppSettings.encode(AppSettings.DEFAULT))
    assertTrue(AppSettings.decode(AppSettings.encode(AppSettings(seaTable = true))).seaTable)
    assertFalse(AppSettings.decode("""{"sea_table":"maybe"}""").seaTable)
  }

  @Test
  fun `all the outings are shown until one is taken off, which stays off`() {
    assertTrue(Outing.entries.all(AppSettings.DEFAULT::shows))
    assertFalse("outings_off" in AppSettings.encode(AppSettings.DEFAULT))
    val s = AppSettings.DEFAULT.show(Outing.Mountain, false)
    assertEquals(s, AppSettings.decode(AppSettings.encode(s)))
    assertFalse(s.shows(Outing.Mountain))
    assertEquals(AppSettings.DEFAULT, s.show(Outing.Mountain, true))
    assertEquals(setOf(Outing.Trips), AppSettings.decode("""{"outings_off":["trips","later"]}""").outingsOff)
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
  fun `the opening page gives way to the Accueil where the place has it not, so Back leaves the app`() {
    val s = AppSettings(start = AppPage.Place)
    assertEquals(AppPage.Place, s.opening { true })
    assertEquals(AppPage.Home, s.opening { it != AppPage.Place })
    assertEquals(AppPage.Home, AppSettings(start = AppPage.Details).opening { it != AppPage.Details })
  }

  @Test
  fun `the pages go by in the order of the bar, without those hidden or missing`() {
    val s = AppSettings().show(AppPage.Hours, false)
    assertEquals(AppPage.Details, s.next(AppPage.Home) { true })
    assertEquals(AppPage.Sea, s.next(AppPage.Details) { true })
    assertEquals(AppPage.Sea, s.next(AppPage.Home) { it != AppPage.Details })
    assertEquals(AppPage.Home, s.next(AppPage.Place) { true })
    // From a hidden page a notification opened: the first of the bar.
    assertEquals(AppPage.Home, s.next(AppPage.Hours) { true })
  }

  @Test
  fun `the blocks of the Accueil keep their order, one of a later version finds its place`() {
    assertEquals(HomeLook.DEFAULT, HomeLook.decode("""{"hours":"clouds","days":"clouds"}"""))
    val look = HomeLook(order = moved(HomeBlock.entries, HomeBlock.entries.indexOf(HomeBlock.Days), 0), hoursShown = 24, daysShown = 5).show(HomeBlock.Season, false)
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
