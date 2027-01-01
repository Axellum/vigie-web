package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.SnowSide
import fr.auxfilsdesidees.vigie.ui.Cover
import fr.auxfilsdesidees.vigie.ui.CoverAnswer
import fr.auxfilsdesidees.vigie.ui.CoverChips
import fr.auxfilsdesidees.vigie.ui.CoverFigures
import fr.auxfilsdesidees.vigie.ui.CoverPage
import fr.auxfilsdesidees.vigie.ui.CoverSize
import fr.auxfilsdesidees.vigie.ui.CoverWeatherView
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.scene.DrawnMountain
import fr.auxfilsdesidees.vigie.ui.scene.DrawingCredit
import fr.auxfilsdesidees.vigie.ui.scene.DrawnPlace
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.MountainKinds
import fr.auxfilsdesidees.vigie.ui.scene.MountainOfKind
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.ScenePicture

/** The reads of a ski area for its cover, as [SkiBoardView] has them: [top] is there, with two hours at least of its section ([hours]). */
internal class SkiReads(
  val top: PointNow,
  val foot: PointNow?,
  val hours: List<MountainSection.Hour>,
  val bulletin: AvalancheBulletin?,
  val snow: SnowDepth?,
  val snowBelow: SnowDepth?,
  val snowWaiting: Boolean,
  val footFailed: Boolean,
  val notes: List<String>,
  /** The snow on slopes, for an area with its runs; empty until it is read. */
  val sides: List<SnowSide> = emptyList(),
  val bulletinWaiting: Boolean = false,
  val bulletinFailed: Boolean = false,
)

/**
 * The page of a ski area under its cover, as [SeaCoverPage] for a beach: its drawing at the top of the page with the [head], the areas ([chips]), the
 * weather, the answer ([go]) and three figures ([SkiCover]); then in the card its alert, the ribbon, the rest of the hour, the
 * section, folded, and what [SkiBoardView] has under it.
 */
@Composable
internal fun SkiCoverPage(
  size: CoverSize,
  place: DrawnPlace,
  onFailed: () -> Unit,
  area: SkiArea,
  footM: Int,
  topM: Int,
  reads: SkiReads,
  chips: List<String>,
  selected: Int,
  onSelect: (Int) -> Unit,
  star: BeachStar,
  go: CoverGo?,
  now: Long,
  snowAlert: SnowButton?,
  onBulletin: (String) -> Unit,
  head: @Composable (hour: String?) -> Unit,
) {
  val pal = BoardPalette.current
  val top = reads.top
  val foot = reads.foot
  val snow = reads.snow
  val any = foot ?: top
  val off = top.utcOffsetS
  var chosen by rememberSaveable(area.id) { mutableStateOf<Long?>(null) }
  val index = remember(reads.hours, now, chosen) { SeaBoard.ribbonIndex(MountainSection.ribbonHours(reads.hours, now), chosen) }
  val h = reads.hours[index]
  val future = index > 0
  val villageM = (place as? DrawnMountain)?.villageM
  val fromM = DrawnScenes.snowFromM(snow, reads.snowBelow)
  val ask =
    if (reads.snowWaiting) null
    else SceneAsk(DrawnScenes.instant(h.ts, now), off, DrawnScenes.mountainWeather(any, h, foot != null, footM, topM, villageM, now), snowFromM = fromM).let { MountainKinds.onto(place, footM, topM, it) }
  val said = remember(reads.hours, index, top, foot, Lang.en, Units.temp) { SkiCover.weather(h, top, foot, future) }
  val figures = remember(reads.hours, index, top, snow, now, Lang.en, Units.wind) { SkiCover.figures(h, top, snow, now, off) }
  // The answer is for now; the danger of the day it told, which the sentence left to it, stays at the hours its bulletin holds.
  val told = go?.let { g -> if (!future) g else g.danger()?.takeIf { reads.bulletin?.let { MountainSection.bulletinUntil(it, h.ts, now, off) } == null } }
  CoverPage(
    size,
    veil = ask?.let { Cover.veil(it, area.lat, area.lon, mountain = true) } ?: Cover.WAITING_VEIL,
    picture = { high, room ->
      ScenePicture(place, ask, DrawnScenes.aria(place, "${MountainSection.whenLabel(h, now, off)} · ${DrawnScenes.mountainWords(h, foot != null)}"), size.w, high, pal, RectangleShape, onFailed, room)
    },
    words = {
      head(if (future) MountainSection.whenLabel(h, now, off) else null)
      reads.notes.forEach { Text(it, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
      Spacer(Modifier.height(8.dp))
      CoverChips(chips, selected, star, onSelect)
    },
    weather = { CoverWeatherView(said) },
    answer = told?.let { { CoverAnswer(it.words, it.spoken) } },
    figures = { CoverFigures(figures) },
  ) {
    ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
      BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth.value
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          // What the drawing is not, right under it: that mountain, a snow it cannot show.
          listOfNotNull(
              DrawnScenes.reliefCredit(place).takeIf { place is MountainOfKind },
              DrawnScenes.snowLine(place, snow, reads.snowBelow, DrawnScenes.askedBelow(area.id, footM, snow) != null, null).takeIf { fromM == null && !reads.snowWaiting },
            )
            .forEach { Text(it, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
          // The same at every hour of the ribbon, which must not move under the finger.
          val sentence = NearbyBoard.areaSentence(area, top, foot, reads.bulletin.takeIf { told?.saysDanger != true }, now, off, covered = true)
          if (sentence.isNotEmpty()) Text(parts(sentence, pal), color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Medium, lineHeight = 1.35.em)
          snowAlert?.let { SnowAlertButton(it) }
          val waiting = MountainSection.waiting(true, foot != null, false, reads.footFailed)
          val under = SectionCover(chosen, { chosen = it }) { hour ->
            TilesView(w, pal) { SkiCover.tiles(hour, area, snow, fromM, now, off, figures) }
            Text(NearbyBoard.areaRest(area), color = pal.t3, fontSize = fs(12f), fontWeight = FontWeight.Medium)
          }
          MountainSectionView(area.id, footM, topM, reads.hours, off, reads.bulletin, snow, now, w, pal, waiting, cover = under)
          SkiRest(area, top, foot, any, reads.bulletin, onBulletin, now, w, pal, snow, reads.hours)
          if (place !is MountainOfKind) DrawingCredit(place, pal)
        }
      }
    }
  }
}
