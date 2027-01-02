package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.scene.RunsMountains
import java.io.File
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The answers of the API for La Clusaz on 2027-01-01, a storm coming. */
class RunGroundTest {
  private val kept = Json.parseToJsonElement(javaClass.getResource("/runs/la-clusaz-ground.json")!!.readText()).jsonObject
  private val snowText = kept.getValue("snow").toString()
  private val flat = PlaceParser.snow(snowText)!!.levels
  private val sides = PlaceParser.sides(snowText)!!
  private val air = NearbyParser.bulletin(kept.getValue("avalanches").toString())!!.air

  private fun utc(hour: Int) = java.time.LocalDateTime.of(2027, 1, 1, hour, 0).toEpochSecond(java.time.ZoneOffset.UTC)

  @Test
  fun readsTheSnowByTheWayASlopeFaces() {
    fun at(z: Double, aspect: Double?, slope: Double) = RunGround.depth(flat, sides, z, aspect, slope)!!
    assertEquals(105.0, at(1800.0, null, 20.0), 0.01)
    assertEquals(105.0, at(1800.0, 180.0, 0.0), 0.01)
    assertEquals(111.0, at(1800.0, 0.0, 20.0), 0.01)
    assertEquals(90.0, at(1800.0, 180.0, 20.0), 0.01)
    assertEquals(67.0, at(1800.0, 180.0, 40.0), 0.01)
    assertEquals(67.0, at(1800.0, 180.0, 60.0), 0.01)
    assertEquals(4.0, at(1200.0, 180.0, 40.0), 0.01)
    // Halfway from one to the other, and the nearest of the eight ways.
    assertEquals(97.5, at(1800.0, 180.0, 10.0), 0.01)
    assertEquals(78.5, at(1800.0, 180.0, 30.0), 0.01)
    assertEquals(111.0, at(1800.0, 350.0, 20.0), 0.01)
  }

  /** An older server, a read still to come: the flat land alone; what is not known is not a bare slope. */
  @Test
  fun doesWithoutTheSlopes() {
    assertNull(PlaceParser.sides("""{"status":"available","model_date":"2026-12-31","levels":[]}"""))
    assertNull(PlaceParser.sides("""{"status":"available","by_aspect":null}"""))
    assertEquals(105.0, RunGround.depth(flat, emptyList(), 1800.0, 180.0, 40.0)!!, 0.01)
    assertNull(RunGround.depth(emptyList(), sides, 1800.0, 180.0, 40.0))
    val hole = listOf(SnowSide(1800, List(8) { null }, List(8) { 0.0 }))
    assertEquals(105.0, RunGround.depth(flat, hole, 1800.0, 180.0, 40.0)!!, 0.01)
  }

  @Test
  fun takesTheWindOfTheBulletinWhereItIsStronger() {
    assertEquals(listOf(2000, 2500), air.first().winds.map { it.elevationM })
    assertEquals(70.0 to true, MassifAir.strongest(air, 2500.0, utc(11), 40.0))
    // Between two times, between two heights.
    assertEquals(80.0, MassifAir.strongest(air, 2000.0, utc(14), 40.0).first, 0.01)
    assertEquals(65.0, MassifAir.strongest(air, 2250.0, utc(11), 40.0).first, 0.01)
    // Little by little under its lowest height, and not at all 400 m further down.
    assertEquals(50.0, MassifAir.strongest(air, 1800.0, utc(11), 40.0).first, 0.01)
    assertEquals(40.0 to false, MassifAir.strongest(air, 1600.0, utc(11), 40.0))
    // The forecast stays where it is the stronger, and where the bulletin says nothing of the time.
    assertEquals(95.0 to false, MassifAir.strongest(air, 2500.0, utc(11), 95.0))
    assertEquals(40.0 to false, MassifAir.strongest(air, 2500.0, utc(23) + 7200, 40.0))
    assertEquals(40.0 to false, MassifAir.strongest(emptyList(), 2500.0, utc(11), 40.0))
  }

  /** The heights are those of the massif: 2,000 and 4,000 m on the Mont Blanc. */
  @Test
  fun countsFromTheHeightsOfTheMassif() {
    val high = listOf(0L, 21_600L).map { MassifHour(it, listOf(MassifWind(3000, 90.0), MassifWind(4000, 120.0)), null, null) }
    assertEquals(20.0 to false, MassifAir.strongest(high, 2600.0, 3600, 20.0))
    assertEquals(55.0, MassifAir.strongest(high, 2800.0, 3600, 20.0).first, 0.01)
    assertEquals(120.0, MassifAir.strongest(high, 4800.0, 3600, 20.0).first, 0.01)
  }

  @Test
  fun saysWhereTheRainTurnsToSnowOnlyWhenTheBulletinDoes() {
    assertEquals(600, MassifAir.rainSnow(air, utc(11)))
    assertEquals(800, MassifAir.rainSnow(air, utc(14)))
    assertNull(MassifAir.rainSnow(air.map { it.copy(rainSnowM = null) }, utc(11)))
    assertNull(MassifAir.rainSnow(air, utc(23) + 7200))
  }

  @Test
  fun followsTheSnowAlongARun() {
    val map = RunsParser.read(java.io.File("src/main/assets/scene/runs/la-clusaz.json").readText())
    val covers = map.runs.associateWith { RunGround.cover(it, flat, sides)!! }
    for ((run, c) in covers) {
      assertEquals(run.name, run.profile.size, c.depths.size)
      assertTrue(run.name, c.thin in 0.0..1.0)
    }
    val bare = flat.map { if (it.elevationM < 1500) it.copy(depthCm = 0.0) else it }
    val noSides = map.runs.associateWith { RunGround.cover(it, bare, emptyList())!! }
    assertTrue(noSides.filterKeys { it.topM < 1400 && it.footM < 1200 }.values.any { it.thin > RunRule.THIN_SHARE })
    assertFalse(noSides.filterKeys { it.footM > 1600 }.values.any { it.thin > 0 })
  }

  /** A cut kept the longest stretch of a run only: 310 of them began or ended more than 50 m away from their run. */
  @Test
  fun aCutGoesDownItsRun() {
    val short = sortedSetOf<String>()
    for (mountain in RunsMountains.ALL) for (run in area(mountain.name).runs) {
      val cut = run.profile
      assertTrue("${mountain.name} ${run.name}", cut.zipWithNext().all { (a, b) -> b.first > a.first })
      if (abs(cut.first().second - run.topM) > 50 || abs(cut.last().second - run.footM) > 50) short += "${mountain.name} ${run.name} ${run.footM}"
    }
    // Nothing says how one goes from one of their stretches to the next. La Clusaz keeps its first cuts.
    val apart =
      sortedSetOf(
        "alpe-d-huez Crocus 1593",
        "alpe-d-huez Léopold 1779",
        "avoriaz Mossettes 1580",
        "flaine Traversée Lapiaz 1850",
        "la-clusaz Le Dahu 1493",
        "la-clusaz Roualle 1371",
        "la-plagne Route des Bauches 1459",
        "les-3-vallees Bleue 1590",
        "les-3-vallees Chemin des Vallons 1725",
        "les-3-vallees Plein Sud 2219",
        "les-arcs La Forêt 2088",
        "les-arcs Lys 1199",
        "les-arcs Lys 1628",
        "les-arcs Route des Lys 1219",
        "les-deux-alpes Balade du Jandri 2778",
        "les-deux-alpes Serre Palas 2673",
        "tignes-val-d-isere Mélèzes 1769",
        "val-cenis La Forestière 1560",
        "val-cenis Madeleine 1400",
        "val-cenis Traverse 1397",
        "val-thorens Plein Sud 2219",
      )
    assertEquals(apart, short)
  }

  /** The longest drop of these four leaves their foot out, where the snow is the thinnest: their cut keeps it. */
  @Test
  fun aCutKeepsTheFootOfItsRun() {
    for ((name, foot) in listOf("val-cenis Madeleine" to 1400, "tignes-val-d-isere Mélèzes" to 1769, "les-arcs Lys" to 1199, "les-arcs Chemin de Blanche Murée" to 1932)) {
      val run = area(name.substringBefore(' ')).runs.single { it.name == name.substringAfter(' ') && it.footM == foot }
      assertEquals(name, foot.toDouble(), run.profile.last().second, 1.0)
    }
  }

  /** The heights of a tunnel were those of the mountain above it: 41° were said of an easy run. */
  @Test
  fun aTunnelGoesStraight() {
    val easy = area("la-plagne").runs.single { it.name == "Le Tunnel" }
    assertTrue("${RunGround.steepest(easy)}", RunGround.steepest(easy)!!.first < 20)
    val tunnel = area("alpe-d-huez").runs.single { it.name == "Tunnel des Grandes Rousses" }
    assertTrue("${RunGround.steepest(tunnel)}", RunGround.steepest(tunnel)!!.first < 3)
  }

  /** The length written is that of what is drawn. */
  @Test
  fun aCutSaysItsOwnLength() {
    val runs = area("cauterets").runs.associateBy { it.name }
    val whole = runs.getValue("Crêtes")
    assertEquals(whole.lengthM, RunGround.cutLength(whole))
    assertEquals(660, RunGround.cutLength(runs.getValue("Malh Blanc")))
    // 259 m part its two stretches.
    val parted = area("la-plagne").runs.single { it.name == "Trieuse" }
    assertEquals(parted.profile.last().first.toInt(), RunGround.cutLength(parted))
    assertTrue(parted.profile.last().first > 1.1 * parted.lengthM)
  }

  private fun area(name: String) = RunsParser.read(File("src/main/assets/scene/runs/$name.json").readText())
}
