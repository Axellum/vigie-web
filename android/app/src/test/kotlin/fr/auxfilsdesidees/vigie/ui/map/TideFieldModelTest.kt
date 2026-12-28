package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.TideField
import fr.auxfilsdesidees.vigie.data.TideFieldGrid
import fr.auxfilsdesidees.vigie.data.TideFieldTest
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.TidePortsTest
import fr.auxfilsdesidees.vigie.data.TideView
import java.util.TimeZone
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TideFieldModelTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  /** 14 November 2023, 23:13:20 in Paris: the reference time of the grid. */
  private var nowMs = 1_700_000_000_000L
  private val asked = mutableListOf<String>()
  private var metaStatus = 200
  private var metaJson = TideFieldTest.META_JSON
  private var gridStatus = 200
  private var land = false
  private var portsStatus = 200
  private var portsJson = TidePortsTest.PORTS_JSON

  private val reader =
    SeaMapReader(
      baseUrl = "https://api.test",
      siteUrl = "https://site.test",
      fetchBytes = { url ->
        asked += url
        if (gridStatus != 200) throw ApiException(gridStatus)
        TideFieldTest.makeVtid(9, 5).also { if (land) it.fill(0, 32, 32 + 9 * 5) }
      },
      fetch = { url ->
        asked += url
        val ports = url.endsWith("/data/tide-ports.json")
        val status = if (ports) portsStatus else metaStatus
        if (status != 200) throw ApiException(status)
        if (ports) portsJson else metaJson
      },
    )

  private val paris = TimeZone.getTimeZone("Europe/Paris")
  private val america = GeoBox(-80.0, 30.0, -60.0, 45.0)
  private val channel = GeoBox(-5.6, 47.2, 2.9, 51.5)

  private fun model(scope: CoroutineScope, kept: KeyValue = Memory()) =
    TideFieldModel(scope = scope, reader = reader, clock = { nowMs }, kept = kept, work = EmptyCoroutineContext, zone = { paris })

  private fun world(g: TideFieldGrid) =
    TideFieldGrid(g.version, g.constituents, g.width, g.height, -180.0, -80.0, 180.0, 80.0, g.unitM, g.mask, g.constants)

  private fun asks(part: String) = asked.count { part in it }

  @Test
  fun `off by default, keeps the choice and the view, and changes the view without a request`() = runTest {
    val kept = Memory()
    val m = model(backgroundScope, kept)
    assertFalse(m.state.value.on)
    assertEquals(TideView.Now, m.state.value.view)

    m.move(channel)
    runCurrent()
    assertTrue(asked.isEmpty())

    m.show(true)
    runCurrent()
    assertEquals("on", kept.map[TideField.ON_KEY])
    assertEquals(3, asked.size)
    assertEquals(1, asks("/data/tide-field.json"))
    assertEquals(1, asks("/data/tide-ports.json"))
    assertEquals(1, asks("/data/tide-field/grid.bin?bbox=-10%2C40%2C10%2C60&v=abc123def456"))
    assertNotNull(m.state.value.meta)
    assertTrue(m.state.value.ready)
    assertEquals(9, m.state.value.grid?.width)

    asked.clear()
    m.setView(TideView.Range)
    runCurrent()
    assertEquals("range", kept.map[TideField.VIEW_KEY])
    assertTrue(asked.isEmpty())

    val reloaded = model(backgroundScope, kept)
    assertTrue(reloaded.state.value.on)
    assertEquals(TideView.Range, reloaded.state.value.view)
  }

  @Test
  fun `the boxes keep within the latitudes the grid covers, as its metadata says them`() = runTest {
    // A grid from 80 S to 80 N (FES2022b), where the default is 66.
    metaJson = TideFieldTest.META_JSON.replace("\"latBounds\": [-66, 66]", "\"latBounds\": [-80, 80]")
    val m = model(backgroundScope)
    // A view of the Barents Sea before the metadata arrive: snapped again when they do.
    m.move(GeoBox(15.0, 70.5, 35.0, 77.0))
    m.show(true)
    runCurrent()
    assertEquals(2, asked.size)
    assertTrue(asked[1], asked[1].contains("bbox=10%2C70%2C40%2C80&"))

    // Moved once the metadata are known: snapped within them, not within 66 N (which gave the world).
    asked.clear()
    m.move(GeoBox(-25.0, 66.5, -12.0, 71.0))
    runCurrent()
    assertTrue(asked.single(), asked.single().contains("bbox=-30%2C60%2C-10%2C80&"))

    // The whole world is within the grid's latitudes too.
    asked.clear()
    m.move(null)
    runCurrent()
    assertTrue(asked.single(), asked.single().contains("bbox=-180%2C-80%2C180%2C80&"))
  }

  @Test
  fun `a server without the map of the tides is not a failure`() = runTest {
    metaStatus = 404
    val m = model(backgroundScope)
    m.show(true)
    runCurrent()
    assertTrue(m.state.value.unavailable)
    assertFalse(m.state.value.failed)
    assertFalse(m.state.value.loading)
    assertEquals(1, asked.size)
  }

  @Test
  fun `a grid that fails is asked again a minute later, and the last picture stays meanwhile`() = runTest {
    val m = model(backgroundScope)
    m.move(america)
    m.show(true)
    runCurrent()
    val first = m.state.value.grid
    gridStatus = 503
    m.move(GeoBox(1.0, 1.0, 9.0, 9.0))
    runCurrent()
    assertTrue(m.state.value.failed)
    assertFalse(m.state.value.ready)
    assertEquals(first, m.state.value.grid)
    // The picture kept is of America: here, the sea has no colour, and it is said.
    assertTrue(m.state.value.lost)
    // The world's has a colour everywhere.
    assertFalse(m.state.value.copy(grid = world(first!!)).lost)
    gridStatus = 200
    asked.clear()
    nowMs += 30_000
    m.sync()
    runCurrent()
    assertEquals(0, asks("grid.bin"))
    nowMs += 31_000
    m.sync()
    runCurrent()
    assertEquals(1, asks("grid.bin"))
    assertTrue(m.state.value.ready)
    assertFalse(m.state.value.failed)
    assertFalse(m.state.value.lost)
  }

  @Test
  fun `keeps six grids`() = runTest {
    val m = model(backgroundScope)
    m.show(true)
    m.move(null)
    runCurrent()
    // The world first (1/6).
    assertEquals(1, m.cachedCount())
    for (west in 0..50 step 10) {
      m.move(GeoBox(west - 10.0, 40.0, west.toDouble(), 50.0))
      runCurrent()
    }
    assertEquals(TideFieldModel.MAX_CACHED_GRIDS, m.cachedCount())
    assertFalse("the world, the oldest", m.hasCached("abc123def456:-180,-66,180,66"))
    assertTrue("the last one", m.hasCached("abc123def456:40,40,50,50"))
  }

  @Test
  fun `reads the ports near the coasts of France only, and says them there only`() = runTest {
    val m = model(backgroundScope)
    m.move(america)
    m.show(true)
    runCurrent()
    assertEquals(0, asks("tide-ports"))
    assertNull(m.state.value.portsNear)
    m.move(GeoBox(-5.0, 48.0, -4.0, 49.0))
    runCurrent()
    assertEquals(1, asks("tide-ports"))
    assertEquals(listOf("brest"), m.state.value.inView.map { it.id })
    // Away again: kept, and not said.
    m.move(america)
    runCurrent()
    assertNotNull(m.state.value.ports)
    assertNull(m.state.value.portsNear)
    assertTrue(m.state.value.inView.isEmpty())
  }

  @Test
  fun `asks an answer without all its ports again a minute later, and a whole one ten minutes later`() = runTest {
    val m = model(backgroundScope)
    m.move(channel)
    m.show(true)
    runCurrent()
    assertEquals(1, asks("tide-ports"))
    // Two ports of the seven or so: missing ones.
    portsJson = """{"ports": [${TidePorts.ALL.joinToString { """{"id": "${it.id}", "extremes": [{"t": 1, "kind": "high", "h": 1}]}""" }}]}"""
    nowMs += 61_000
    m.sync()
    runCurrent()
    assertEquals(2, asks("tide-ports"))
    nowMs += 61_000
    m.sync()
    runCurrent()
    assertEquals(2, asks("tide-ports"))
    nowMs += 600_000
    m.sync()
    runCurrent()
    assertEquals(3, asks("tide-ports"))
  }

  @Test
  fun `the last ports stay when the next answer fails`() = runTest {
    val m = model(backgroundScope)
    m.move(channel)
    m.show(true)
    runCurrent()
    portsStatus = 502
    nowMs += 61_000
    m.sync()
    runCurrent()
    assertTrue(m.state.value.portsFailed)
    assertEquals(2, m.state.value.ports?.ports?.size)
    portsStatus = 200
    nowMs += 61_000
    m.sync()
    runCurrent()
    assertFalse(m.state.value.portsFailed)
  }

  @Test
  fun `now moves on with the clock, and an hour that has come is now`() = runTest {
    val m = model(backgroundScope)
    m.show(true)
    runCurrent()
    val start = nowMs / 1000
    assertEquals(start, m.state.value.t)
    nowMs += 60_000
    m.sync()
    assertEquals(start + 60, m.state.value.t)
    // The first stop after now is the next whole hour.
    m.chooseStop(1)
    val hour = (start / 3600 + 1) * 3600
    assertEquals(hour, m.state.value.t)
    nowMs = (hour + 5) * 1000
    m.sync()
    assertNull(m.state.value.chosen)
    assertEquals(hour + 5, m.state.value.t)
  }

  @Test
  fun `the bar of time holds two days of hours`() = runTest {
    val m = model(backgroundScope)
    m.show(true)
    runCurrent()
    val stops = m.state.value.stops
    assertEquals(49, stops.size)
    assertEquals(nowMs / 1000, stops.first())
    assertTrue(stops.drop(1).all { it % 3600 == 0L })
    // The map reaches six days, its constants seven.
    assertEquals(m.state.value.meta!!.referenceUtc + 6 * 86_400, m.state.value.last)
  }

  @Test
  fun `a day past the two days from now starts the bar at its midnight, and now brings it back`() = runTest {
    val m = model(backgroundScope)
    m.show(true)
    runCurrent()
    val nowS = nowMs / 1000
    // Tomorrow is within the bar already.
    m.chooseInstant(nowS / 3600 * 3600 + 24 * 3600)
    assertNull(m.state.value.from)
    assertEquals(nowS / 3600 * 3600 + 24 * 3600, m.state.value.t)
    val far = TidePorts.midnight(nowS, 4, paris) + 13 * 3600
    m.chooseInstant(far)
    assertEquals(far, m.state.value.t)
    assertEquals(TidePorts.midnight(nowS, 4, paris), m.state.value.stops.first())
    assertEquals(13, m.state.value.stop)
    // No hour past the end of the map.
    assertTrue(m.state.value.stops.last() <= m.state.value.last)
    m.chooseNow()
    assertNull(m.state.value.from)
    assertEquals(0, m.state.value.stop)
    assertEquals(nowS, m.state.value.t)
  }

  @Test
  fun `plays the hours one after the other, through a read and a minute that passes, to the end`() = runTest {
    val m = model(backgroundScope)
    m.move(channel)
    m.show(true)
    runCurrent()
    m.togglePlay()
    runCurrent()
    assertTrue(m.state.value.playing)
    assertEquals(1, m.state.value.stop)
    advanceTimeBy(TideFieldModel.HOUR_MS + 1)
    assertEquals(2, m.state.value.stop)
    // The minute of the clock, and the ports asked again meanwhile, stop nothing and skip nothing.
    nowMs += 61_000
    m.sync()
    runCurrent()
    assertTrue(m.state.value.playing)
    assertEquals(2, m.state.value.stop)
    advanceTimeBy(TideFieldModel.HOUR_MS)
    assertEquals(3, m.state.value.stop)
    advanceTimeBy(TideFieldModel.HOUR_MS * 50)
    assertFalse(m.state.value.playing)
    assertEquals(m.state.value.stops.lastIndex, m.state.value.stop)
    // Played again from its end: from its start.
    m.togglePlay()
    runCurrent()
    assertEquals(1, m.state.value.stop)
    m.togglePlay()
    assertFalse(m.state.value.playing)
    advanceTimeBy(TideFieldModel.HOUR_MS * 3)
    assertEquals(1, m.state.value.stop)
  }

  @Test
  fun `the other layers step back, until they are asked back`() = runTest {
    val kept = Memory()
    val m = model(backgroundScope, kept)
    assertFalse(m.state.value.alone)
    // The tides off: a layer turned on, or an activity chosen, says nothing of the tides.
    m.restoreOthers(true)
    m.showOthersForNow()
    assertNull(kept.map[TideField.OTHERS_KEY])
    m.show(true)
    runCurrent()
    assertTrue(m.state.value.alone)
    m.restoreOthers(true)
    assertFalse(m.state.value.alone)
    m.restoreOthers(false)
    assertTrue(m.state.value.alone)
    // Turned off and on again: it is now.
    m.chooseStop(5)
    m.show(false)
    assertFalse(m.state.value.alone)
    assertNull(m.state.value.portsNear)
    m.show(true)
    runCurrent()
    assertTrue(m.state.value.alone)
    assertEquals(0, m.state.value.stop)
  }

  @Test
  fun `inland, the tides have nothing to say and the other layers stay`() = runTest {
    land = true
    val m = model(backgroundScope)
    m.move(GeoBox(1.0, 48.0, 1.4, 48.4))
    m.show(true)
    // Not said before the sea of the place is known, and the others wait for it too.
    assertFalse(m.state.value.inland)
    assertFalse(m.state.value.alone)
    runCurrent()
    assertTrue(m.state.value.inland)
    assertFalse(m.state.value.alone)
    // On the way to another place, whose grid is not read yet: nothing blinks.
    m.move(GeoBox(-3.4, 48.0, -3.0, 48.4))
    assertFalse(m.state.value.ready)
    assertTrue(m.state.value.inland)
    assertFalse(m.state.value.alone)
    runCurrent()
    assertTrue(m.state.value.inland)
    // A grid that cannot be read says nothing of the place, not even that it has no sea.
    gridStatus = 503
    m.move(GeoBox(1.0, 51.0, 1.4, 51.4))
    runCurrent()
    assertTrue(m.state.value.failed)
    assertFalse(m.state.value.inland)
    // Back in the mountains, whose grid is kept, then there again before it is asked again.
    m.move(GeoBox(-3.4, 48.0, -3.0, 48.4))
    assertTrue(m.state.value.inland)
    m.move(GeoBox(1.0, 51.0, 1.4, 51.4))
    assertTrue(m.state.value.failed)
    assertFalse(m.state.value.inland)
    gridStatus = 200
    m.show(false)
    assertFalse(m.state.value.inland)

    land = false
    val coast = model(backgroundScope)
    coast.move(GeoBox(1.0, 48.0, 1.4, 48.4))
    coast.show(true)
    runCurrent()
    assertFalse(coast.state.value.inland)
    assertTrue(coast.state.value.alone)
  }

  @Test
  fun `the tides turned on say nothing of the place they were last seen at`() = runTest {
    land = true
    val m = model(backgroundScope)
    m.move(GeoBox(1.0, 48.0, 1.4, 48.4))
    m.show(true)
    runCurrent()
    assertTrue(m.state.value.inland)
    assertNotNull(m.state.value.coast)
    m.show(false)
    land = false
    m.move(GeoBox(-3.4, 48.0, -3.0, 48.4))
    m.show(true)
    assertFalse(m.state.value.inland)
    assertFalse(m.state.value.alone)
    assertNull(m.state.value.coast)
    runCurrent()
    assertTrue(m.state.value.alone)
    // Off and on again at the same place: at once.
    m.show(false)
    m.show(true)
    assertTrue(m.state.value.alone)
  }

  @Test
  fun `tides that cannot be read hold nothing back, asked again or not`() = runTest {
    metaStatus = 404
    val m = model(backgroundScope)
    m.move(channel)
    m.show(true)
    repeat(3) {
      runCurrent()
      assertTrue(m.state.value.unavailable)
      assertFalse(m.state.value.alone)
      nowMs += TideField.RETRY_MS + 1
      m.sync()
      assertFalse(m.state.value.alone)
    }
  }

  @Test
  fun `the map of the tides kept is drawn when what describes it cannot be read again`() = runTest {
    val m = model(backgroundScope)
    m.move(channel)
    m.show(true)
    runCurrent()
    m.show(false)
    metaStatus = 503
    nowMs += TideField.META_REFRESH_MS + 1
    m.show(true)
    assertTrue(m.state.value.ready)
    runCurrent()
    assertTrue(m.state.value.ready)
    assertTrue(m.state.value.alone)

    // Another place meanwhile: its own grid is read, not the last one's word kept.
    land = true
    nowMs += TideField.RETRY_MS + 1
    m.move(GeoBox(1.0, 48.0, 1.4, 48.4))
    runCurrent()
    assertTrue(m.state.value.inland)
    // No more map of the tides at all: that is said, not that there is no sea.
    metaStatus = 404
    nowMs += TideField.RETRY_MS + 1
    m.sync()
    runCurrent()
    assertTrue(m.state.value.unavailable)
    assertFalse(m.state.value.inland)
  }

  @Test
  fun `the other layers stay where the tides could not be read, and one turned on then is for now`() = runTest {
    land = true
    val kept = Memory()
    val m = model(backgroundScope, kept)
    m.move(GeoBox(1.0, 48.0, 1.4, 48.4))
    m.show(true)
    // The activity changed inland: they still step back at the coast.
    runCurrent()
    m.showOthersForNow()
    assertFalse(m.state.value.restored)
    gridStatus = 503
    m.move(GeoBox(1.0, 51.0, 1.4, 51.4))
    runCurrent()
    assertTrue(m.state.value.lost)
    assertFalse(m.state.value.alone)
    // Asked again a minute later, they do not leave meanwhile.
    nowMs += TideField.RETRY_MS + 1
    m.sync()
    assertFalse(m.state.value.alone)
    runCurrent()
    assertFalse(m.state.value.alone)

    m.layerTurnedOn(trip = false)
    assertTrue(m.state.value.restored)
    assertNull(kept.map[TideField.OTHERS_KEY])

    // Turned on again elsewhere, the failure is not that of this place; a layer turned on before its grid is there is for now too.
    m.show(false)
    gridStatus = 200
    land = false
    m.move(GeoBox(-3.4, 48.0, -3.0, 48.4))
    m.show(true)
    m.move(GeoBox(11.0, 48.0, 11.4, 48.4))
    assertFalse(m.state.value.failed)
    m.layerTurnedOn(trip = false)
    assertTrue(m.state.value.restored)
    assertNull(kept.map[TideField.OTHERS_KEY])
  }

  @Test
  fun `a layer turned on inland changes nothing for the coast, one over a trip nothing for the next tides`() = runTest {
    land = true
    val kept = Memory()
    val m = model(backgroundScope, kept)
    m.move(GeoBox(1.0, 48.0, 1.4, 48.4))
    m.show(true)
    runCurrent()
    m.layerTurnedOn(trip = false)
    assertNull(kept.map[TideField.OTHERS_KEY])
    // The map taken to the coast: they step back there as before.
    land = false
    m.move(GeoBox(-3.4, 48.0, -3.0, 48.4))
    runCurrent()
    assertTrue(m.state.value.alone)

    val coast = model(backgroundScope, kept).also { it.sync() }
    runCurrent()
    coast.layerTurnedOn(trip = true)
    assertNull(kept.map[TideField.OTHERS_KEY])
    coast.layerTurnedOn(trip = false)
    assertEquals("on", kept.map[TideField.OTHERS_KEY])
  }

  @Test
  fun `the other layers asked back stay with the next tides and the next visits, until they are held back`() = runTest {
    val kept = Memory()
    val m = model(backgroundScope, kept)
    m.show(true)
    m.restoreOthers(true)
    assertEquals("on", kept.map[TideField.OTHERS_KEY])
    m.show(false)
    m.show(true)
    runCurrent()
    assertFalse(m.state.value.alone)

    // The app opened again, the tides still on.
    val again = model(backgroundScope, kept).also { it.sync() }
    runCurrent()
    assertTrue(again.state.value.on)
    assertFalse(again.state.value.alone)
    again.restoreOthers(false)
    assertTrue(again.state.value.alone)
    val third = model(backgroundScope, kept).also { it.sync() }
    runCurrent()
    assertTrue(third.state.value.alone)
  }

  @Test
  fun `the other layers shown for now go with these tides, and nothing is kept`() = runTest {
    val kept = Memory()
    val m = model(backgroundScope, kept)
    m.show(true)
    runCurrent()
    m.showOthersForNow()
    assertFalse(m.state.value.alone)
    assertNull(kept.map[TideField.OTHERS_KEY])
    val again = model(backgroundScope, kept).also { it.sync() }
    runCurrent()
    assertTrue(again.state.value.alone)
    m.show(false)
    m.show(true)
    assertTrue(m.state.value.alone)
  }
}
