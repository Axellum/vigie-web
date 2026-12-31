package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The look of the Accueil kept on the phone: the styles of its strips and its blocks. */
class HomeLookTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  @Test
  fun `without a setting the Accueil is the card's, both strips in clouds and its six blocks, under « J'y vais ou pas »`() {
    val l = HomeLookStore(Memory()).look.value
    assertEquals(StripStyle.Clouds, l.hours)
    assertEquals(StripStyle.Clouds, l.days)
    assertEquals(listOf(HomeBlock.Go, HomeBlock.RainHour, HomeBlock.Season, HomeBlock.Hours, HomeBlock.Days, HomeBlock.Now, HomeBlock.SkyBand), l.drawn)
  }

  @Test
  fun `a look is kept and read back`() {
    val kv = Memory()
    val l = HomeLook(hours = StripStyle.Classic, days = StripStyle.Clouds, blocks = setOf(HomeBlock.Days, HomeBlock.Now, HomeBlock.Go))
    HomeLookStore(kv).set(l)
    assertEquals(l, HomeLookStore(kv).look.value)
    assertEquals("""{"hours":"classic","days":"clouds","blocks":["go","days","now"]}""", kv.map.values.single())
  }

  @Test
  fun `yesterday is compared only once asked for, and a look of before stays without it`() {
    assertFalse(HomeLook.DEFAULT.againstYesterday)
    assertFalse(HomeLook.decode("""{"hours":"classic","days":"clouds"}""").againstYesterday)
    val kv = Memory()
    HomeLookStore(kv).set(HomeLook(againstYesterday = true))
    assertTrue(HomeLookStore(kv).look.value.againstYesterday)
    // Off is the default: it is not written.
    HomeLookStore(kv).set(HomeLook())
    assertFalse("against_yesterday" in kv.map.values.single())
  }

  @Test
  fun `no beach is kept from afar until it is asked for, and the choice stays, one beach at a time`() {
    // a look of before the setting: none
    assertEquals(emptySet<String>(), HomeLook.decode("""{"hours":"classic","days":"clouds"}""").farBeaches)
    val kv = Memory()
    HomeLookStore(kv).set(HomeLook().fromAfar("santocha", true).fromAfar("43.4832,-1.5586", true)) // vie-privee-ok
    // the app closed, then opened again, as after an update
    assertEquals(setOf("santocha", "43.4832,-1.5586"), HomeLookStore(kv).look.value.farBeaches) // vie-privee-ok
    // another setting does not touch it, nor a ready made Accueil
    HomeLookStore(kv).let { s ->
      s.set(s.look.value.copy(againstYesterday = true))
      s.start(null, HomeTemplate.Mountain)
    }
    assertEquals(2, HomeLookStore(kv).look.value.farBeaches.size)
    // a followed place that is at a beach takes its choice to its new point
    HomeLookStore(kv).moved(mapOf("43.4832,-1.5586" to "43.4840,-1.5590")) // vie-privee-ok
    assertEquals(setOf("santocha", "43.4840,-1.5590"), HomeLookStore(kv).look.value.farBeaches) // vie-privee-ok
    // one switched off leaves the other
    HomeLookStore(kv).let { s -> s.set(s.look.value.fromAfar("santocha", false)) }
    assertEquals(setOf("43.4840,-1.5590"), HomeLookStore(kv).look.value.farBeaches) // vie-privee-ok
    HomeLookStore(kv).let { s -> s.set(s.look.value.fromAfar("43.4840,-1.5590", false)) } // vie-privee-ok
    // None is the default: it is not written.
    assertFalse(kv.map.values.any { "far_beaches" in it })
  }

  @Test
  fun `a beach no longer followed is not kept from afar when it comes back, and a place that takes its point does not take its choice`() {
    val kv = Memory()
    HomeLookStore(kv).set(HomeLook().fromAfar("santocha", true).fromAfar("a", true).fromAfar("b", true))
    // the star taken away: forgotten at the next start, the others stay
    HomeLookStore(kv).keepFar(listOf("a", "b", "another"))
    assertEquals(setOf("a", "b"), HomeLookStore(kv).look.value.farBeaches)
    // « c », never kept, comes to the point of « a », gone; then two swap theirs, one of them kept
    HomeLookStore(kv).moved(mapOf("c" to "a"))
    assertEquals(setOf("b"), HomeLookStore(kv).look.value.farBeaches)
    HomeLookStore(kv).moved(mapOf("b" to "d", "d" to "b"))
    assertEquals(setOf("d"), HomeLookStore(kv).look.value.farBeaches)
  }

  @Test
  fun `yesterday stays compared whatever the blocks, and is offered as long as a place shows now`() {
    val store = HomeLookStore(Memory())
    store.set(HomeLook(againstYesterday = true))
    store.start(null, HomeTemplate.Mountain)
    store.takeBack(null)
    val bare = HomeLayout(setOf(HomeBlock.Days), HomeBlock.entries)
    store.keepOnlyAt("a")
    store.arrange("a", bare)
    assertTrue(store.look.value.againstYesterday)
    assertTrue(store.look.value.with(store.layouts.value["a"]).weatherOnly.againstYesterday)
    // The place shown has no « Maintenant », the others do; then the other way round; then none.
    assertTrue(store.look.value.showsSomewhere(HomeBlock.Now, mapOf("a" to bare)))
    val none = HomeLook.DEFAULT.with(bare)
    assertTrue(none.showsSomewhere(HomeBlock.Now, mapOf("a" to HomeLook.DEFAULT.layout)))
    assertFalse(none.showsSomewhere(HomeBlock.Now, mapOf("a" to bare)))
    store.share("a")
    assertTrue(store.look.value.againstYesterday)
  }

  @Test
  fun `a value this version does not know, or an unreadable text, falls back to the default`() {
    assertEquals(HomeLook.DEFAULT, HomeLook.decode("not json"))
    assertEquals(HomeLook.DEFAULT, HomeLook.decode(null))
    val l = HomeLook.decode("""{"hours":"aurora","days":"classic","blocks":["moon","hours"],"more":1}""")
    assertEquals(StripStyle.Clouds, l.hours)
    assertEquals(StripStyle.Classic, l.days)
    assertEquals(setOf(HomeBlock.Go, HomeBlock.Hours), l.blocks)
    assertEquals(HomeLook.DEFAULT.blocks, HomeLook.decode("""{"blocks":[]}""").blocks)
  }

  @Test
  fun `an Accueil arranged before the blocks of the sea and the mountain stays as it was`() {
    // As version 1.8 wrote it: the season removed, the days first.
    val l = HomeLook.decode("""{"hours":"classic","days":"sky","blocks":["now","sky_band","rain_hour","hours","days"],"order":["days","now","sky_band","rain_hour","season","hours"]}""")
    assertEquals(listOf(HomeBlock.Go, HomeBlock.Days, HomeBlock.Now, HomeBlock.SkyBand, HomeBlock.RainHour, HomeBlock.Hours), l.drawn)
    assertEquals(HomeBlock.entries.toSet(), l.order.toSet())
    assertEquals(HomeBlock.entries.size, l.order.size)
    // And every block of then, written without an order.
    assertEquals(HomeLook.DEFAULT, HomeLook.decode("""{"hours":"clouds","days":"clouds","blocks":["now","sky_band","rain_hour","season","hours","days"]}"""))
  }

  @Test
  fun `an Accueil arranged before « J'y vais ou pas » receives it on top, in its own order, and one taken off stays off`() {
    // As it was written before that block: for every place, for one of them, and put aside.
    val kv = Memory()
    kv.map["home_look"] = """{"hours":"clouds","days":"clouds","blocks":["now","days","tide"],"order":["days","now","sky_band","rain_hour","season","hours","day_hours","tide"]}"""
    val surf = """{"blocks":["now","surf","tide","swell","day_hours"],"order":["now","sky_band","rain_hour","season","hours","days","surf","tide","swell","day_hours"],"hour_lines":["sky","wind","swell","tide"]}"""
    kv.map["home_look_places"] = """{"a":$surf,"b":{"blocks":["hours","now"],"order":["hours","now"]}}"""
    kv.map["home_look_arranged"] = """{"a#0":{"blocks":["days"],"order":["days"]}}"""
    val store = store(kv)
    assertEquals(listOf(HomeBlock.Go, HomeBlock.Days, HomeBlock.Now, HomeBlock.Tide), store.look.value.drawn)
    // A ready made Accueil of before is still that one.
    assertEquals(HomeTemplate.Surf, HomeTemplate.of(store.at("a")))
    assertEquals(listOf(HomeBlock.Go, HomeBlock.Hours, HomeBlock.Now), store.at("b").drawn)
    assertEquals(setOf(HomeBlock.Go, HomeBlock.Days), store.arranged.value.getValue("a").single().blocks)
    // Taken off, for every place and for one of them: it does not come back, nor does the rest move.
    store.arrange("b", store.at("b").show(HomeBlock.Go, false).layout)
    store.set(store.look.value.show(HomeBlock.Go, false))
    assertEquals(listOf(HomeBlock.Hours, HomeBlock.Now), store(kv).at("b").drawn)
    assertEquals(listOf(HomeBlock.Days, HomeBlock.Now, HomeBlock.Tide), store(kv).look.value.drawn)
    // Also from the first Accueil, whose order is not written.
    store.set(HomeLook().show(HomeBlock.Go, false))
    assertEquals(HomeBlock.START - HomeBlock.Go, store(kv).look.value.drawn)
    // Asked for again, and moved: it stays where it was put.
    store.set(HomeLook().move(0, 2))
    assertEquals(HomeBlock.Go, store(kv).look.value.drawn[2])
  }

  @Test
  fun `a block moves among those shown, and those not shown keep their place`() {
    val l = HomeLook().show(HomeBlock.Season, false).show(HomeBlock.Tide, true)
    assertEquals(listOf(HomeBlock.Go, HomeBlock.RainHour, HomeBlock.Hours, HomeBlock.Days, HomeBlock.Now, HomeBlock.SkyBand, HomeBlock.Tide), l.drawn)
    val up = l.move(6, 2)
    assertEquals(listOf(HomeBlock.Go, HomeBlock.RainHour, HomeBlock.Tide, HomeBlock.Hours, HomeBlock.Days, HomeBlock.Now, HomeBlock.SkyBand), up.drawn)
    assertEquals(l.order.indexOf(HomeBlock.Season), up.order.indexOf(HomeBlock.Season))
    assertEquals(l, up.move(2, 6))
  }

  @Test
  fun `the four ready made show their blocks in their order, and the weather's is the first Accueil`() {
    HomeTemplate.entries.forEach { t ->
      val l = HomeLook(hoursShown = 24).with(t.layout)
      assertEquals(t.blocks, l.drawn)
      assertEquals(t, HomeTemplate.of(l))
      assertEquals(24, l.hoursShown)
    }
    assertEquals(HomeLook.DEFAULT, HomeLook.DEFAULT.with(HomeTemplate.Surf.layout).with(HomeTemplate.Weather.layout))
    assertEquals(null, HomeTemplate.of(HomeLook().move(0, 1)))
  }

  @Test
  fun `an Accueil ready made of before takes the order of now, one arranged by hand keeps its own`() {
    // As version 1.8 wrote them, without the version of the order.
    fun of(blocks: String, order: String) = HomeLook.decode("{\"blocks\":[$blocks],\"order\":[$order]}")
    val rest = "\"sky_band\",\"rain_hour\",\"season\",\"hours\",\"days\""
    val weather = of("\"now\",$rest", "\"now\",$rest,\"day_hours\",\"tide\"")
    assertEquals(HomeLook.DEFAULT.drawn, weather.drawn)
    assertEquals(HomeTemplate.Weather, HomeTemplate.of(weather))
    assertEquals(listOf(HomeBlock.Now, HomeBlock.Go, HomeBlock.Hours), of("\"go\",\"now\",\"hours\"", "\"now\",\"go\",$rest").drawn)
    // Written by this one, the same order is that arranged by hand.
    val byHand = HomeLook().move(5, 1)
    assertEquals(byHand.drawn, HomeLook.decode(HomeLook.encode(byHand)).drawn)
    assertEquals(byHand.layout, HomeLook.decodeLayouts(HomeLook.encodeLayouts(mapOf("a" to byHand.layout))).getValue("a"))
  }

  @Test
  fun `without a picture over the page now comes first, whatever the order under one`() {
    assertEquals(listOf(HomeBlock.Go, HomeBlock.Now, HomeBlock.SkyBand, HomeBlock.RainHour, HomeBlock.Season, HomeBlock.Hours, HomeBlock.Days), HomeLook().uncovered.drawn)
    assertEquals(listOf(HomeBlock.Go, HomeBlock.Now, HomeBlock.Surf, HomeBlock.Tide, HomeBlock.Swell, HomeBlock.DayHours), HomeLook().with(HomeTemplate.Surf.layout).uncovered.drawn)
    // Arranged by hand: the rest stays where it was put.
    assertEquals(listOf(HomeBlock.Go, HomeBlock.Now, HomeBlock.Hours, HomeBlock.RainHour, HomeBlock.Season, HomeBlock.Days, HomeBlock.SkyBand), HomeLook().move(3, 1).uncovered.drawn)
    assertEquals(listOf(HomeBlock.Now, HomeBlock.Days, HomeBlock.Go, HomeBlock.RainHour, HomeBlock.Season, HomeBlock.Hours, HomeBlock.SkyBand), HomeLook().move(4, 0).uncovered.drawn)
    assertEquals(HomeLook().layout.blocks, HomeLook().uncovered.blocks)
    // A block added stands under now, which nobody moved.
    val added = HomeLook().move(3, 1).show(HomeBlock.Tide, true)
    assertEquals(listOf(HomeBlock.Now, HomeBlock.SkyBand, HomeBlock.Tide), added.drawn.takeLast(3))
    assertEquals(listOf(HomeBlock.Go, HomeBlock.Now, HomeBlock.Hours), added.uncovered.drawn.take(3))
    // Now itself was put somewhere by hand: it stays there.
    val byHand = HomeLook().move(5, 2)
    assertEquals(HomeBlock.Now, byHand.drawn[2])
    assertEquals(byHand, byHand.uncovered)
    val before = HomeLook.decode("{\"blocks\":[\"hours\",\"days\",\"now\",\"go\"],\"order\":[\"hours\",\"days\",\"now\",\"go\"]}")
    assertEquals(listOf(HomeBlock.Hours, HomeBlock.Days, HomeBlock.Now, HomeBlock.Go), before.uncovered.drawn)
  }

  @Test
  fun `the sheet of a town on the map has now first, whatever blocks the Accueil has`() {
    val first = listOf(HomeBlock.Go, HomeBlock.Now, HomeBlock.SkyBand)
    for (look in listOf(HomeLook(), HomeLook().show(HomeBlock.Tide, true)) + HomeTemplate.entries.map { HomeLook().with(it.layout) }) {
      // The board without the blocks of the sea and of the mountain keeps to the weather once more.
      assertEquals(first, look.weatherOnly.uncovered.weatherOnly.drawn.take(3))
    }
  }

  @Test
  fun `a place can have its own blocks, the others keep those of all`() {
    val kv = Memory()
    val store = HomeLookStore(kv)
    val arranged = HomeLook().with(HomeTemplate.Beach.layout).move(3, 1)
    store.keepOnlyAt("a")
    store.arrange("a", arranged.layout)
    store.keepOnlyAt("b")
    store.arrange("b", HomeTemplate.Mountain.layout)
    val back = HomeLookStore(kv)
    assertEquals(HomeLook.DEFAULT, back.look.value)
    assertEquals(arranged.drawn, back.look.value.with(back.layouts.value["a"]).drawn)
    assertEquals(HomeTemplate.Mountain.blocks, back.look.value.with(back.layouts.value["b"]).drawn)
    assertEquals(HomeLook.DEFAULT, back.look.value.with(back.layouts.value["c"]))
    // The drawing of the hours is every place's.
    back.set(HomeLook(hours = StripStyle.Classic))
    assertEquals(StripStyle.Classic, back.look.value.with(back.layouts.value["a"]).hours)
    back.share("a")
    assertEquals(setOf("b"), HomeLookStore(kv).layouts.value.keys)
  }

  private var clock = 1_000_000L

  private fun store(kv: KeyValue) = HomeLookStore(kv) { clock }

  private fun HomeLookStore.at(place: String) = look.value.with(layouts.value[place])

  @Test
  fun `blocks kept for one place alone give the others back theirs, whatever closed the page meanwhile`() {
    val kv = Memory()
    val mine = HomeLook().move(0, 2)
    store(kv).arrange("a", mine.layout)
    clock += HomeLookStore.SPELL_MS
    // « Surf » chosen first, for every place; a beach is followed on another page, the phone is turned; then for this place alone.
    store(kv).start("a", HomeTemplate.Surf)
    assertEquals(HomeTemplate.Surf, HomeTemplate.of(store(kv).at("b")))
    clock += 5 * 60_000L
    store(kv).keepOnlyAt("a")
    assertEquals(HomeTemplate.Surf, HomeTemplate.of(store(kv).at("a")))
    assertEquals(mine.drawn, store(kv).at("b").drawn)
  }

  @Test
  fun `a change of before, or made from another place, was meant for every place`() {
    val kv = Memory()
    store(kv).start("a", HomeTemplate.Surf)
    store(kv).keepOnlyAt("b")
    assertEquals(HomeTemplate.Surf, HomeTemplate.of(store(kv).at("c")))
    clock += HomeLookStore.SPELL_MS
    store(kv).keepOnlyAt("a")
    assertEquals(HomeTemplate.Surf, HomeTemplate.of(store(kv).at("c")))
    assertEquals(setOf("a", "b"), store(kv).layouts.value.keys)
  }

  @Test
  fun `the switch turned off then on gives a place its blocks back, and the others theirs`() {
    val kv = Memory()
    store(kv).keepOnlyAt("a")
    store(kv).start("a", HomeTemplate.Beach)
    store(kv).share("a")
    assertEquals(HomeTemplate.Weather, HomeTemplate.of(store(kv).at("a")))
    store(kv).keepOnlyAt("a")
    assertEquals(HomeTemplate.Beach, HomeTemplate.of(store(kv).at("a")))
    // Something else chosen while it is off: that is what it shows, and keeps.
    store(kv).share("a")
    store(kv).start("a", HomeTemplate.Mountain)
    store(kv).keepOnlyAt("a")
    assertEquals(HomeTemplate.Mountain, HomeTemplate.of(store(kv).at("a")))
    assertEquals(HomeTemplate.Weather, HomeTemplate.of(store(kv).at("b")))
  }

  @Test
  fun `the blocks one had arranged come back after a ready made Accueil, even another day`() {
    val kv = Memory()
    val mine = HomeLook().show(HomeBlock.Tide, true)
    store(kv).arrange("a", mine.layout)
    store(kv).start("a", HomeTemplate.Surf)
    store(kv).start("a", HomeTemplate.Weather)
    clock += 24 * 3_600_000L
    assertTrue(mine.layout.sameAs(store(kv).back("a")!!))
    store(kv).takeBack("a")
    assertEquals(mine.drawn, store(kv).at("b").drawn)
    assertEquals(null, store(kv).back("a"))
  }

  @Test
  fun `a ready made Accueil touched up does not cover the blocks one had before, and both can be had back`() {
    val kv = Memory()
    val mine = HomeLook().show(HomeBlock.Tide, true)
    store(kv).arrange("a", mine.layout)
    store(kv).start("a", HomeTemplate.Surf)
    val touched = store(kv).at("a").show(HomeBlock.Swell, false)
    store(kv).arrange("a", touched.layout)
    // Still offered beside the start touched up.
    assertTrue(mine.layout.sameAs(store(kv).back("a")!!))
    store(kv).start("a", HomeTemplate.Beach)
    store(kv).takeBack("a")
    assertEquals(touched.drawn, store(kv).at("a").drawn)
    store(kv).takeBack("a")
    assertEquals(mine.drawn, store(kv).at("a").drawn)
    store(kv).takeBack("a")
    assertEquals(touched.drawn, store(kv).at("a").drawn)
    // The oldest goes once there are too many.
    repeat(HomeLookStore.ASIDE + 2) {
      store(kv).arrange("a", HomeLook().move(0, 1 + it % 5).show(HomeBlock.entries[7 + it], true).layout)
      store(kv).start("a", HomeTemplate.Weather)
    }
    assertEquals(HomeLookStore.ASIDE, store(kv).arranged.value.getValue(HomeLookStore.ALL).size)
  }

  @Test
  fun `blocks a place had for itself come back after another choice made while it shared those of all`() {
    val kv = Memory()
    val mine = HomeLook().move(0, 3)
    store(kv).keepOnlyAt("a")
    store(kv).arrange("a", mine.layout)
    store(kv).share("a")
    store(kv).start("a", HomeTemplate.Mountain)
    clock += HomeLookStore.SPELL_MS
    store(kv).keepOnlyAt("a")
    store(kv).takeBack("a")
    assertEquals(mine.drawn, store(kv).at("a").drawn)
  }

  @Test
  fun `the switch turned on by mistake, or on purpose, leaves the blocks arranged for every place within reach`() {
    val kv = Memory()
    val mine = HomeLook().move(0, 3)
    store(kv).arrange("a", mine.layout)
    store(kv).keepOnlyAt("a")
    // The other places are as before, with a way back to what they just had.
    assertEquals(HomeTemplate.Weather, HomeTemplate.of(store(kv).at("b")))
    assertTrue(mine.layout.sameAs(store(kv).back("b")!!))
    store(kv).share("a")
    assertTrue(mine.layout.sameAs(store(kv).back("a")!!))
    store(kv).takeBack("a")
    assertEquals(listOf(mine.drawn, mine.drawn), listOf("a", "b").map { store(kv).at(it).drawn })
  }

  @Test
  fun `a place that comes to the point of one gone does not take its blocks`() {
    val kv = Memory()
    store(kv).keepOnlyAt("b")
    store(kv).start("b", HomeTemplate.Surf)
    store(kv).moved(mapOf("a" to "b"))
    assertEquals(HomeTemplate.Weather, HomeTemplate.of(store(kv).at("b")))
  }

  @Test
  fun `the blocks of a place follow it to its new point, two that swap theirs included`() {
    val kv = Memory()
    store(kv).keepOnlyAt("a")
    store(kv).arrange("a", HomeLook().move(0, 1).layout)
    store(kv).start("a", HomeTemplate.Surf)
    store(kv).keepOnlyAt("b")
    store(kv).start("b", HomeTemplate.Mountain)
    store(kv).moved(mapOf("a" to "b", "b" to "a"))
    assertEquals(listOf(HomeTemplate.Mountain, HomeTemplate.Surf), listOf("a", "b").map { HomeTemplate.of(store(kv).at(it)) })
    store(kv).moved(mapOf("b" to "c"))
    store(kv).takeBack("c")
    assertEquals(HomeLook().move(0, 1).drawn, store(kv).at("c").drawn)
    assertEquals(setOf("a", "c"), store(kv).layouts.value.keys)
  }

  @Test
  fun `the blocks of a place no longer followed are forgotten, not those of « Ici »`() {
    val kv = Memory()
    listOf("44.0,1.0", "45.0,6.0", FollowedPlace.HERE_KEY).forEach {
      store(kv).keepOnlyAt(it)
      store(kv).arrange(it, HomeLook().move(0, 1).layout)
      store(kv).start(it, HomeTemplate.Mountain)
    }
    store(kv).keepOnly(listOf("45.0,6.0"))
    assertEquals(setOf("45.0,6.0", FollowedPlace.HERE_KEY), store(kv).layouts.value.keys)
    assertEquals(setOf("45.0,6.0", FollowedPlace.HERE_KEY), store(kv).arranged.value.keys)
  }

  @Test
  fun `two small tiles that follow each other share a line, a third has its own`() {
    assertEquals(HomeBlock.START.map { listOf(it) }, HomeLook.rows(HomeBlock.START))
    assertEquals(
      listOf(listOf(HomeBlock.Go), listOf(HomeBlock.Freezing, HomeBlock.Avalanches), listOf(HomeBlock.Now), listOf(HomeBlock.FreshSnow), listOf(HomeBlock.DayHours)),
      HomeLook.rows(HomeTemplate.Mountain.blocks - HomeBlock.DayHours + HomeBlock.FreshSnow + HomeBlock.DayHours),
    )
    assertEquals(
      listOf(listOf(HomeBlock.Tide), listOf(HomeBlock.Now), listOf(HomeBlock.Surf)),
      HomeLook.rows(listOf(HomeBlock.Tide, HomeBlock.Now, HomeBlock.Surf)),
    )
  }

  @Test
  fun `the blocks of a place this version cannot read give way to those of all`() {
    assertEquals(emptyMap<String, HomeLayout>(), HomeLook.decodeLayouts("not json"))
    val l = HomeLook.decodeLayouts("""{"a":{"blocks":["moon"],"order":["moon"]},"b":3,"c":{"blocks":["tide","moon"],"order":["tide"]}}""")
    assertEquals(setOf("c"), l.keys)
    assertEquals(listOf(HomeBlock.Go, HomeBlock.Tide), HomeLook().with(l["c"]).drawn)
  }

  @Test
  fun `the lines of the hours are those of the Heures page until some are picked, in their order`() {
    assertEquals(listOf(HourLine.Sky, HourLine.Temperature, HourLine.Rain, HourLine.Wind), HomeLook.DEFAULT.lines)
    val l = HomeLook().show(HourLine.Rain, false).show(HourLine.Tide, true)
    assertEquals(listOf(HourLine.Sky, HourLine.Temperature, HourLine.Wind, HourLine.Tide), l.lines)
    val kv = Memory()
    HomeLookStore(kv).set(l)
    assertEquals(l, HomeLookStore(kv).look.value)
    // One stays, whatever is taken off.
    val one = HomeLook(lines = listOf(HourLine.Swell))
    assertEquals(one, one.show(HourLine.Swell, false))
    // Lines of a later version are left out; none left, the first ones.
    assertEquals(listOf(HourLine.Wind, HourLine.Sky), HomeLook.decode("""{"hour_lines":["wind","snow","sky","wind"]}""").lines)
    assertEquals(HourLine.START, HomeLook.decode("""{"hour_lines":["snow"]}""").lines)
  }

  @Test
  fun `a place keeps its own lines, and a start brings its own`() {
    val kv = Memory()
    val mine = HomeLook().with(HomeTemplate.Surf.layout).show(HourLine.Temperature, true)
    store(kv).keepOnlyAt("a")
    store(kv).arrange("a", mine.layout)
    val back = HomeLookStore(kv)
    assertEquals(mine.lines, back.look.value.with(back.layouts.value["a"]).lines)
    assertEquals(HourLine.START, back.look.value.lines)
    // Other lines than those of the start: it is no longer that start, unless the block that has them is not shown.
    assertEquals(null, HomeTemplate.of(mine))
    assertEquals(HomeTemplate.Weather, HomeTemplate.of(HomeLook().show(HourLine.Tide, true)))
  }

  @Test
  fun `the sea and the mountain are read for a line as for a block, and only when the lines are shown`() {
    val l = HomeLook().show(HomeBlock.DayHours, true).show(HourLine.Tide, true)
    assertEquals(setOf(BlockFamily.Weather, BlockFamily.Sea), l.families)
    assertEquals(setOf(BlockFamily.Weather), l.show(HomeBlock.DayHours, false).families)
  }

  @Test
  fun `a block goes and comes back, and the last one stays`() {
    val one = HomeLook(blocks = setOf(HomeBlock.Days))
    assertEquals(one, one.show(HomeBlock.Days, false))
    val two = one.show(HomeBlock.Now, true)
    assertTrue(two.shows(HomeBlock.Now))
    assertFalse(two.show(HomeBlock.Now, false).shows(HomeBlock.Now))
    // « J'y vais ou pas ? » alone would often draw nothing: the last of the others stays too.
    val go = one.show(HomeBlock.Go, true)
    assertTrue(go.last(HomeBlock.Days))
    assertEquals(go, go.show(HomeBlock.Days, false))
    assertEquals(one, go.show(HomeBlock.Go, false))
  }
}
