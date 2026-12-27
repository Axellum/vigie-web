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
  fun `without a setting the Accueil is the card's, both strips in clouds and its six blocks`() {
    val l = HomeLookStore(Memory()).look.value
    assertEquals(StripStyle.Clouds, l.hours)
    assertEquals(StripStyle.Clouds, l.days)
    assertEquals(listOf(HomeBlock.Now, HomeBlock.SkyBand, HomeBlock.RainHour, HomeBlock.Season, HomeBlock.Hours, HomeBlock.Days), l.drawn)
  }

  @Test
  fun `a look is kept and read back`() {
    val kv = Memory()
    val l = HomeLook(hours = StripStyle.Classic, days = StripStyle.Clouds, blocks = setOf(HomeBlock.Days, HomeBlock.Now))
    HomeLookStore(kv).set(l)
    assertEquals(l, HomeLookStore(kv).look.value)
    assertEquals("""{"hours":"classic","days":"clouds","blocks":["now","days"]}""", kv.map.values.single())
  }

  @Test
  fun `a value this version does not know, or an unreadable text, falls back to the default`() {
    assertEquals(HomeLook.DEFAULT, HomeLook.decode("not json"))
    assertEquals(HomeLook.DEFAULT, HomeLook.decode(null))
    val l = HomeLook.decode("""{"hours":"aurora","days":"classic","blocks":["moon","hours"],"more":1}""")
    assertEquals(StripStyle.Clouds, l.hours)
    assertEquals(StripStyle.Classic, l.days)
    assertEquals(setOf(HomeBlock.Hours), l.blocks)
    assertEquals(HomeLook.DEFAULT.blocks, HomeLook.decode("""{"blocks":[]}""").blocks)
  }

  @Test
  fun `an Accueil arranged before the blocks of the sea and the mountain stays as it was`() {
    // As version 1.8 wrote it: the season removed, the days first.
    val l = HomeLook.decode("""{"hours":"classic","days":"sky","blocks":["now","sky_band","rain_hour","hours","days"],"order":["days","now","sky_band","rain_hour","season","hours"]}""")
    assertEquals(listOf(HomeBlock.Days, HomeBlock.Now, HomeBlock.SkyBand, HomeBlock.RainHour, HomeBlock.Hours), l.drawn)
    assertEquals(HomeBlock.entries.toSet(), l.order.toSet())
    assertEquals(HomeBlock.entries.size, l.order.size)
    // And every block of then, written without an order.
    assertEquals(HomeLook.DEFAULT, HomeLook.decode("""{"hours":"clouds","days":"clouds","blocks":["now","sky_band","rain_hour","season","hours","days"]}"""))
  }

  @Test
  fun `a block moves among those shown, and those not shown keep their place`() {
    val l = HomeLook().show(HomeBlock.Season, false).show(HomeBlock.Tide, true)
    assertEquals(listOf(HomeBlock.Now, HomeBlock.SkyBand, HomeBlock.RainHour, HomeBlock.Hours, HomeBlock.Days, HomeBlock.Tide), l.drawn)
    val up = l.move(5, 1)
    assertEquals(listOf(HomeBlock.Now, HomeBlock.Tide, HomeBlock.SkyBand, HomeBlock.RainHour, HomeBlock.Hours, HomeBlock.Days), up.drawn)
    assertEquals(l.order.indexOf(HomeBlock.Season), up.order.indexOf(HomeBlock.Season))
    assertEquals(l, up.move(1, 5))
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
  fun `a place can have its own blocks, the others keep those of all`() {
    val kv = Memory()
    val store = HomeLookStore(kv)
    val arranged = HomeLook().with(HomeTemplate.Beach.layout).move(3, 1)
    store.setLayout("a", arranged.layout)
    store.setLayout("b", HomeTemplate.Mountain.layout)
    val back = HomeLookStore(kv)
    assertEquals(HomeLook.DEFAULT, back.look.value)
    assertEquals(arranged.drawn, back.look.value.with(back.layouts.value["a"]).drawn)
    assertEquals(HomeTemplate.Mountain.blocks, back.look.value.with(back.layouts.value["b"]).drawn)
    assertEquals(HomeLook.DEFAULT, back.look.value.with(back.layouts.value["c"]))
    // The drawing of the hours is every place's.
    back.set(HomeLook(hours = StripStyle.Classic))
    assertEquals(StripStyle.Classic, back.look.value.with(back.layouts.value["a"]).hours)
    back.setLayout("a", null)
    assertEquals(setOf("b"), HomeLookStore(kv).layouts.value.keys)
  }

  @Test
  fun `blocks kept for one place alone give the others back theirs`() {
    val kv = Memory()
    val store = HomeLookStore(kv)
    val others = store.look.value.layout
    // « Surf » chosen first, for every place, then kept for this one alone.
    store.set(store.look.value.with(HomeTemplate.Surf.layout))
    store.keepOnlyAt("a", others)
    val back = HomeLookStore(kv)
    assertEquals(HomeTemplate.Weather, HomeTemplate.of(back.look.value))
    assertEquals(HomeTemplate.Surf, HomeTemplate.of(back.look.value.with(back.layouts.value["a"])))
  }

  @Test
  fun `two small tiles that follow each other share a line, a third has its own`() {
    assertEquals(HomeBlock.START.map { listOf(it) }, HomeLook.rows(HomeBlock.START))
    assertEquals(
      listOf(listOf(HomeBlock.Now), listOf(HomeBlock.Freezing, HomeBlock.Avalanches), listOf(HomeBlock.FreshSnow), listOf(HomeBlock.DayHours)),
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
    assertEquals(listOf(HomeBlock.Tide), HomeLook().with(l["c"]).drawn)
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
    HomeLookStore(kv).setLayout("a", mine.layout)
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
  }
}
