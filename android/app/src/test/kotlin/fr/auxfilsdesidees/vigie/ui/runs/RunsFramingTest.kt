package fr.auxfilsdesidees.vigie.ui.runs

import fr.auxfilsdesidees.vigie.data.RunsParser
import fr.auxfilsdesidees.vigie.ui.scene.CLOUD_FOOT
import fr.auxfilsdesidees.vigie.ui.scene.RunsMountains
import fr.auxfilsdesidees.vigie.ui.scene.place.PLACES
import fr.auxfilsdesidees.vigie.ui.scene.place.PlaceStage
import fr.auxfilsdesidees.vigie.ui.scene.place.readPanorama
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunsFramingTest {
  /** Every area the app draws, by the name of its files. */
  private val maps = RunsMountains.ALL.associate { it.name to RunsParser.read(File("src/main/assets/scene/runs/${it.name}.json").readText()) }

  /** A phone 412 dp wide, and a narrow one. */
  private val framings = listOf(RunsFraming(412f, 560f, 412 / 440f, 130f, 170f), RunsFraming(360f, 470f, 360 / 440f, 80f, 170f))

  @Test
  fun showsEveryRunAtRest() {
    for ((name, map) in maps) for (f in framings) for (run in map.runs) for (line in run.lines) for (i in line.indices step 2) assertTrue("$name ${run.name} ${line[i]}", f.rest.x(line[i]) in 0f..f.w)
  }

  @Test
  fun showsTheWholeOfARunChosen() {
    val asAtRest = mutableSetOf<String>()
    for ((name, map) in maps) for (f in framings) for (run in map.runs) {
      val cam = f.on(map.view(run.view), run)
      if (f.shows(run, cam)) continue
      // As wide as the mountain on a short phone: where it is when the whole of it is shown.
      assertEquals("$name ${run.name} on ${f.w}", f.rest.s, cam.s, 0.001f)
      for (line in run.lines) for (i in line.indices step 2) assertTrue("$name ${run.name} on ${f.w}", cam.x(line[i]) in 0f..f.w && cam.y(line[i + 1]) in 0f..f.h)
      asAtRest += "$name ${run.name}"
    }
    assertEquals(setOf("cauterets Crêtes"), asAtRest)
  }

  /** The drawing is painted from a side to the other, its sky up to the top of the page when the whole mountain is shown: nothing bare around a run chosen. */
  @Test
  fun leavesNothingBareAroundARunChosen() {
    for ((name, map) in maps) for (f in framings) for (run in map.runs) {
      val c = f.on(map.view(run.view), run)
      val top = -f.rest.y / f.rest.s
      val foot = top + f.h / f.rest.s
      assertTrue("$name ${run.name} on ${f.w}: $c", c.x(f.left) <= 0.01f && c.x(f.right) >= f.w - 0.01f && c.y(top) <= 0.01f && c.y(foot) >= f.h - 0.01f)
    }
  }

  /** The heights written at both ends of a cut are those of the run: its stretches are put one after the other. */
  @Test
  fun cutsARunOfCauteretsFromItsTopToItsFoot() {
    for (run in maps.getValue("cauterets").runs) {
      assertTrue(run.name, run.profile.zipWithNext().all { (a, b) -> b.first > a.first })
      assertEquals(run.name, run.topM.toDouble(), run.profile.first().second, 3.0)
      assertEquals(run.name, run.footM.toDouble(), run.profile.last().second, 3.0)
    }
  }

  @Test
  fun staysOnThePicture() {
    for (map in maps.values) for (f in framings) for (view in map.views) for (d in listOf(-5000f, 5000f)) {
      val c = f.held(f.on(view, null).let { it.copy(x = it.x + d, y = it.y + d) })
      assertTrue(c.x(f.left) <= 0.01f && c.x(f.right) >= f.w - 0.01f)
    }
  }

  @Test
  fun takesTheRunUnderTheFinger() {
    val f = framings[0]
    for (map in maps.values) for (run in map.runs) {
      val cam = f.on(map.view(run.view), run)
      val line = run.lines.maxBy { it.size }
      val i = line.size / 4 * 2
      assertTrue(run.name, f.near(map.runs, cam, cam.x(line[i]), cam.y(line[i + 1])).first { it.first === run }.second < 0.01f)
    }
  }

  @Test
  fun writesNoNameOverAnother() {
    val f = framings[0]
    for (map in maps.values) for (run in map.runs) {
      val labels = f.labels(map.runs, run, 120f, f.on(map.view(run.view), run), 16f) { it.name.length * 6.6f }
      assertTrue(labels.none { it.run === run })
      for (a in labels) for (b in labels) if (a !== b) assertTrue("${a.run.name} over ${b.run.name}", a.x + a.w <= b.x || b.x + b.w <= a.x || a.y + 16 <= b.y || b.y + 16 <= a.y)
    }
  }

  @Test
  fun goesStraightFromACameraToAnother() {
    val a = Cam(1f, 0f, 0f)
    val b = Cam(4f, -300f, -600f)
    assertEquals(a, a.towards(b, 0f))
    assertEquals(b, a.towards(b, 1f))
    assertEquals(2f, a.towards(b, 0.5f).s, 0.001f)
  }

  /** A part of the mountain has the light, the mist and the roofs of the whole: its file says how high they are. */
  @Test
  fun everySideHasItsFile() {
    val files = File("src/main/assets/scene/runs").list()!!.toSet()
    assertEquals(maps.flatMap { (name, map) -> listOf("$name.json", "$name.bin") + map.views.map { "$name-${it.id}.bin" } }.toSet() + "NOTICE.md", files)
    for (mountain in RunsMountains.ALL) {
      val map = maps.getValue(mountain.name)
      assertEquals(mountain.area, map.area)
      assertTrue(mountain.style in PLACES)
      assertTrue(map.runs.all { run -> run.lines.isNotEmpty() && map.views.any { it.id == run.view } })
      val whole = panorama(mountain.name)
      for (v in map.views) {
        val side = panorama("${mountain.name}-${v.id}")
        assertEquals(whole.azimuth, side.azimuth, 0.001)
        assertEquals(whole.lowM, side.lowM, 1.0)
        assertEquals(whole.highM, side.highM, 1.0)
        assertEquals(whole.villageM, side.villageM, 1.0)
      }
    }
  }

  /** Seen from 7 000 m, the crests are far under the horizon: the clouds stopped over them, in a straight line across the sky. */
  @Test
  fun theCloudsGoDownToTheCrests() {
    val under = mutableListOf<String>()
    for (mountain in RunsMountains.ALL) {
      val view = PlaceStage(PLACES.getValue(mountain.style), unzipped(mountain.name)).view
      val foot = panorama(mountain.name).skylineFoot()
      assertTrue("${mountain.name}: $foot, ${view.cloudFoot}", view.cloudFoot > foot)
      if (foot > view.horizon + CLOUD_FOOT) under += mountain.name
    }
    assertTrue("$under", under.containsAll(listOf("les-3-vallees", "la-plagne")))
  }

  /** Chamrousse is twice in OpenStreetMap: both lead to its runs. */
  @Test
  fun everyAreaHasItsRuns() {
    for (mountain in RunsMountains.ALL) for (id in mountain.areas) assertEquals(mountain.name, RunsMountains.of(id)?.name)
    assertEquals("chamrousse", RunsMountains.of("ski-chamrousse-064e")?.name)
    assertEquals(null, RunsMountains.of("ski-gavarnie-gedre-ec30"))
  }

  private fun unzipped(name: String) = java.util.zip.GZIPInputStream(File("src/main/assets/scene/runs/$name.bin").inputStream()).use { it.readBytes() }

  private fun panorama(name: String) = readPanorama(unzipped(name))
}
