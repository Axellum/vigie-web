package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.TownReading
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random
import kotlin.system.measureNanoTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which towns have a pill, and that it hangs on the zoom alone: the rule of the Home Assistant card (`townZooms`). */
class TownPoolTest {
  private fun town(name: String, lat: Double, lon: Double, order: Double = 1_010_000.0, from: Double = 3.0) = TownPicker.Candidate(name, name, lat, lon, order, from)

  /** Three hundred towns over the south of France, at places drawn at random (always the same). */
  private val many =
    Random(7).let { r -> List(300) { i -> town("Town $i", 43.0 + r.nextDouble() * 2, -1.0 + r.nextDouble() * 4, 1_010_000.0 + i, listOf(3.0, 6.0, 9.0)[i % 3]) } }

  private fun TownPool.rank(at: Pair<Double, Double> = 44.0 to 1.0) = rankedAs(TownPool.rank(known(at.first, at.second, 8.0, W, H)) { TownPicker.roomWidth(null, it.name, it.kind) })

  private fun pool(towns: List<TownPicker.Candidate>, places: List<TownPlace> = emptyList(), at: Pair<Double, Double> = 44.0 to 1.0, zoom: Double = 9.0) =
    TownPool().apply {
      towns.forEach { add(it, 0.0) }
      add(places, at.first, at.second, zoom, W, H)
      rank(at)
    }

  private fun TownPool.rest(lat: Double, lon: Double, zoom: Double) = view(lat, lon, zoom, W, H, still = true, read = true)

  private fun TownPool.move(lat: Double, lon: Double, zoom: Double) = view(lat, lon, zoom, W, H, still = false, read = false)

  private fun TownPool.View.names() = seen.map { it.name }.toSet()

  @Test
  fun `a map that is dragged takes no town away, and brings back the same ones`() {
    val pool = pool(many)
    for (zoom in listOf(6.0, 7.4, 9.0, 10.3)) {
      val first = pool.rest(44.0, 1.0, zoom)
      assertTrue("zoom $zoom: some towns", first.seen.isNotEmpty())
      // A third of the screen to the east, ten steps under the finger.
      val step = 0.03 * W / 512 / 2.0.pow(zoom) * 360
      var before = first
      for (i in 1..10) {
        val now = pool.move(44.0, 1.0 + i * step, zoom)
        // Those drawn that are still on the screen are still drawn, and one that comes on the screen was drawn before it came.
        val lost = before.seen.filter { it !in now.drawn }
        assertEquals("zoom $zoom, step $i", emptyList<TownInView>(), lost.filter { onScreen(it, 44.0, 1.0 + i * step, zoom) })
        assertTrue("zoom $zoom, step $i", before.drawn.containsAll(now.seen))
        before = now
      }
      assertEquals("zoom $zoom", first.seen, pool.rest(44.0, 1.0, zoom).seen)
    }
  }

  @Test
  fun `a town leaves its room to the beaches of the sea, a city and a followed place do not`() {
    val pin = MapPin("a", "Grande plage", "Biarritz", 43.48, -1.56, "good", 0, "1,2 m · 9 s", null)
    val sea = SpotLayout.of(listOf(pin), beside = true) { PillRoom(130f, 38f, 22f) }
    val beach = sea.first { it.place }
    val towns = listOf(town("Bayonne", 43.49, -1.47, from = beach.from - 0.3), town("Dax", 43.71, -1.05, from = 5.0))
    fun zooms(sea: List<SpotPill>, change: (TownPool.Known) -> TownPool.Known = { it }): Map<String, Double> {
      val pool = TownPool().apply { towns.forEach { add(it, 0.0) } }
      return TownPool.rank(pool.known(43.5, -1.5, 8.0, W, H).map(change), sea) { TownPicker.roomWidth(null, it.name, it.kind) }.associate { it.town.name to it.minz }
    }
    val (alone, beside) = zooms(emptyList()) to zooms(sea)
    assertEquals(beach.from - 0.3, alone.getValue("Bayonne"), 0.03)
    assertTrue(beside.getValue("Bayonne") > beach.from + 0.5)
    assertEquals(alone.getValue("Dax"), beside.getValue("Dax"), 1e-6)
    assertEquals(alone, zooms(sea) { it.copy(town = it.town.copy(city = true)) })
    assertEquals(alone, zooms(sea) { it.copy(town = it.town.copy(kept = it.town.name)) })
  }

  private fun onScreen(t: TownInView, lat: Double, lon: Double, zoom: Double): Boolean {
    val s = 2.0.pow(zoom)
    return abs(TownPool.worldX(t.lon) - TownPool.worldX(lon)) * s < W / 2 && abs(TownPool.worldY(t.lat) - TownPool.worldY(lat)) * s < H / 2
  }

  @Test
  fun `a map that comes closer only adds towns, and gives the same ones on its way back`() {
    val pool = pool(many)
    val zooms = generateSequence(5.0) { it + 0.1 }.takeWhile { it < 11 }.toList()
    val there = zooms.map { z -> z to pool.rest(44.0, 1.0, z) }
    for ((a, b) in there.zipWithNext()) {
      val gone = a.second.drawn.filter { it !in b.second.drawn && onScreen(it, 44.0, 1.0, b.first) }
      assertEquals("from zoom ${a.first} to ${b.first}", emptyList<TownInView>(), gone)
    }
    // Another map, which has seen nothing before, has the same towns; so has the way back, but for what stays a little longer.
    for ((zoom, view) in there.asReversed()) {
      assertEquals("zoom $zoom", view.names(), pool(many).rest(44.0, 1.0, zoom).names())
      val back = pool.rest(44.0, 1.0, zoom).names()
      assertTrue("zoom $zoom", back.containsAll(view.names()))
      assertTrue("zoom $zoom", there.first { it.first > zoom + TownPool.STAYS || it.first == zooms.last() }.second.drawn.map { it.name }.containsAll(back - view.names()))
    }
  }

  @Test
  fun `the pictures of two pills never touch, also of those that stay a little longer`() {
    val pool = pool(many)
    var zoom = 11.0
    while (zoom > 5) {
      val drawn = pool.rest(44.0, 1.0, zoom).drawn
      val s = 2.0.pow(zoom)
      for ((i, a) in drawn.withIndex()) for (b in drawn.drop(i + 1)) {
        val dx = abs(TownPool.worldX(a.lon) - TownPool.worldX(b.lon)) * s
        val dy = abs(TownPool.worldY(a.lat) - TownPool.worldY(b.lat)) * s
        val width = (TownPicker.roomWidth(null, a.name) + TownPicker.roomWidth(null, b.name)) / 2 + TownPicker.PILL_EDGE
        assertTrue("zoom $zoom: ${a.name} and ${b.name}, $dx x $dy dp apart", dx >= width - 1e-3 || dy >= TownPicker.PILL_BOX_H - 1e-3)
      }
      zoom -= 0.03
    }
  }

  @Test
  fun `between two towns too close for both, the most important, whatever the order they were read in`() {
    val vannes = town("Vannes", 47.655, -2.76, 1_010_100.0)
    val sene = town("Séné", 47.62, -2.737, 1_020_300.0, from = 9.0)
    for (list in listOf(listOf(vannes, sene), listOf(sene, vannes))) {
      val pool = pool(list, at = 47.64 to -2.75)
      assertEquals(setOf("Vannes"), pool.rest(47.64, -2.75, 9.0).names())
      assertEquals(setOf("Vannes", "Séné"), pool.rest(47.64, -2.75, 11.0).names())
    }
  }

  @Test
  fun `a beach a town hides takes no room from the next beach`() {
    // The map names the village at 11: the first beach, alone until then, waits to be clear of it instead of leaving; the second one is.
    val beaches = listOf(43.0, 43.007).mapIndexed { i, lat -> TownPlace("beach-$i", "Plage $i", lat, -1.4, TownKind.Beach) }
    val pool = pool(listOf(town("Bourg", 42.9935, -1.4, from = 11.0)), beaches, at = 43.0 to -1.4, zoom = 11.0)
    val seen = listOf(10.9, 11.1, 13.0).map { pool.rest(43.0, -1.4, it).names() }
    assertEquals(listOf(setOf("Plage 1"), setOf("Bourg", "Plage 1"), setOf("Bourg", "Plage 0", "Plage 1")), seen)
  }

  @Test
  fun `a beach there once stays as the map comes closer, beside the towns and the pills of the sea`() {
    val random = Random(11)
    val beaches = List(200) { i -> TownPlace("beach-$i", "Plage $i", 43.0 + random.nextDouble() * 2, -1.0 + random.nextDouble() * 4, TownKind.Beach) }
    val sea = SpotLayout.of(List(30) { i -> MapPin("s-$i", "Spot $i", "Lieu $i", 43.0 + i / 15.0, 1.0, "good", 0, "1,2 m · 9 s", null) }) { PillRoom(130f, 38f, 22f) }
    val pool = pool(many, beaches, zoom = 9.0)
    val ranked = TownPool.rank(pool.known(44.0, 1.0, 7.0, 9000f, 9000f), sea) { TownPicker.roomWidth(null, it.name, it.kind) }.filter { it.town.kind == TownKind.Beach }
    var before = emptySet<String>()
    for (step in 90..160) {
      val now = ranked.filter { it.fits(step / 10.0) }.map { it.town.name }.toSet()
      assertEquals("zoom ${step / 10.0}", emptySet<String>(), before - now)
      before = now
    }
    assertTrue("${before.size} beaches", before.size > 20)
  }

  @Test
  fun `a finger that hesitates does not make a town blink, nor does one gesture bring back a town that left`() {
    val pool = pool(listOf(town("Vannes", 47.655, -2.76, 1_010_100.0), town("Séné", 47.62, -2.737, 1_010_300.0)), at = 47.64 to -2.75)
    val at = generateSequence(9.0) { it + 0.01 }.first { "Séné" in pool.rest(47.64, -2.75, it).names() }
    // It stays a tenth of a zoom under the zoom it came in at, then goes.
    for (z in listOf(at - 0.05, at, at - 0.1, at)) assertTrue("zoom $z", "Séné" in pool.move(47.64, -2.75, z).names())
    assertFalse("Séné" in pool.move(47.64, -2.75, at - 0.2).names())
    // The finger comes back a little: not drawn again yet; clearly closer, or once the finger is up: drawn.
    assertFalse("Séné" in pool.move(47.64, -2.75, at + 0.05).names())
    assertTrue("Séné" in pool.move(47.64, -2.75, at + 0.2).names())
    pool.move(47.64, -2.75, at - 0.2)
    assertTrue("Séné" in pool.rest(47.64, -2.75, at + 0.05).names())
  }

  @Test
  fun `a map that goes away does not show a town it would take away at once, and keeps those of tiles not read yet`() {
    val vannes = town("Vannes", 47.655, -2.76, 1_010_100.0)
    val sene = town("Séné", 47.62, -2.737, 1_010_300.0)
    val pool = pool(listOf(vannes, sene), at = 47.64 to -2.75)
    val at = generateSequence(9.0) { it + 0.01 }.first { "Séné" in pool.rest(47.64, -2.75, it).names() }
    val fresh = pool(listOf(vannes, sene), at = 47.64 to -2.75)
    // Séné comes on the screen while the map goes away, with little more than its room: not for so short a time.
    fresh.move(48.9, -2.75, at + 1.2)
    assertEquals(setOf("Vannes"), fresh.move(47.64, -2.75, at + 1).names())
    assertEquals(setOf("Vannes", "Séné"), fresh.rest(47.64, -2.75, at + 1).names())

    // Read in a tile of zoom 9 only: the map at zoom 8.6 may have it in a tile not read yet. Drawn with every tile, it has not.
    val carnac = TownPool().apply {
      add(town("Carnac", 47.584, -3.078, from = 6.0), tile = 9.0)
      rank(47.584 to -3.078)
    }
    assertEquals(setOf("Carnac"), carnac.rest(47.584, -3.078, 9.0).names())
    assertEquals(setOf("Carnac"), carnac.move(47.584, -3.078, 8.6).names())
    assertEquals(emptySet<String>(), carnac.rest(47.584, -3.078, 8.6).names())
  }

  @Test
  fun `a town read in two tiles is one town, named from the widest and placed by the closest`() {
    val pool = TownPool()
    assertTrue(pool.add(town("Carnac", 47.584, -3.078, 1_010_990.0, from = 6.0), tile = 9.0))
    assertFalse(pool.add(town("Carnac", 47.584, -3.078, 1_010_990.0, from = 6.0), tile = 9.0))
    assertTrue(pool.add(town("Carnac", 47.59, -3.06, 1_010_900.0, from = 6.0), tile = 7.0))
    assertTrue(pool.add(town("Carnac", 47.5842, -3.0781, 1_010_990.0, from = 6.0), tile = 11.0)) // vie-privee-ok: a public place
    // Another town of the same name, in another country.
    assertTrue(pool.add(town("Carnac", 45.0, -70.0, from = 6.0), tile = 9.0))
    val carnac = pool.known(47.584, -3.078, 9.0, W, H).filter { it.town.lon > -10 }.single()
    assertEquals(TownInView("Carnac@47.584,-3.078", "Carnac", 47.5842, -3.0781, 1_010_900.0), carnac.town) // vie-privee-ok
    assertEquals(7.0, carnac.from, 0.0)
  }

  @Test
  fun `a town keeps the room of a wet one until its weather is read, so that no neighbour goes then`() {
    val dry = TownReading("soleil", 13.0, null, 0.0, null, null, true)
    assertEquals(TownPicker.pillWidth(dry.copy(rainMm = 4.0), "Vannes"), TownPicker.roomWidth(null, "Vannes"), 0f)
    assertEquals(TownPicker.pillWidth(dry, "Vannes"), TownPicker.roomWidth(dry, "Vannes"), 0f)
    assertTrue(TownPicker.roomWidth(null, "Plage", TownKind.Beach) > TownPicker.roomWidth(null, "Plage"))
  }

  @Test
  fun `the towns of a long trip are not all kept, those of a country's view and those around are`() {
    val pool = TownPool()
    for (i in 0 until 5000) pool.add(town("Far $i", -40.0 + (i % 70), 60.0 + i / 70, from = if (i < 10) 3.0 else 9.0), 0.0)
    pool.add(town("Carnac", 47.584, -3.078, from = 9.0), 0.0)
    val kept = pool.known(47.584, -3.078, 9.0, W, H).map { it.town.name }
    assertEquals(List(10) { "Far $it" }.toSet() + "Carnac", kept.toSet())
    assertEquals(11, pool.size)
  }

  @Test
  fun `at rest, a town a wider tile names too waits for its rank instead of leaving and coming back`() {
    // The map opened at 9.5: even a city was read in a tile of zoom 9 only.
    val pool = TownPool().apply {
      add(town("Toulouse", 43.605, 1.444), tile = 9.0)
      rank(43.6 to 1.44)
    }
    assertEquals(setOf("Toulouse"), pool.rest(43.6, 1.44, 9.5).names())
    pool.move(43.6, 1.44, 8.5)
    // Every tile of zoom 8 is read, not ranked yet: still there, and the rest is not said over.
    pool.add(town("Toulouse", 43.605, 1.444), tile = 8.0)
    val waits = pool.rest(43.6, 1.44, 8.5)
    assertEquals(setOf("Toulouse") to false, waits.names() to waits.whole)
    pool.rank(43.6 to 1.44)
    val then = pool.rest(43.6, 1.44, 8.5)
    assertEquals(setOf("Toulouse") to true, then.names() to then.whole)
    // One read while it was ranked: that rank is of the version before.
    val known = pool.known(43.6, 1.44, 8.5, W, H)
    val version = pool.version
    pool.add(town("Muret", 43.46, 1.33), tile = 8.0)
    pool.rankedAs(TownPool.rank(known) { 60f }, version)
    assertFalse(pool.rest(43.6, 1.44, 8.5).whole)
  }

  @Test
  fun `a map that moves is given the same list until a town leaves or comes near the screen`() {
    val pool = pool(many)
    var last = pool.rest(44.0, 1.0, 9.0).drawn
    var lists = 1
    val step = 0.02 * W / 512 / 2.0.pow(9.0) * 360
    for (i in 1..50) {
      val now = pool.move(44.0, 1.0 + i * step, 9.0)
      assertTrue("step $i", now.drawn.containsAll(now.seen))
      if (now.drawn !== last) lists++
      last = now.drawn
    }
    // A whole screen under the finger, fifty steps.
    assertTrue("$lists lists", lists in 3..12)
  }

  @Test
  fun `a town first read very close has its pill`() {
    val pool = TownPool().apply {
      add(town("Toulouse", 43.605, 1.444), tile = 17.0)
      rank(43.605 to 1.444)
    }
    for (zoom in listOf(18.0, 17.0, 14.5)) assertEquals("zoom $zoom", setOf("Toulouse"), pool.rest(43.605, 1.444, zoom).names())
  }

  @Test
  fun `the weather is also asked for a town whose pill shows by an edge`() {
    val pool = pool(listOf(town("Toulouse", 43.6, 1.444)))
    val dp = 360 / 512.0 / 2.0.pow(9)
    // Its point 20 dp out of the screen, then 60: its pill is 90 dp wide or so.
    assertEquals(setOf("Toulouse"), pool.rest(43.6, 1.444 + (W / 2 + 20) * dp, 9.0).names())
    val out = pool.rest(43.6, 1.444 + (W / 2 + 60) * dp, 9.0)
    assertEquals(emptySet<String>() to 1, out.names() to out.drawn.size)
  }

  @Test
  fun `the whole of the site's list is ranked in a moment`() {
    // As many towns, ski areas and beaches as the site's list, in the same room.
    val pool = TownPool()
    for (i in 0 until 3832) pool.add(town("Town $i", 42.0 + (i % 90) * 0.1, -4.0 + (i / 90) * 0.25, 1_010_000.0 + i % 90, from = if (i % 9 == 0) 6.0 else 9.0), 0.0)
    val places =
      List(251) { i -> TownPlace("s-$i", "Ski $i", 44.5 + (i % 25) * 0.08, 5.5 + (i / 25) * 0.2, TownKind.SkiArea, "s-$i") } +
        List(3624) { i -> TownPlace("b-$i", "Beach $i", 42.5 + (i % 120) * 0.05, -2.0 + (i / 120) * 0.35, TownKind.Beach, "b-$i") }
    pool.add(places, 45.5, 3.0, 9.0, 21_000f, 21_000f)
    val known = pool.known(45.5, 3.0, 9.0, 21_000f, 21_000f)
    assertEquals(3832 + 251 + 3624, known.size)
    // The beaches of the sea in as many places as on the coast of France, some of them beside towns of their name.
    val sea = SpotLayout.of(List(600) { i -> MapPin("p-$i", "Spot $i", "Town ${i % 170 * 20}", 42.02 + (i % 170 * 20 % 90) * 0.1, -4.0 + (i % 170 * 20 / 90) * 0.25, "good", 0, "1,2 m · 9 s", null) }) { PillRoom(130f, 38f, 22f) }
    var ranked = TownPool.rank(known, sea) { TownPicker.roomWidth(null, it.name, it.kind) }
    val ms = measureNanoTime { ranked = TownPool.rank(known, sea) { TownPicker.roomWidth(null, it.name, it.kind) } } / 1e6
    println("BENCH rank of ${known.size} beside ${sea.size} pills of the sea: ${"%.0f".format(ms)} ms, off the main thread")
    pool.rankedAs(ranked)
    val view = measureNanoTime { pool.rest(45.5, 3.0, 8.0) } / 1e6
    println("BENCH view: ${"%.2f".format(view)} ms")
    // Bounds for a machine that does other work: seconds would be a rule that no longer looks at the neighbours alone.
    assertTrue("$ms ms", ms < 3000)
    assertTrue("$view ms", view < 100)
  }

  private companion object {
    /** A phone, dp. */
    const val W = 411f
    const val H = 731f
  }
}
