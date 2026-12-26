package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.TownReading
import fr.auxfilsdesidees.vigie.data.TownWeather
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The towns' layer of the sea map: on at first, « now » read from the site's summary, the other towns of a view asked in one request, again only when old. */
@OptIn(ExperimentalCoroutinesApi::class)
class TownWeatherModelTest {
  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  // 28/11/2026, 16 h 10 in France: the time of the fixture.
  private var now = 1795878600_000L
  private val asked = mutableListOf<String>()
  private var fails = false
  private var answer: String? = null
  /** The site's summary: none to give, but in the tests that give one; and how many times it was asked. */
  private var summary = """{"usable":false,"reason":"not_ok"}"""
  private var summaries = 0
  private var summaryDown = false

  private val reader =
    SeaMapReader("https://api.test", "https://site.test") { url ->
      if (url == "https://site.test/data/towns-now.json") {
        summaries++
        if (fails || summaryDown) throw java.io.IOException("offline")
        return@SeaMapReader summary
      }
      asked += url
      if (fails) throw java.io.IOException("offline")
      require(url.contains("/data/towns.json")) { "unexpected $url" }
      answer ?: fixture("towns_france.json")
    }

  private val carnac = TownInView("Carnac@47.590,-3.060", "Carnac", 47.59, -3.06, 1_010_150.0)
  private val chamonix = TownInView("Chamonix-Mont-Blanc@45.920,6.870", "Chamonix-Mont-Blanc", 45.92, 6.87, 1_010_100.0)
  private val paris = TownInView("Paris@48.857,2.352", "Paris", 48.857, 2.352, 10.0)
  private val all = "https://site.test/data/towns.json?at=48.85,2.35&at=45.9,6.85&at=47.6,-3.05"

  @Test
  fun `on at first, the towns of the view asked in one request, drawn the most important first`() = runTest {
    val kept = Memory()
    val m = TownWeatherModel(backgroundScope, reader, { now }, kept)
    assertTrue(m.state.value.on)
    m.move(8.0)
    m.towns(listOf(paris, chamonix, carnac))
    runCurrent()
    assertEquals(listOf(all), asked)
    val pills = m.state.value.pills!!
    assertEquals(listOf("Paris", "Chamonix-Mont-Blanc", "Carnac"), pills.map { it.town.name })
    assertEquals(13.2, pills.last().reading!!.temp, 0.0)
    assertEquals(47.2, pills.last().reading!!.wind)

    // The same towns a minute later, or after a move: nothing new.
    now += 60_000
    m.towns(listOf(carnac, paris))
    m.sync()
    runCurrent()
    assertEquals(1, asked.size)
    // A quarter of an hour after the read: asked again.
    now += TownWeather.REFRESH_MS
    m.sync()
    runCurrent()
    assertEquals(2, asked.size)
    assertEquals("https://site.test/data/towns.json?at=47.6,-3.05&at=48.85,2.35", asked.last())

    // Off: no pill, the choice kept for the next opening.
    m.show(false)
    assertNull(m.state.value.pills)
    assertEquals("off", kept.map[TownWeatherModel.KEY])
    assertFalse(TownWeatherModel(backgroundScope, reader, { now }, kept).state.value.on)
  }

  @Test
  fun `far out, no town and nothing asked`() = runTest {
    val m = TownWeatherModel(backgroundScope, reader, { now })
    m.move(2.0)
    m.towns(listOf(paris))
    runCurrent()
    assertTrue(asked.isEmpty())
    assertEquals(emptyList<TownPill>(), m.state.value.pills)
  }

  @Test
  fun `the moment chosen in the bar`() = runTest {
    val m = TownWeatherModel(backgroundScope, reader, { now })
    m.move(8.0)
    m.towns(listOf(carnac))
    runCurrent()
    m.choose(1)
    // In 3 hours: drizzle, 4.7 mm.
    val r = m.state.value.pills!!.single().reading!!
    assertEquals("bruine", r.kind)
    assertTrue(TownWeather.rainShown(r))
    m.choose(42)
    assertEquals(7, m.state.value.moment)
  }

  @Test
  fun `a read that fails is said, and tried again a minute later, a cell left out too`() = runTest {
    fails = true
    val m = TownWeatherModel(backgroundScope, reader, { now })
    m.move(8.0)
    m.towns(listOf(carnac))
    runCurrent()
    assertTrue(m.state.value.failed)
    // Its name alone.
    assertEquals(listOf(TownPill(carnac, null)), m.state.value.pills)
    m.sync()
    runCurrent()
    assertEquals(1, asked.size)
    fails = false
    now += TownWeather.RETRY_MS + 1
    m.sync()
    runCurrent()
    assertFalse(m.state.value.failed)
    assertEquals(1, m.state.value.pills!!.size)

    // The site's share of the day used up: Carnac's cell is not read; it keeps its name alone, asked again a minute later only.
    answer = """{"towns":[],"attribution":null,"paused":true}"""
    val n = TownWeatherModel(backgroundScope, reader, { now })
    n.move(8.0)
    n.towns(listOf(carnac))
    runCurrent()
    assertTrue(n.state.value.paused)
    val before = asked.size
    n.sync()
    runCurrent()
    assertEquals(before, asked.size)
  }

  /** The summary of the site, read [ago] seconds ago: Paris and Carnac, not Chamonix; the fields in another order than the site's. */
  private fun summaryOf(ago: Long = 600) =
    """{"usable":true,"generatedUtc":1,"fields":["timeUtc","lat","lon","weatherCode","tempC","isDay","rain3hMm","gustKmh","windKmh","windDeg"],""" +
      """"towns":[[${now / 1000 - ago},48.85,2.35,3,7.4,true,1.2,50,20,200],[${now / 1000 - ago},47.6,-3.05,0,9,null,null,30,31,null]],"attribution":"x"}"""

  @Test
  fun `now is read from the site's summary, only the towns it does not hold are asked for`() = runTest {
    summary = summaryOf()
    val m = TownWeatherModel(backgroundScope, reader, { now })
    // Asked once the map is close enough, before a town is known.
    m.move(8.0)
    assertEquals(0, summaries)
    runCurrent()
    assertEquals(1, summaries)
    m.towns(listOf(paris, chamonix, carnac))
    runCurrent()
    assertEquals(listOf("https://site.test/data/towns.json?at=45.9,6.85"), asked)
    val (first, _, last) = m.state.value.pills!!.map { it.reading!! }
    assertEquals(TownReading("couvert", 7.4, null, 1.2, 50.0, 200.0, true), first)
    // No rain given: no drop. The mean wind is strong: the gust is written. No day given: at 16 h in November, the sun is up.
    assertEquals(TownReading("soleil", 9.0, null, 0.0, 30.0, null, true), last)
    assertFalse(m.state.value.failed)

    // The same towns again, minutes later: nothing asked; the summary again after five.
    now += 200_000
    m.towns(listOf(carnac, paris))
    runCurrent()
    now += 100_000
    m.sync()
    runCurrent()
    assertEquals(1, asked.size)
    assertEquals(2, summaries)

    // Another moment is a forecast: the cells of the towns on the screen, not of those drawn around it (a quarter of an hour later:
    // the answer of the test held them all).
    now += TownWeather.REFRESH_MS
    m.towns(listOf(paris, carnac, chamonix), onScreen = listOf(paris))
    m.choose(1)
    runCurrent()
    assertEquals("https://site.test/data/towns.json?at=48.85,2.35", asked.last())
    assertEquals(2, asked.size)
  }

  @Test
  fun `the summary is drawn under the sun of the minute, and waited for when it is too old`() = runTest {
    summary = summaryOf()
    val m = TownWeatherModel(backgroundScope, reader, { now })
    m.move(8.0)
    m.towns(listOf(paris, carnac))
    runCurrent()
    val sky = { m.state.value.pills!!.map { it.reading!!.kind to it.reading!!.day } }
    assertEquals(listOf("couvert" to true, "soleil" to true), sky())
    // Two hours later, less a few minutes, the sun is down, whatever the row said when it was read: a moon, no longer a sun.
    now += 6_500_000
    m.sync()
    assertEquals(listOf("couvert" to false, "lune" to false), sky())
    runCurrent()
    // The application comes back hours later: the newer summary has the town, nothing else is asked for.
    now += 4 * 3_600_000
    summary = summaryOf()
    m.sync()
    assertNull(m.state.value.rowOf(paris.cell))
    runCurrent()
    assertEquals(listOf(7.4, 9.0), m.state.value.pills!!.map { it.reading!!.temp })
    assertEquals(emptyList<String>(), asked)
  }

  @Test
  fun `a map that moves shows the names at once and asks for nothing until it rests`() = runTest {
    summary = summaryOf()
    val m = TownWeatherModel(backgroundScope, reader, { now })
    m.move(8.0)
    m.towns(listOf(paris, chamonix), still = false)
    // Their names before anything is read.
    assertEquals(listOf(TownPill(paris, null), TownPill(chamonix, null)), m.state.value.pills)
    runCurrent()
    assertEquals(listOf(7.4, null), m.state.value.pills!!.map { it.reading?.temp })
    assertEquals(emptyList<String>(), asked)
    m.towns(listOf(paris, chamonix), still = true)
    runCurrent()
    assertEquals(1, asked.size)
  }

  @Test
  fun `a summary that is too old, or that cannot be read, leaves the towns to be asked for as before`() = runTest {
    summary = summaryOf(ago = TownWeather.SUMMARY_MAX_S - 60)
    val m = TownWeatherModel(backgroundScope, reader, { now })
    m.move(8.0)
    m.towns(listOf(paris))
    runCurrent()
    assertEquals(7.4, m.state.value.pills!!.single().reading!!.temp, 0.0)
    assertEquals(emptyList<String>(), asked)
    // Two minutes later its row is more than two hours old: not drawn, the cell is asked for.
    now += 120_000
    m.sync()
    assertNull(m.state.value.pills!!.single().reading)
    runCurrent()
    assertEquals(listOf("https://site.test/data/towns.json?at=48.85,2.35"), asked)
    assertTrue(m.state.value.pills!!.single().reading!!.temp != 7.4)

    summaryDown = true
    val n = TownWeatherModel(backgroundScope, reader, { now })
    n.move(8.0)
    n.towns(listOf(paris))
    runCurrent()
    assertEquals(2, asked.size)
    assertFalse(n.state.value.failed)
    assertTrue(n.state.value.pills!!.single().reading != null)
  }

  @Test
  fun `the forecast of the view is read once, a little later, for the next opening`() = runTest {
    summary = summaryOf()
    val m = TownWeatherModel(backgroundScope, reader, { now })
    m.move(8.0)
    m.towns(listOf(paris, carnac))
    advanceTimeBy(4_000)
    assertEquals(emptyList<String>(), asked)
    advanceTimeBy(2_000)
    assertEquals(listOf("https://site.test/data/towns.json?at=48.85,2.35&at=47.6,-3.05"), asked)
    // What is drawn does not change for it.
    assertEquals(listOf(7.4, 9.0), m.state.value.pills!!.map { it.reading!!.temp })
    now += TownWeather.SUMMARY_REFRESH_MS
    m.sync()
    advanceTimeBy(20_000)
    assertEquals(2, summaries)
    assertEquals(1, asked.size)

    // One that fails is not said: nothing drawn needs it.
    val n = TownWeatherModel(backgroundScope, reader, { now })
    n.move(8.0)
    n.towns(listOf(paris))
    runCurrent()
    fails = true
    advanceTimeBy(6_000)
    assertEquals(2, asked.size)
    assertFalse(n.state.value.failed)
  }

  @Test
  fun `not a summary, or one that says it has nothing`() {
    assertEquals(emptyMap<Any, Any>(), TownWeather.summary("""{"usable":false,"reason":"stale"}"""))
    for (text in listOf("[]", "{}", """{"error":"x"}""")) assertTrue(runCatching { TownWeather.summary(text) }.isFailure)
    // A row without a temperature or without its time is left out.
    val rows = TownWeather.summary("""{"usable":true,"fields":["lat","lon","timeUtc","tempC"],"towns":[[48.85,2.35,1,null],[47.6,-3.05,null,3],[45.9,6.85,1795878600,-2]]}""")
    assertEquals(listOf(TownWeather.cellOf(45.9, 6.85)), rows.keys.toList())
  }
}
