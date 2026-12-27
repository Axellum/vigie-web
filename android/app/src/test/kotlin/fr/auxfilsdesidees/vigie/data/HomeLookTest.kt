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
  fun `without a setting the Accueil is the card's, both strips in clouds and every block`() {
    val l = HomeLookStore(Memory()).look.value
    assertEquals(StripStyle.Clouds, l.hours)
    assertEquals(StripStyle.Clouds, l.days)
    assertTrue(HomeBlock.entries.all { l.shows(it) })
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
  fun `a block goes and comes back, and the last one stays`() {
    val one = HomeLook(blocks = setOf(HomeBlock.Days))
    assertEquals(one, one.show(HomeBlock.Days, false))
    val two = one.show(HomeBlock.Now, true)
    assertTrue(two.shows(HomeBlock.Now))
    assertFalse(two.show(HomeBlock.Now, false).shows(HomeBlock.Now))
  }
}
