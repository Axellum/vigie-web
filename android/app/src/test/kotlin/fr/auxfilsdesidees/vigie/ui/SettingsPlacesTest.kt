package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.AppColors
import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.HomeTemplate
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.StripStyle
import java.io.File
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * No setting is lost: each thing kept on the phone, and each thing one can do in the settings, is on the page of its subject (the author's
 * choice of 31/12/2026, « par sujet »), and each of those pages is reached from « Réglages ». A setting added later fails here until it has its page.
 */
class SettingsPlacesTest {
  private fun source(file: String): String = File("src/main/kotlin/fr/auxfilsdesidees/vigie/$file").readText()

  /** What the function [name] of [file] says, from its name to its last brace. */
  private fun body(file: String, name: String): String {
    val from = Regex("fun (<[^>]*> )?${Regex.escape(name)}\\(").find(source(file)) ?: error("no $name in $file")
    return source(file).substring(from.range.first).substringBefore("\n}\n")
  }

  private fun fields(c: Class<*>): Set<String> = c.declaredFields.filter { !Modifier.isStatic(it.modifiers) && !it.isSynthetic }.map { it.name }.toSet()

  /** Each setting of [kept] is changed by the code said for it, in the function said. */
  private fun changed(kept: Class<*>, where: Map<String, Triple<String, String, String>>) {
    assertEquals("a setting without its page, or a page for no setting", fields(kept), where.keys)
    where.forEach { (setting, at) -> assertTrue("$setting is not set in ${at.second}", at.third in body(at.first, at.second)) }
  }

  @Test
  fun `every setting of the app is on its page`() {
    val pages = "ui/SettingsScreen.kt" to "PagesScreen"
    val units = "ui/SettingsScreen.kt" to "UnitsScreen"
    val look = "ui/AppColorsScreen.kt" to "AppColorsScreen"
    fun Pair<String, String>.sets(code: String) = Triple(first, second, code)
    changed(
      AppSettings::class.java,
      mapOf(
        "order" to pages.sets("copy(order ="),
        "hidden" to pages.sets(".show("),
        "start" to pages.sets("copy(start ="),
        "detailsFull" to pages.sets("copy(detailsFull ="),
        "seaTable" to pages.sets("copy(seaTable ="),
        // The switches of « Sorties », here and at the foot of its page.
        "outingsOff" to ("ui/OutingsTab.kt" to "OutingSwitches").sets("s.show("),
        "tapStrip" to pages.sets("copy(tapStrip ="),
        "tapRain" to pages.sets("copy(tapRain ="),
        "idle" to pages.sets("copy(idle ="),
        "idleMinutes" to pages.sets("copy(idleMinutes ="),
        "icons" to look.sets("copy(icons ="),
        "text" to look.sets("copy(text ="),
        "room" to look.sets("copy(room ="),
        "still" to look.sets("copy(still ="),
        "wind" to units.sets("copy(wind ="),
        "temp" to units.sets("copy(temp ="),
        "height" to units.sets("copy(height ="),
        "iconCertainty" to ("ui/HomeLookScreen.kt" to "HomeLookScreen").sets("copy(iconCertainty ="),
      ),
    )
    changed(AppColors::class.java, mapOf("theme" to look.sets("copy(theme ="), "mode" to look.sets("copy(mode =")))
  }

  @Test
  fun `every setting of the Accueil is on its page or on the page of its block`() {
    val home = "ui/HomeLookScreen.kt"
    val strip = "ui/HomeStripScreen.kt"
    changed(
      HomeLook::class.java,
      mapOf(
        "blocks" to Triple(home, "BlocksChoice", "look.show("),
        "order" to Triple(home, "BlocksChoice", "look.move("),
        "againstYesterday" to Triple(home, "HomeLookScreen", "copy(againstYesterday ="),
        "farBeaches" to Triple(home, "FarRows", ".fromAfar("),
        "hours" to Triple(strip, "StripScreen", "copy(hours ="),
        "days" to Triple(strip, "StripScreen", "copy(days ="),
        "hoursShown" to Triple(strip, "StripScreen", "copy(hoursShown ="),
        "daysShown" to Triple(strip, "StripScreen", "copy(daysShown ="),
        "skyRain" to Triple(strip, "StripScreen", "copy(skyRain ="),
        "skyWind" to Triple(strip, "StripScreen", "copy(skyWind ="),
        "skyAnimation" to Triple(strip, "StripScreen", "copy(skyAnimation ="),
        "lines" to Triple(strip, "LinesScreen", "copy(lines ="),
      ),
    )
    // A start ready made, the blocks of before, one place alone, the first Accueil again.
    val blocks = body(home, "BlocksChoice")
    listOf("store.start(", "store.takeBack(", "store.keepOnlyAt(", "store.share(").forEach { assertTrue(it, it in blocks) }
  }

  @Test
  fun `what is done on the places, their alerts, the trips and the account is on its page`() {
    val done =
      mapOf(
        ("ui/PlacesScreen.kt" to "PlacesScreen") to listOf("viewModel::movePlace", "viewModel.select(", "viewModel.removePlace(", "viewModel.markPlace("),
        ("ui/PlacesScreen.kt" to "AddPlaceScreen") to listOf("viewModel.addPlace(", "nearby.keep("),
        ("ui/PlacesScreen.kt" to "SpotsScreen") to listOf("viewModel::moveSpot", "viewModel.star(", "viewModel.unfollow(", "viewModel.follow("),
        ("ui/PlacesScreen.kt" to "SkiAreasScreen") to listOf("nearby.keep(", "nearby.unkeep("),
        // Its bell for each place, the test, the sound, and the alerts one makes.
        ("ui/AlertsScreen.kt" to "AlertsScreen") to listOf("BellRow(", "testBell", "openNotificationSettings(", "RainAlertLine("),
        ("ui/RoutesScreen.kt" to "RoutesScreen") to listOf("RouteLines(", "deleteRoute(", "upsertSchedule("),
        ("ui/AccountScreen.kt" to "AccountScreen") to listOf("AccountSection(", "crash::answer", "privacy_page"),
      )
    done.forEach { (at, words) -> words.forEach { assertTrue("${at.second}: $it", it in body(at.first, at.second)) } }
  }

  @Test
  fun `every page of the settings has its line on the page before it`() {
    val lines =
      mapOf(
        ("ui/SettingsScreen.kt" to "SettingsScreen") to listOf("open.places", "open.alerts", "open.routes", "open.home", "open.pages", "open.appearance", "open.units", "open.account", "AboutLine()"),
        ("ui/SettingsScreen.kt" to "PagesScreen") to listOf("OutingSwitches("),
        ("ui/SettingsScreen.kt" to "AboutLine") to listOf("settings_terms", "settings_source"),
        ("ui/PlacesScreen.kt" to "PlacesScreen") to listOf("open.add", "open.spots", "open.skiAreas", "open.alerts"),
        ("ui/AlertsScreen.kt" to "AlertsScreen") to listOf("onClick = onRoutes", "onClick = onTold"),
        ("ui/HomeLookScreen.kt" to "HomeLookScreen") to listOf("BlocksChoice(", "FarBeaches("),
        ("ui/HomeLookScreen.kt" to "FarBeaches") to listOf("FarRows("),
        ("ui/HomeLookScreen.kt" to "BlocksChoice") to listOf("open.strip(false)", "open.strip(true)", "open.strip(days)", "open.lines", "open.spots"),
      )
    lines.forEach { (at, words) -> words.forEach { assertTrue("${at.second}: $it", it in body(at.first, at.second)) } }
  }

  @Test
  fun `the drawing of the hours and of the days is in reach whatever the Accueil shows`() {
    // « Surf », « Plage » and « Montagne » have neither: the other places, and the sheet of a town on the map, are still drawn so.
    HomeTemplate.entries.forEach { t ->
      val look = HomeLook().with(t.layout)
      for (b in listOf(HomeBlock.Hours, HomeBlock.Days)) assertTrue("$t, $b", b in look.drawn != b in stripsAway(look))
    }
    assertEquals(listOf(HomeBlock.Hours, HomeBlock.Days), stripsAway(HomeLook().with(HomeTemplate.Surf.layout)))
    assertEquals(emptyList<HomeBlock>(), stripsAway(HomeLook()))
  }

  @Test
  fun `every page of the settings is opened by its line`() {
    val nav = source("Navigation.kt")
    val opened = { page: String -> nav.substringAfter("entry<$page> {").substringBefore("\n          entry<") }
    val from =
      mapOf(
        "Settings" to listOf("PlacesPage", "AlertsPage", "RoutesPage", "HomeLookPage", "PagesPage", "AppColorsPage", "UnitsPage", "AccountPage"),
        "PlacesPage" to listOf("SpotsPage", "SkiAreasPage", "AlertsPage"),
        "AlertsPage" to listOf("RoutesPage", "ToldPage"),
        "HomeLookPage" to listOf("SpotsPage", "StripPage", "LinesPage"),
      )
    from.forEach { (page, others) -> others.forEach { assertTrue("$page does not open $it", "backStack.add($it" in opened(page)) } }
    val reached = from.keys + from.values.flatten() + "AddPlacePage"
    reached.forEach { assertTrue("$it has no page", "entry<$it>" in nav) }
    assertTrue("addPlace" in opened("PlacesPage"))
  }

  @Test
  fun `choices stand side by side when their words fit, else on even rows`() {
    assertEquals(4, rowOf(listOf(70, 80, 60, 75), width = 350, gap = 8))
    // Four that would leave one alone on its row go two by two.
    assertEquals(2, rowOf(listOf(70, 110, 60, 75), width = 350, gap = 8))
    assertEquals(3, rowOf(listOf(90, 90, 90), width = 300, gap = 8))
    assertEquals(1, rowOf(listOf(300, 40), width = 350, gap = 8))
    assertEquals(1, rowOf(listOf(40), width = 350, gap = 8))
    assertEquals(1, rowOf(emptyList(), width = 350, gap = 8))
  }

  @Test
  fun `the first page names the drawings of the strips the Accueil shows`() {
    assertEquals(listOf(StripStyle.Clouds), stripStyles(HomeLook()))
    val both = HomeLook(hours = StripStyle.Sky)
    assertEquals(listOf(StripStyle.Sky, StripStyle.Clouds), stripStyles(both))
    assertEquals(listOf(StripStyle.Clouds), stripStyles(both.copy(blocks = both.blocks - HomeBlock.Hours)))
    assertEquals(emptyList<StripStyle>(), stripStyles(HomeLook(blocks = setOf(HomeBlock.Now))))
  }

  @Test
  fun `the account said full is no longer so once every place holds in it`() {
    assertEquals(AccountNote.PLACES_LIMIT_REACHED, noteAfterSync(null, skipped = 1))
    assertEquals(AccountNote.PLACES_LIMIT_REACHED, noteAfterSync(AccountNote.SIGNED_IN, skipped = 2))
    assertEquals(null, noteAfterSync(AccountNote.PLACES_LIMIT_REACHED, skipped = 0))
    assertEquals(AccountNote.SIGNED_IN, noteAfterSync(AccountNote.SIGNED_IN, skipped = 0))
  }

  @Test
  fun `a ski area followed is told from a beach, and named without being read`() {
    assertTrue(NearbyParser.isArea("ski-avoriaz-b83a"))
    assertFalse(NearbyParser.isArea("fr-hossegor-centrale"))
    assertEquals("Avoriaz", NearbyParser.areaName("ski-avoriaz-b83a"))
    assertEquals("La clusaz", NearbyParser.areaName("ski-la-clusaz-74f9"))
  }
}
