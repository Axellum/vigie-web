package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.ui.CoverAnswer
import fr.auxfilsdesidees.vigie.ui.CoverChips
import fr.auxfilsdesidees.vigie.ui.CoverFigures
import fr.auxfilsdesidees.vigie.ui.Cover
import fr.auxfilsdesidees.vigie.ui.CoverPage
import fr.auxfilsdesidees.vigie.ui.CoverSize
import fr.auxfilsdesidees.vigie.ui.CoverWeatherView
import fr.auxfilsdesidees.vigie.ui.GoWords
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.scene.BeachOfKind
import fr.auxfilsdesidees.vigie.ui.scene.DrawingCredit
import fr.auxfilsdesidees.vigie.ui.scene.DrawnPlace
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.ScenePicture

/** The answer of « J'y vais ou pas ? » on a cover: its [words], and the same in one sentence; [saysDanger]: they tell the danger of avalanche. */
internal class CoverGo(val words: GoWords, val spoken: String, val saysDanger: Boolean = false) {
  /** The danger alone, « Avalanches : 3 sur 5, surtout hors des pistes », without the answer; null where it tells none. */
  fun danger(): CoverGo? {
    val said = words.line?.takeIf { saysDanger } ?: return null
    return CoverGo(GoWords("", said, words.more), listOfNotNull(said, words.more).joinToString(". ") + ".", true)
  }
}

/**
 * The Sea page under its cover: the drawing of the beach shown ([place]) at the top of the page, with the [head] of every page over it (given the
 * words of the hour chosen, null: now), the beaches, the weather, the answer ([go], now only) and three figures ([SeaCover]); then, in the card, what [SeaBoardView] has under its drawing, less what the cover says. The one cursor of the ribbon moves both.
 * [name], over the picture, with [where] it is from the place (null for a followed spot). [foot]: what ends the card.
 */
@Composable
internal fun SeaCoverPage(
  size: CoverSize,
  place: DrawnPlace,
  onFailed: () -> Unit,
  beach: Beach,
  name: String,
  where: String?,
  tabs: List<String>,
  selected: Int,
  onSelect: (Int) -> Unit,
  star: BeachStar?,
  go: CoverGo?,
  note: String?,
  now: Long,
  offsetS: Int,
  bells: SlotBells?,
  table: Boolean,
  onHours: (() -> Unit)?,
  head: @Composable (hour: String?) -> Unit,
  foot: @Composable ColumnScope.() -> Unit,
) {
  val pal = BoardPalette.current
  var asked by rememberSaveable { mutableStateOf("plage") }
  val surf = beach.listed == null
  val tab = if (asked == "surf" && !surf) "plage" else asked
  // Kept with the unit of the settings it was chosen under, as on the page without a cover.
  var speeds by rememberSaveable { mutableStateOf("") }
  val knots = if (speeds.startsWith("${Units.wind.key}:")) speeds.endsWith(":kn") else Units.wind == WindUnit.Kn
  var chosen by rememberSaveable(beach.spot.id) { mutableStateOf<Long?>(null) }
  val hours = remember(beach, now, offsetS) { SeaBoard.ribbonHours(beach, now) }
  val index = if (hours.isEmpty()) 0 else SeaBoard.ribbonIndex(hours, chosen)
  val at = if (hours.isEmpty()) now else SeaBoard.ribbonTime(hours, index, now)
  val future = at != now
  val label = if (hours.isEmpty()) HomeBoard.hm(now, offsetS) else SeaBoard.ribbonLabel(hours, index, now, offsetS)
  val ask = DrawnScenes.spotAsk(beach, at, now, offsetS)
  val weather = remember(beach, at, future, Lang.en, Units.temp, Units.wind, Units.height) { SeaCover.weather(beach, at, future) }
  val figures = remember(beach, at, offsetS, Lang.en, Units.temp, Units.wind, Units.height) { SeaCover.figures(beach, at, offsetS) }
  val lat = beach.spot.lat ?: 0.0
  val lon = beach.spot.lon ?: 0.0
  CoverPage(
    size,
    veil = Cover.veil(ask, lat, lon, mountain = false),
    picture = { h, room -> ScenePicture(place, ask, DrawnScenes.aria(place, label), size.w, h, pal, RectangleShape, onFailed, room) },
    words = {
      head(label.takeIf { future })
      if (note != null) Text(note, fontSize = fs(13f), fontWeight = FontWeight.Medium)
      if (tabs.size > 1 || star != null) {
        Spacer(Modifier.height(8.dp))
        CoverChips(tabs, selected, star, onSelect)
      }
      Column(Modifier.padding(top = 10.dp).semantics(mergeDescendants = true) { heading() }) {
        Text(name, fontSize = fs(24f), lineHeight = fs(28f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (where != null) Text(where, fontSize = fs(13f), fontWeight = FontWeight.Medium)
      }
    },
    weather = { CoverWeatherView(weather) },
    answer = go?.takeIf { !future }?.let { { CoverAnswer(it.words, it.spoken) } },
    figures = { CoverFigures(figures) },
  ) {
    ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
      BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth.value
        val windUnit = if (tab == "wind") SeaWind.unit(knots) else Units.windUnit()
        val ribbon = remember(beach, now, offsetS, w, windUnit, Lang.en) { SeaBoard.ribbon(beach, now, offsetS, w, false, windUnit) }
        val choose = { i: Int -> chosen = if (i <= 0) null else ribbon?.hours?.getOrNull(i) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          // What the picture is not, right under it: that beach, a sea drawn calm for want of its waves.
          listOfNotNull(DrawnScenes.reliefCredit(place).takeIf { place is BeachOfKind }, DrawnScenes.spotLine(ask), beach.listed?.waves).forEach {
            Text(it, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium)
          }
          SeaTabsView(tab, pal, surf) { asked = it }
          if (ribbon != null) RibbonView(ribbon, index, label, false, pal, onHours.takeIf { tab == "plage" }, choose)
          if (tab == "plage" && table && ribbon != null) SeaScene.table(beach, ribbon.hours, index, w, offsetS, now, false)?.let { HoursTableView(it, pal, choose) }
          SeaTabBody(tab, beach, at, now, offsetS, ribbon, index, table, knots, w, false, pal, bells, { speeds = "${Units.wind.key}:${if (it) "kn" else "other"}" }, choose, SeaCover.more(beach, at, future, figures))
          Column {
            if (place !is BeachOfKind) DrawingCredit(place, pal)
            SeaCredits(beach, tab, pal)
          }
        }
      }
    }
    foot()
  }
}
