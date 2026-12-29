package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.AuroraAlert
import fr.auxfilsdesidees.vigie.data.PillVerdict
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Probative tests for Lot 2 words, alert wordings, welcome summary and rain-hour text.
 * Every test reads the language from the app's real string files ([LangRes]), asserting English then verbatim French.
 */
class EnglishWordsTabsTest {
  private val nb = '\u00A0'
  private val off = 3600
  private val t = 1_795_353_506L // 22/11/2026 14:18 in Paris (UTC+1)

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  @Test
  fun `words format weather, wind, numbers, days and verdicts in English then French`() {
    assertEquals("Partly cloudy", Words.weather(2))
    assertEquals("from the south-west", Words.windFrom(225.0))
    assertEquals("near Ajaccio", Words.near("Ajaccio"))
    val hereNoName = Place("", 47.75, -3.37, here = true)
    assertEquals("you", hereNoName.nearName)
    assertEquals("near you", Words.near(hereNoName.nearName))
    assertEquals("read near you at 14:18", NearbyBoard.readNote(hereNoName.nearName, t, off))
    assertEquals("58,112${nb}inh.", Words.population(58_112))
    assertEquals("2.4${nb}mm", Words.mm(2.4))
    assertEquals("Shore fishing", Words.activity("shore_fishing"))
    assertEquals("Good", Words.verdict("good"))
    val surf = PillVerdict("surf", "good", 1795420800L, 1795431600L, madeUtc = t)
    assertEquals("Surf: good tomorrow from 09:00 to 12:00, possible now", Words.pillLine(surf, "possible", t, off))
    assertEquals("Surf: good now, and tomorrow from 09:00 to 12:00", Words.pillLine(surf, "good", t, off))
    assertEquals("Surf: poor in the daylight hours of the next 24${nb}h", Words.pillLine(surf.copy(verdict = "poor", startUtc = null, endUtc = null), "poor", t, off))
    assertEquals("14:00", Words.hour(t, off))
    assertEquals("today", Words.relativeDay(t, t, off))
    assertEquals("tomorrow", Words.relativeDay(t + 86_400L, t, off))
    assertEquals("rising" to "high tide 14:18", Words.tideTrend(TideExtreme(t, high = true, heightM = 4.5), off))
    assertEquals("falling" to "low tide 14:18", Words.tideTrend(TideExtreme(t, high = false, heightM = 1.2), off))
    // Territory key sent/compared internally stays French.
    assertEquals("Bretagne", Words.territory("Brittany", "FR"))

    LangRes.french()
    assertEquals("Éclaircies", Words.weather(2))
    assertEquals("de sud-ouest", Words.windFrom(225.0))
    assertEquals("près d'Ajaccio", Words.near("Ajaccio"))
    assertEquals("vous", hereNoName.nearName)
    assertEquals("près de vous", Words.near(hereNoName.nearName))
    assertEquals("lue près de vous à 14${nb}h${nb}18", NearbyBoard.readNote(hereNoName.nearName, t, off))
    assertEquals("58\u202F112${nb}hab.", Words.population(58_112))
    assertEquals("2,4${nb}mm", Words.mm(2.4))
    assertEquals("Pêche à pied", Words.activity("shore_fishing"))
    assertEquals("Bon", Words.verdict("good"))
    assertEquals("14${nb}h", Words.hour(t, off))
    assertEquals("aujourd'hui", Words.relativeDay(t, t, off))
    assertEquals("monte" to "pleine mer 14${nb}h${nb}18", Words.tideTrend(TideExtreme(t, high = true, heightM = 4.5), off))
  }

  @Test
  fun `rain words say incoming rain alerts in English then French`() {
    assertEquals("Incoming rain · Lorient", RainWords.title("Lorient"))
    assertEquals("15${nb}min before · once per shower", RainWords.lead(15))
    assertEquals("Alert on · 15${nb}min", RainWords.told(15))
    assertEquals("Alert on 15${nb}min before rain", RainWords.toldLong(15))
    assertEquals("Off", RainWords.state(RainAlert(15, on = false), null, t, off).text)
    assertTrue(RainWords.RULES.contains("22:00"))
    assertEquals(
      "Alerts about 15${nb}min before rain in Lorient, once per shower. Not for light rain (under 2${nb}mm/h). Quiet from 22:00 to 07:00, up to 6 alerts per day.",
      RainWords.summary(15, "Lorient"),
    )

    LangRes.french()
    assertEquals("Pluie qui arrive · Lorient", RainWords.title("Lorient"))
    assertEquals("15${nb}min avant · une fois par averse", RainWords.lead(15))
    assertEquals("Prévenu · 15${nb}min", RainWords.told(15))
    assertEquals("Prévenu 15${nb}min avant la pluie", RainWords.toldLong(15))
    assertEquals("Coupée", RainWords.state(RainAlert(15, on = false), null, t, off).text)
    assertTrue(RainWords.RULES.contains("22${nb}h"))
    assertEquals(
      "Je vous préviens environ 15${nb}min avant la pluie à Lorient, une fois par averse. Pas pour une pluie faible (moins de 2${nb}mm/h). Rien de 22${nb}h à 7${nb}h, 6 au plus par jour.",
      RainWords.summary(15, "Lorient"),
    )
  }

  @Test
  fun `gust words say gusts and hail alerts in English then French`() {
    assertEquals("Gusts · Brest", GustWords.gustTitle("Brest"))
    assertEquals("Possible hail · Brest", GustWords.hailTitle("Brest"))
    assertEquals("Gusts and hail in Brest", GustWords.sheetTitle("Brest"))
    assertEquals("Even small · within 6${nb}h", GustWords.HAIL_RULE)
    assertEquals("From Météo-France's AROME-PI model.", GustWords.SOURCE)
    assertTrue(GustWords.summary(80, true, "Brest")!!.contains("gusts over 80${nb}km/h or hail"))

    LangRes.french()
    assertEquals("Rafales · Brest", GustWords.gustTitle("Brest"))
    assertEquals("Grêle possible · Brest", GustWords.hailTitle("Brest"))
    assertEquals("Rafales et grêle à Brest", GustWords.sheetTitle("Brest"))
    assertEquals("D'après le modèle AROME-PI de Météo-France.", GustWords.SOURCE)
    assertTrue(GustWords.summary(80, true, "Brest")!!.contains("des rafales de plus de 80${nb}km/h ou de la grêle"))
  }

  @Test
  fun `spot and aurora words say slot, snow and aurora alerts in English then French`() {
    assertEquals("Fresh snow · Chamonix", SpotWords.snowTitle("Chamonix"))
    assertEquals("1,200", SpotWords.thousands(1200))
    assertEquals("Aurora · Lille", AuroraWords.title("Lille"))
    assertEquals("Aurora in Lille", AuroraWords.sheetTitle("Lille"))
    assertEquals(
      "A Vigie estimate (NOAA forecast Kp, darkness, Moon, clouds). In France, visible aurora is rare.",
      AuroraWords.SOURCE,
    )
    assertTrue(AuroraWords.summary("possible", night = false, place = "Lille").contains("07:00"))
    val activeRule = RuleSeen("slot", "Lorient", 47.75, -3.37, 0, "on", t, t, null)
    assertEquals("Not sent to the Vigie server yet", SpotWords.state(on = true, snow = false, rule = null, nowUtc = t, offsetS = off).text)
    assertEquals("Active · forecast read at 14:18", SpotWords.state(on = true, snow = false, rule = activeRule, nowUtc = t, offsetS = off).text)

    LangRes.french()
    assertEquals("Neige fraîche · Chamonix", SpotWords.snowTitle("Chamonix"))
    assertEquals("1${nb}200", SpotWords.thousands(1200))
    assertEquals("Aurores · Lille", AuroraWords.title("Lille"))
    assertEquals("Aurores à Lille", AuroraWords.sheetTitle("Lille"))
    assertEquals(
      "Une estimation de Vigie (Kp prévu par la NOAA, nuit, Lune, nuages). En France, les aurores visibles sont rares.",
      AuroraWords.SOURCE,
    )
    assertTrue(AuroraWords.summary("possible", night = false, place = "Lille").contains("7${nb}h"))
    assertEquals("Pas encore transmise au serveur de Vigie", SpotWords.state(on = true, snow = false, rule = null, nowUtc = t, offsetS = off).text)
    assertEquals("Active · prévision lue à 14${nb}h${nb}18", SpotWords.state(on = true, snow = false, rule = activeRule, nowUtc = t, offsetS = off).text)
  }

  @Test
  fun `rain hour and welcome vigil report follow the app language`() {
    assertEquals("No rain in the next hour", RainHour.title(RainHour.View(RainHour.Status.None)))
    assertEquals("Rain of the hour not read", RainHour.title(RainHour.View(RainHour.Status.Unknown)))
    assertEquals("Rain in 20${nb}min", RainHour.title(RainHour.View(RainHour.Status.Soon, inMin = 20)))
    assertEquals("about 15${nb}min · up to 1.4${nb}mm/h", RainHour.detail(RainHour.View(RainHour.Status.Now, forMin = 15, maxMmH = 1.4)))
    val none = Vigil.Report(Vigil.View(Vigil.State.None, null, emptyList(), null, 0, emptyList()), Vigil.Status.None, emptyList())
    val noSource = Vigil.Report(Vigil.View(Vigil.State.NoSource, null, emptyList(), null, 0, emptyList()), Vigil.Status.NoSource, emptyList())
    val w = Vigilance("w1", "meteofrance", "Météo-France", "ORANGE", "wind", null, null, false, null, null, null, null, null, null, null, null, null)
    val warned = Vigil.Report(Vigil.View(Vigil.State.Warnings, "ORANGE", listOf("Wind"), null, 0, listOf(w)), Vigil.Status.Warnings, emptyList())
    assertEquals("Warnings: nothing to report", Welcome.vigil(none))
    assertEquals("No official warnings here", Welcome.vigil(noSource))
    assertEquals("Orange warning: Wind", Welcome.vigil(warned))

    LangRes.french()
    assertEquals("Pas de pluie dans l’heure", RainHour.title(RainHour.View(RainHour.Status.None)))
    assertEquals("Pluie de l’heure non lue", RainHour.title(RainHour.View(RainHour.Status.Unknown)))
    assertEquals("Pluie dans 20${nb}min", RainHour.title(RainHour.View(RainHour.Status.Soon, inMin = 20)))
    assertEquals("environ 15${nb}min · jusqu’à 1,4${nb}mm/h", RainHour.detail(RainHour.View(RainHour.Status.Now, forMin = 15, maxMmH = 1.4)))
    assertEquals("Vigilance : rien à signaler", Welcome.vigil(none))
    assertEquals("Pas de vigilance officielle ici", Welcome.vigil(noSource))
    val warnedFr = Vigil.Report(Vigil.View(Vigil.State.Warnings, "ORANGE", listOf("Vent"), null, 0, listOf(w)), Vigil.Status.Warnings, emptyList())
    assertEquals("Vigilance orange : Vent", Welcome.vigil(warnedFr))
  }
}
