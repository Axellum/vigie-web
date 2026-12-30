package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.DangerBand
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.RatingBand
import fr.auxfilsdesidees.vigie.data.SkiArea
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for avalanche levels that change during the day (`earlier` then `later`, vigie-api#380 / vigie-web#384).
 * Uses the site's recorded fixtures under `e2e/fixtures/`.
 */
class AvalanchePeriodTest {
  private val nb = '\u00a0'
  private val noHour = Regex("""\d\s*h\b|\d:\d|matin|après-midi|soir|morning|afternoon|evening""", RegexOption.IGNORE_CASE)
  private val cauterets =
    SkiArea(
      id = "ski-cauterets-e610",
      name = "Cauterets",
      lat = 42.889,
      lon = -0.114,
      distanceKm = 3.4,
      footM = 1730,
      topM = 2420,
      lifts = null,
    )
  private val now = 1797753600L // 20/12/2026 08:00 UTC

  @After
  fun restoreLanguage() {
    LangRes.french()
  }

  private fun fixture(name: String): String = File("../../e2e/fixtures/$name").readText(Charsets.UTF_8)

  private fun hauteBigorre(): AvalancheBulletin = NearbyParser.bulletin(fixture("avalanches-haute-bigorre.json"))!!

  private fun lines(b: AvalancheBulletin): List<String> = NearbyBoard.ratingBands(b).map { "${it.level} ${NearbyBoard.bandText(it)}" }

  /** The rule before vigie-api#380, kept as the non-regression reference. */
  private fun beforeRule(b: AvalancheBulletin): List<RatingBand> {
    val bands = b.bands.filter { it.lowerM != null || it.upperM != null }
    return if (bands.size > 1 && bands.map { it.level }.toSet().size > 1)
      bands.map { RatingBand(it.level, it.lowerM, it.upperM, it.period) }
    else emptyList()
  }

  @Test
  fun `haute bigorre earlier then later keeps the bulletin maximum and never prints an hour`() {
    val b = hauteBigorre()
    assertEquals(3, b.maxLevel)
    assertEquals(
      listOf(DangerBand(2, null, null, "earlier"), DangerBand(3, null, null, "later")),
      b.bands,
    )
    assertEquals(3, b.levelAt(1730))
    assertEquals(3, b.levelAt(2420))
    assertEquals(3, NearbyBoard.areaLevel(cauterets, b))
    assertNull(NearbyBoard.threshold(b))

    val bands = NearbyBoard.ratingBands(b)
    assertEquals(
      listOf(RatingBand(2, null, null, "earlier"), RatingBand(3, null, null, "later")),
      bands,
    )
    assertTrue(NearbyBoard.changesInTheDay(bands))

    LangRes.french()
    val frLines = lines(b)
    val frDay = bands.map(NearbyBoard::dayBandLine)
    assertEquals(listOf("2 d’abord, à toutes les altitudes", "3 puis, à toutes les altitudes"), frLines)
    assertEquals(
      listOf(
        "D’abord, à toutes les altitudes${nb}: 2 · Limité",
        "Puis, à toutes les altitudes${nb}: 3 · Marqué",
      ),
      frDay,
    )
    val frSentence = NearbyBoard.areaSentence(cauterets, null, null, b, now, 3600).joinToString("") { it.text }
    assertTrue("Expected FR sentence to show level 3, got: $frSentence", frSentence.contains("Avalanches${nb}: 3 marqué sur ce domaine."))
    assertFalse(frSentence.contains("au-dessus de"))
    assertTrue(frLines.none { it.contains("maximum") })

    LangRes.english()
    val enLines = lines(b)
    val enDay = bands.map(NearbyBoard::dayBandLine)
    assertEquals(listOf("2 earlier, at every altitude", "3 later, at every altitude"), enLines)
    assertEquals(
      listOf(
        "Earlier, at every altitude: 2 · Moderate",
        "Later, at every altitude: 3 · Considerable",
      ),
      enDay,
    )
    val enSentence = NearbyBoard.areaSentence(cauterets, null, null, b, now, 3600).joinToString("") { it.text }
    assertTrue("Expected EN sentence to show level 3, got: $enSentence", enSentence.contains("Avalanches: 3 considerable on this area."))

    for (text in frLines + frDay + enLines + enDay) {
      assertFalse("Must never mention an hour or time of day: $text", noHour.containsMatchIn(text))
    }
  }

  @Test
  fun `multiple altitude bands keep upper bands first and each in earlier then later order`() {
    val base = hauteBigorre()
    val two =
      base.copy(
        maxLevel = 4,
        bands =
          listOf(
            DangerBand(2, null, 2200, "earlier"),
            DangerBand(3, null, 2200, "later"),
            DangerBand(3, 2200, null, "earlier"),
            DangerBand(4, 2200, null, "later"),
          ),
      )

    LangRes.french()
    assertEquals(
      listOf(
        "3 d’abord, au-dessus de 2${nb}200${nb}m",
        "4 puis, au-dessus de 2${nb}200${nb}m",
        "2 d’abord, au-dessous de 2${nb}200${nb}m",
        "3 puis, au-dessous de 2${nb}200${nb}m",
      ),
      lines(two),
    )

    LangRes.english()
    assertEquals(
      listOf(
        "3 earlier, above 2,200${nb}m",
        "4 later, above 2,200${nb}m",
        "2 earlier, below 2,200${nb}m",
        "3 later, below 2,200${nb}m",
      ),
      lines(two),
    )

    val oneChanging =
      base.copy(
        maxLevel = 3,
        bands =
          listOf(
            DangerBand(2, null, 2200, null),
            DangerBand(2, 2200, null, "earlier"),
            DangerBand(3, 2200, null, "later"),
          ),
      )
    assertEquals(
      listOf(
        "2 earlier, above 2,200${nb}m",
        "3 later, above 2,200${nb}m",
        "2 below 2,200${nb}m",
      ),
      lines(oneChanging),
    )

    val middle = RatingBand(2, 1800, 2400)
    assertEquals("from 1,800${nb}m to 2,400${nb}m", NearbyBoard.elevationText(middle))
    LangRes.french()
    assertEquals("de 1${nb}800${nb}m à 2${nb}400${nb}m", NearbyBoard.elevationText(middle))
  }

  @Test
  fun `ends with bulletin maximum when every band stays under maxLevel`() {
    val under =
      hauteBigorre().copy(
        maxLevel = 3,
        bands =
          listOf(
            DangerBand(1, null, 2200, "earlier"),
            DangerBand(2, null, 2200, "later"),
          ),
      )
    val bands = NearbyBoard.ratingBands(under)
    assertTrue(NearbyBoard.changesInTheDay(bands))
    assertTrue(bands.last().peak)

    LangRes.french()
    assertEquals(
      listOf(
        "1 d’abord, au-dessous de 2${nb}200${nb}m",
        "2 puis, au-dessous de 2${nb}200${nb}m",
        "3 maximum du bulletin",
      ),
      lines(under),
    )
    assertEquals("Maximum du bulletin${nb}: 3 · Marqué", NearbyBoard.dayBandLine(bands.last()))

    LangRes.english()
    assertEquals("3 bulletin maximum", lines(under).last())
    assertEquals("Bulletin maximum: 3 · Considerable", NearbyBoard.dayBandLine(bands.last()))

    // No peak line when a band already reaches maxLevel.
    assertFalse(NearbyBoard.ratingBands(hauteBigorre()).any { it.peak })
  }

  @Test
  fun `same level at both parts of a band merges into a single whole-day band`() {
    val sameWhole =
      hauteBigorre().copy(
        maxLevel = 2,
        bands =
          listOf(
            DangerBand(2, null, null, "earlier"),
            DangerBand(2, null, null, "later"),
          ),
      )
    assertEquals(emptyList<RatingBand>(), NearbyBoard.ratingBands(sameWhole))
    assertFalse(NearbyBoard.changesInTheDay(NearbyBoard.ratingBands(sameWhole)))
    assertEquals(listOf(DangerBand(2, null, null, null)), NearbyBoard.chartBands(sameWhole))

    val sameUpper =
      hauteBigorre().copy(
        maxLevel = 3,
        bands =
          listOf(
            DangerBand(2, null, 2200, null),
            DangerBand(3, 2200, null, "earlier"),
            DangerBand(3, 2200, null, "later"),
          ),
      )
    val bands = NearbyBoard.ratingBands(sameUpper)
    assertFalse(NearbyBoard.changesInTheDay(bands))
    assertEquals(2200, NearbyBoard.threshold(sameUpper))
    assertEquals(
      listOf(RatingBand(2, null, 2200, null), RatingBand(3, 2200, null, null)),
      bands,
    )
    assertEquals(
      listOf(DangerBand(2, null, 2200, null), DangerBand(3, 2200, null, null)),
      NearbyBoard.chartBands(sameUpper),
    )
  }

  /** Haute-Bigorre with the bands of a bulletin, its maximum the highest of them. */
  private fun withBands(vararg bands: DangerBand) = hauteBigorre().copy(maxLevel = bands.maxOf { it.level }, bands = bands.toList())

  @Test
  fun `the drawing shows at each height the highest level of the day, the one the words say`() {
    // The bulletin of the western Pyrenees on 27/12/2026: 3 then 2 above 2 200 m, 2 then 1 under. « 3 marqué », drawn 2 and 1.
    val b = withBands(DangerBand(2, null, 2200, "earlier"), DangerBand(1, null, 2200, "later"), DangerBand(3, 2200, null, "earlier"), DangerBand(2, 2200, null, "later"))
    val drawn = listOf(DangerBand(2, null, 2200, null), DangerBand(3, 2200, null, null))
    assertEquals(drawn, NearbyBoard.chartBands(b))
    assertEquals(listOf(2, 3), MountainSection.bands(b, MountainSection.span(1348, 2453)).map { it.level })
    assertEquals(b.maxLevel, NearbyBoard.chartBands(b).maxOf { it.level })
    // Whatever the order the bulletin gives them in.
    assertEquals(drawn, NearbyBoard.chartBands(b.copy(bands = b.bands.reversed())))
    // Its two parts split at different heights: 2 everywhere, then 3 under 1 800 m (a warm afternoon).
    assertEquals(
      listOf(DangerBand(3, null, 1800, null), DangerBand(2, 1800, null, null)),
      NearbyBoard.chartBands(withBands(DangerBand(2, null, null, "earlier"), DangerBand(3, null, 1800, "later"), DangerBand(1, 1800, null, "later"))),
    )
    // Heights the bulletin says nothing of are left empty, not filled with its maximum.
    assertEquals(listOf(DangerBand(3, 2000, null, null)), NearbyBoard.chartBands(withBands(DangerBand(3, 2000, null, "earlier"), DangerBand(2, 2000, null, "later"))))
    // Never less than the words at any height.
    for (m in 1000..3000 step 50) assertEquals(b.levelAt(m), NearbyBoard.chartBands(b).single { (it.lowerM ?: 0) <= m && m < (it.upperM ?: 9999) }.level)
    // Split at the treeline, which has no height here: both bands hold every height, and the drawing says the higher one.
    val trees = listOf(DangerBand(1, null, null, "earlier"), DangerBand(2, null, null, "earlier"), DangerBand(2, null, null, "later"), DangerBand(3, null, null, "later"))
    assertEquals(listOf(DangerBand(3, null, null, null)), NearbyBoard.chartBands(b.copy(bands = trees)))
  }

  @Test
  fun `answers without earlier or later produce the exact same lines as before`() {
    val bigorreRaw = Json.parseToJsonElement(fixture("avalanches-haute-bigorre.json")) as JsonObject
    val allDayRating = buildJsonArray {
      add(
        buildJsonObject {
          put("main_value", "moderate")
          put("level", 2)
          put("valid_time_period", "all_day")
          put("elevation", kotlinx.serialization.json.JsonNull)
          put("subdivision", kotlinx.serialization.json.JsonNull)
        }
      )
    }
    val patchedBulletins =
      JsonArray(
        (bigorreRaw["bulletins"] as JsonArray).map { el ->
          val obj = el as JsonObject
          JsonObject(obj + ("danger_ratings" to allDayRating))
        }
      )
    val bigorreAllDay = JsonObject(bigorreRaw + ("bulletins" to patchedBulletins) + ("max_danger_level" to JsonPrimitive(2))).toString()

    val bulletins =
      listOf(
        bigorreAllDay,
        fixture("avalanches-davos.json"),
        fixture("avalanches-chamonix.json"),
        fixture("avalanches-briancon-cell.json"),
      ).map { NearbyParser.bulletin(it)!! }

    val chamonix = bulletins[2]
    assertEquals(2, beforeRule(chamonix).size)
    assertEquals(2, chamonix.levelAt(2500))
    assertEquals(3, chamonix.levelAt(2700))
    assertEquals(2700, NearbyBoard.threshold(chamonix))
    LangRes.french()
    val chamonixArea = SkiArea("chx", "Chamonix", 45.92, 6.87, 1.0, 1050, 2500, 10)
    assertEquals(
      "Avalanches${nb}: 2 limité sur ce domaine, 3 au-dessus de 2${nb}700${nb}m.",
      NearbyBoard.areaSentence(chamonixArea, null, null, chamonix, now, 3600).joinToString("") { it.text },
    )

    for (b in bulletins) {
      assertTrue(b.bands.none { it.period != null })
      val expected = beforeRule(b)
      val actual = NearbyBoard.ratingBands(b)
      assertEquals(expected, actual)
      assertFalse(NearbyBoard.changesInTheDay(actual))
      assertEquals(b.bands, NearbyBoard.chartBands(b))
      LangRes.french()
      assertEquals(expected.map { NearbyBoard.elevationText(it) ?: "" }, actual.map(NearbyBoard::bandText))
      LangRes.english()
      assertEquals(expected.map { NearbyBoard.elevationText(it) ?: "" }, actual.map(NearbyBoard::bandText))
    }
  }

  /** The answer of the API for a bulletin split at the treeline, as avalanche.report writes it: the bounds have no height. */
  private fun treeline(): AvalancheBulletin =
    NearbyParser.bulletin(
      """{"status":"active","region_name":"Primiero - Pale di S. Martino","max_danger_level":3,"bulletins":[{"bulletin_id":"t",
        "max_danger_level":3,"danger_ratings":[
        {"level":2,"valid_time_period":"all_day","elevation":{"lower_bound":null,"upper_bound":"treeline"}},
        {"level":3,"valid_time_period":"all_day","elevation":{"lower_bound":"treeline","upper_bound":null}}]}]}"""
    )!!

  @Test
  fun `a bulletin that does not change during the day reads its level as before, the treeline included`() {
    val area = SkiArea("dolomiti", "Dolomiti Superski", 46.4, 11.8, 2.0, 857, 3215, 400)
    val b = treeline()
    // The app has no height for the treeline: the lower band comes first, and the upper one is said next to it.
    assertEquals(2, b.levelAt(857))
    assertEquals(2, NearbyBoard.areaLevel(area, b))
    LangRes.french()
    assertEquals("3 plus haut", NearbyBoard.levelNote(2, b))
    assertEquals(
      "Avalanches${nb}: 2 limité sur ce domaine, jusqu’à 3 selon le bulletin.",
      NearbyBoard.areaSentence(area, null, null, b, now, 3600).joinToString("") { it.text }.trim(),
    )
    assertEquals(emptyList<RatingBand>(), NearbyBoard.ratingBands(b))

    // Chamonix, 2 under 2700 m and 3 above: an area that stops under it, and one that goes over.
    val chamonix = NearbyParser.bulletin(fixture("avalanches-chamonix.json"))!!
    val low = SkiArea("low", "Les Planards", 45.92, 6.87, 1.0, 1050, 1250, 3)
    val high = SkiArea("high", "Grands Montets", 45.98, 6.95, 1.0, 1250, 3300, 10)
    assertEquals(2, NearbyBoard.areaLevel(low, chamonix))
    assertEquals("3 plus haut", NearbyBoard.levelNote(2, chamonix))
    assertEquals(3, NearbyBoard.areaLevel(high, chamonix))
    assertEquals("massif Mont-Blanc", NearbyBoard.levelNote(3, chamonix))
    LangRes.english()
    assertEquals("3 higher up", NearbyBoard.levelNote(2, chamonix))
    assertEquals("Mont-Blanc massif", NearbyBoard.levelNote(3, chamonix))
  }

  @Test
  fun `the sentence of an area says its level, and the higher one of the bulletin is said there or by the lines of the day`() {
    LangRes.french()
    val low = SkiArea("low", "Bas", 42.9, -0.1, 1.0, 1100, 1300, 3)
    val high = SkiArea("high", "Haut", 45.98, 6.95, 1.0, 1250, 3300, 10)
    val bulletins =
      listOf(
        treeline(),
        hauteBigorre(),
        hauteBigorre().copy(maxLevel = 4),
        NearbyParser.bulletin(fixture("avalanches-chamonix.json"))!!,
        hauteBigorre().copy(maxLevel = 3, bands = emptyList()),
        // the danger lower down than the area (wet snow)
        hauteBigorre().copy(maxLevel = 3, bands = listOf(DangerBand(3, null, 1200, null), DangerBand(2, 1200, null, null))),
      )
    for (b in bulletins) for (area in listOf(low, high)) {
      val level = NearbyBoard.areaLevel(area, b)!!
      val said = NearbyBoard.areaSentence(area, null, null, b, now, 3600).joinToString("") { it.text }
      assertTrue("$level in « $said »", said.startsWith("Avalanches${nb}: $level ${HomeBoard.avalancheWord(level, false)} sur ce domaine"))
      val max = b.maxLevel!!
      if (max > level) {
        val lines = NearbyBoard.ratingBands(b).filter { NearbyBoard.changesInTheDay(NearbyBoard.ratingBands(b)) }
        assertTrue("$max nowhere: « $said »", "$max" in said.substringAfter("sur ce domaine") || lines.any { it.level == max })
      }
    }
  }

  @Test
  fun `the level of an area is the highest of the two parts of the day, each read in its own bands`() {
    val b =
      hauteBigorre().copy(
        maxLevel = 4,
        bands =
          listOf(
            DangerBand(1, null, 2000, null),
            DangerBand(2, 2000, null, "earlier"),
            DangerBand(4, 2000, null, "later"),
          ),
      )
    assertEquals(1, b.levelAt(1800))
    assertEquals(4, b.levelAt(2300))
    // The seuil of the sentence goes when the level changes during the day: the lines of the day say where and when.
    assertNull(NearbyBoard.threshold(b))
    val low = SkiArea("low", "Bas", 42.9, -0.1, 1.0, 1500, 1900, 3)
    LangRes.french()
    assertEquals(1, NearbyBoard.areaLevel(low, b))
    assertEquals("4 (maximum du bulletin)", NearbyBoard.levelNote(1, b))
    assertEquals(
      "Avalanches${nb}: 1 faible sur ce domaine.",
      NearbyBoard.areaSentence(low, null, null, b, now, 3600).joinToString("") { it.text }.trim(),
    )
    assertEquals("massif Haute-Bigorre", NearbyBoard.levelNote(3, hauteBigorre()))
    LangRes.english()
    assertEquals("4 (bulletin maximum)", NearbyBoard.levelNote(1, b))
  }

  @Test
  fun `a band of the whole day at every height says its level alone, and at the same part of the day the higher level comes first`() {
    val b =
      hauteBigorre().copy(
        maxLevel = 3,
        bands =
          listOf(
            DangerBand(2, 2000, null, "earlier"),
            DangerBand(3, 2400, null, "earlier"),
            DangerBand(3, 2000, null, "later"),
            DangerBand(1, null, null, null),
          ),
      )
    LangRes.french()
    val bands = NearbyBoard.ratingBands(b)
    assertEquals(
      listOf(
        "3 d’abord, au-dessus de 2${nb}400${nb}m",
        "2 d’abord, au-dessus de 2${nb}000${nb}m",
        "3 puis, au-dessus de 2${nb}000${nb}m",
        "1 ",
      ),
      bands.map { "${it.level} ${NearbyBoard.bandText(it)}" },
    )
    assertEquals("1 · Faible", NearbyBoard.dayBandLine(bands.last()))
    LangRes.english()
    assertEquals("1 · Low", NearbyBoard.dayBandLine(bands.last()))
  }
}
