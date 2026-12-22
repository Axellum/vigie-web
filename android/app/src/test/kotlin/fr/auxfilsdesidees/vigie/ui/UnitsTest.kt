package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.ChanceWindow
import fr.auxfilsdesidees.vigie.data.HeightUnit
import fr.auxfilsdesidees.vigie.data.Probabilities
import fr.auxfilsdesidees.vigie.data.Room
import fr.auxfilsdesidees.vigie.data.TempUnit
import fr.auxfilsdesidees.vigie.data.TextSize
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoard
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaWind
import fr.auxfilsdesidees.vigie.ui.map.TideWords
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitsTest {
  private val nb = '\u00A0'

  @After fun back() = Units.follow(AppSettings.DEFAULT)

  @Test
  fun without_a_choice_the_figures_are_those_of_before() {
    assertEquals("28${nb}km/h", Units.speed(28.4))
    assertEquals("−3°", Units.deg(-3.2))
    assertEquals("1,8${nb}m", Units.sea(1.84))
    assertEquals("1,2°", Units.gap(1.2, 1))
  }

  @Test
  fun each_unit_is_worth_what_it_says() {
    assertEquals(listOf(100.0, 54.0, 27.8, 62.1), WindUnit.entries.map { Math.round(it.of(100.0) * 10) / 10.0 })
    Units.follow(AppSettings(wind = WindUnit.Kn, temp = TempUnit.F, height = HeightUnit.Ft))
    assertEquals("15${nb}nd", Units.speed(28.0))
    assertEquals("32°", Units.deg(0.0))
    // A difference has no 32.
    assertEquals("2°", Units.gap(1.0))
    assertEquals("6${nb}ft", Units.sea(1.84))
    assertEquals("3,9${nb}ft", Units.tide(1.2))
    assertEquals("Vent de 15${nb}nd.", PageWords.sea(null, 28.0))
  }

  @Test
  fun the_colour_of_the_wind_stays_that_of_its_km_h() {
    val p = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())
    fun gauge() = HomeBoard.gauges(p, p.serverUtc).first { it.kind == HomeBoard.GaugeKind.Wind }
    val kmh = gauge()
    Units.follow(AppSettings(wind = WindUnit.Mph))
    assertEquals(kmh.tone, gauge().tone)
    assertEquals(" mph", gauge().unit)
  }

  @Test
  fun the_chances_say_their_thresholds_in_the_unit_chosen() {
    val windows = (1..8).map { ChanceWindow(it * 3 * 3600L, mapOf("rain_1mm_pct" to 10.0, "gust_30kt_pct" to 0.0, "storm_pct" to 0.0)) }
    val p = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText()).copy(probabilities = Probabilities(35, 3, windows, null))
    fun gusts() = DetailsBoard.chances(p, 0, 403f)!!.rows.first { it.label.startsWith("Rafales") }.label
    assertEquals("Rafales ≥${nb}56", gusts())
    Units.follow(AppSettings(wind = WindUnit.Kn))
    assertEquals("Rafales ≥${nb}30", gusts())
  }

  @Test
  fun the_switch_of_the_wind_tab_offers_the_unit_chosen_beside_the_knots() {
    Units.follow(AppSettings(wind = WindUnit.Ms))
    assertEquals("m/s", SeaWind.unit(false))
    assertEquals("nd", SeaWind.unit(true))
    Units.follow(AppSettings(wind = WindUnit.Kn))
    assertEquals("km/h", SeaWind.unit(false))
  }

  @Test
  fun the_settings_come_back_as_they_were_written() {
    val s = AppSettings(text = TextSize.Large, room = Room.Airy, still = true, wind = WindUnit.Ms, temp = TempUnit.F, height = HeightUnit.Ft)
    assertEquals(s, AppSettings.decode(AppSettings.encode(s)))
    assertEquals("{}", AppSettings.encode(AppSettings.DEFAULT))
    assertEquals(AppSettings.DEFAULT, AppSettings.decode("""{"wind_unit":"beaufort","text_size":"huge"}"""))
  }

  @Test
  fun the_text_grows_less_on_a_narrow_screen_and_never_shrinks() {
    assertEquals(1.3f, growth(TextSize.Larger, Room.Normal, 412), 0.001f)
    assertEquals(360 / 312f, growth(TextSize.Larger, Room.Normal, 360), 0.001f)
    assertEquals(1f, growth(TextSize.Larger, Room.Normal, 280), 0.001f)
    assertEquals(412 / 324f, growth(TextSize.Larger, Room.Airy, 412), 0.001f)
    assertEquals(1f, growth(TextSize.Normal, Room.Normal, 412), 0.001f)
  }

  @Test
  fun the_tides_keep_their_tenth_and_the_sign_of_what_is_written() {
    Units.follow(AppSettings(height = HeightUnit.Ft))
    assertEquals("−0,1${nb}ft", TideWords.level(-0.04))
    assertEquals("26,2${nb}ft", TideWords.metres(8.0))
    assertEquals("3", Units.seaFigure(1.0, 0))
  }

  /** A figure written « km/h » or « °C » by hand would keep its unit when another is chosen; « 0 °C », the freezing level, is a name. */
  @Test
  fun no_page_writes_a_unit_by_hand() {
    val hand = Regex("""km/h|°C|\bfmt\([^"]*?\)\}°|"\d+°""")
    val units = setOf("Units.kt", "AppSettings.kt", "MapWeather.kt")
    val code =
      File("src/main/kotlin").walk().filter { it.extension == "kt" && it.name !in units }.flatMap { f ->
        f.readLines().map(String::trim).filterNot { it.startsWith("*") || it.startsWith("/") }.map { f.name to it.substringBefore(" // ") }
      }
    val words = File("src/main/res").walk().filter { it.name.startsWith("strings") }.flatMap { f -> f.readLines().map { f.name to it.trim() } }.filterNot { "units_hint" in it.second || it.second.startsWith("<!--") }
    val found = (code + words).filter { (_, l) -> hand.containsMatchIn(l.replace(Regex("""\b0(\$\{NBSP\})?°C"""), "").replace("fmt(ct.sunAltitudeDeg)", "")) }.map { "${it.first}: ${it.second}" }.toList()
    assertTrue(found.joinToString("\n"), found.isEmpty())
  }
}
