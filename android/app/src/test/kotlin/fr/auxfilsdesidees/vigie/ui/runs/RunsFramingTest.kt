package fr.auxfilsdesidees.vigie.ui.runs

import fr.auxfilsdesidees.vigie.data.RunsParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunsFramingTest {
  private val map = RunsParser.read(File("src/main/assets/scene/runs/la-clusaz.json").readText())

  /** A phone 412 dp wide, and a narrow one. */
  private val framings = listOf(RunsFraming(412f, 560f, 412 / 440f, 130f, 170f), RunsFraming(360f, 470f, 360 / 440f, 80f, 170f))

  @Test
  fun showsEveryRunAtRest() {
    for (f in framings) for (run in map.runs) for (line in run.lines) for (i in line.indices step 2) assertTrue("${run.name} ${line[i]}", f.rest.x(line[i]) in 0f..f.w)
  }

  @Test
  fun showsTheWholeOfARunChosen() {
    for (f in framings) for (run in map.runs) assertTrue("${run.name} on ${f.w}", f.shows(run, f.on(map.view(run.view), run)))
  }

  @Test
  fun staysOnThePicture() {
    for (f in framings) for (view in map.views) for (d in listOf(-5000f, 5000f)) {
      val c = f.held(f.on(view, null).let { it.copy(x = it.x + d, y = it.y + d) })
      assertTrue(c.x(f.left) <= 0.01f && c.x(f.right) >= f.w - 0.01f)
    }
  }

  @Test
  fun takesTheRunUnderTheFinger() {
    val f = framings[0]
    for (run in map.runs) {
      val cam = f.on(map.view(run.view), run)
      val line = run.lines.maxBy { it.size }
      val i = line.size / 4 * 2
      assertTrue(run.name, f.near(map.runs, cam, cam.x(line[i]), cam.y(line[i + 1])).first { it.first === run }.second < 0.01f)
    }
  }

  @Test
  fun writesNoNameOverAnother() {
    val f = framings[0]
    for (run in map.runs) {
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
    assertEquals(setOf("la-clusaz.json", "la-clusaz.bin") + map.views.map { "la-clusaz-${it.id}.bin" } + "NOTICE.md", files)
    assertTrue(map.runs.all { run -> map.views.any { it.id == run.view } })
    val whole = panorama("la-clusaz")
    for (v in map.views) {
      val side = panorama("la-clusaz-${v.id}")
      assertEquals(whole.azimuth, side.azimuth, 0.001)
      assertEquals(whole.lowM, side.lowM, 1.0)
      assertEquals(whole.highM, side.highM, 1.0)
      assertEquals(whole.villageM, side.villageM, 1.0)
    }
  }

  private fun panorama(name: String) =
    fr.auxfilsdesidees.vigie.ui.scene.place.readPanorama(java.util.zip.GZIPInputStream(File("src/main/assets/scene/runs/$name.bin").inputStream()).use { it.readBytes() })
}
