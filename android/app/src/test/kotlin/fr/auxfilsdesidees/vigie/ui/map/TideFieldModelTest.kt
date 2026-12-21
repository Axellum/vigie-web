package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.TideField
import fr.auxfilsdesidees.vigie.data.TideFieldStyle
import fr.auxfilsdesidees.vigie.data.TideFieldTest
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

  private var nowMs = 1_700_000_000_000L
  private val asked = mutableListOf<String>()
  private var metaStatus = 200
  private var gridStatus = 200
  private var lastRasterSize: Pair<Int, Int>? = null
  private var renderCalls = 0

  private val reader =
    SeaMapReader(
      baseUrl = "https://api.test",
      siteUrl = "https://site.test",
      fetchBytes = { url ->
        asked += url
        if (gridStatus != 200) throw ApiException(gridStatus)
        TideFieldTest.makeVtid(9, 5)
      },
      fetch = { url ->
        asked += url
        if (metaStatus != 200) throw ApiException(metaStatus)
        TideFieldTest.META_JSON
      },
    )

  private fun model(scope: kotlinx.coroutines.CoroutineScope, kept: KeyValue = Memory()) =
    TideFieldModel(
      scope = scope,
      reader = reader,
      clock = { nowMs },
      kept = kept,
      work = EmptyCoroutineContext,
      createBitmap = { argb, w, h ->
        renderCalls++
        lastRasterSize = w to h
        assertTrue(argb.size == w * h)
        null
      },
    )

  @Test
  fun `off by default, persists toggle and style, switches styles locally with zero extra API calls`() = runTest {
    val kept = Memory()
    val m = model(backgroundScope, kept)
    assertFalse(m.state.value.on)
    assertEquals(TideFieldStyle.Shaded, m.state.value.style)

    m.move(GeoBox(-5.6, 47.2, 2.9, 51.5))
    runCurrent()
    assertTrue(asked.isEmpty())

    m.show(true)
    runCurrent()
    assertEquals("on", kept.map[TideField.ON_KEY])
    assertEquals(2, asked.size)
    assertTrue(asked[0].endsWith("/data/tide-field.json"))
    assertTrue(asked[1].contains("/data/tide-field/grid.bin?bbox=-10%2C40%2C10%2C60&v=abc123def456"))
    assertNotNull(m.state.value.meta)
    assertEquals(listOf(-6.0, 47.0, 3.0, 52.0), m.state.value.gridQuad)
    assertEquals(1, renderCalls)
    assertNotNull(lastRasterSize)

    // Switching styles renders locally with zero network requests.
    asked.clear()
    m.setStyle(TideFieldStyle.Isolines)
    runCurrent()
    assertEquals("isolines", kept.map[TideField.STYLE_KEY])
    assertTrue(asked.isEmpty())
    assertFalse(m.state.value.vectorsGeoJson.contains("ribbon"))
    assertTrue(m.state.value.vectorsGeoJson.contains("contour"))

    m.setStyle(TideFieldStyle.Prisms)
    runCurrent()
    assertEquals("prisms", kept.map[TideField.STYLE_KEY])
    assertTrue(asked.isEmpty())
    assertTrue(m.state.value.prismsGeoJson.contains("top_m"))

    // Reloading reads persisted choice and style.
    val reloaded = model(backgroundScope, kept)
    assertTrue(reloaded.state.value.on)
    assertEquals(TideFieldStyle.Prisms, reloaded.state.value.style)
  }

  @Test
  fun `handles 404 meta cleanly as unavailable without crashing`() = runTest {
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
  fun `enforces LRU cache of 6 slices`() = runTest {
    val m = model(backgroundScope)
    m.show(true)
    runCurrent()
    // World box loaded first (1/6).
    assertEquals(1, m.cachedCount())

    val boxes =
      listOf(
        GeoBox(-10.0, 40.0, 0.0, 50.0),
        GeoBox(0.0, 40.0, 10.0, 50.0),
        GeoBox(10.0, 40.0, 20.0, 50.0),
        GeoBox(20.0, 40.0, 30.0, 50.0),
        GeoBox(30.0, 40.0, 40.0, 50.0),
        GeoBox(40.0, 40.0, 50.0, 50.0),
      )
    boxes.forEach {
      m.move(it)
      runCurrent()
    }
    assertEquals(TideFieldModel.MAX_CACHED_GRIDS, m.cachedCount())
    assertFalse("oldest world box should be evicted", m.hasCached("abc123def456:-180,-66,180,66"))
    assertTrue("newest box should remain cached", m.hasCached("abc123def456:40,40,50,50"))
  }

  @Test
  fun `turn off clears rendered vectors, prisms and quad`() = runTest {
    val m = model(backgroundScope)
    m.show(true)
    runCurrent()
    assertTrue(m.state.value.vectorsGeoJson != TideField.EMPTY_FC)

    m.show(false)
    assertFalse(m.state.value.on)
    assertEquals(TideField.EMPTY_FC, m.state.value.vectorsGeoJson)
    assertEquals(TideField.EMPTY_FC, m.state.value.prismsGeoJson)
    assertTrue(m.state.value.gridQuad.isEmpty())
  }
}
