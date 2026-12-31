package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.scene.DrawnMountain
import fr.auxfilsdesidees.vigie.ui.scene.DrawnPlace
import fr.auxfilsdesidees.vigie.ui.scene.DrawnSceneView
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.MountainKinds
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves

/**
 * The mountain of a ski area as its village sees it, at the hour [h] of its section (in words, [hour]; null: none is forecast), under
 * the sky of [p], the foot of the area ([atFoot]) or its top until the foot is read, with what the page says falls at the foot and what
 * it says falls on the summits alone (between [footM] and [topM]), and with the snow the model gives, once it is read ([snowWaiting]);
 * [below]: that under the foot of the area, where it was to be read ([deeper], [DrawnScenes.askedBelow]).
 * A mountain that stands for the area ([MountainKinds]) names no village, and has the altitudes brought to its own.
 */
@Composable
internal fun MountainDrawing(
  place: DrawnPlace,
  p: PointNow,
  atFoot: Boolean,
  snow: SnowDepth?,
  below: SnowDepth?,
  deeper: Boolean,
  snowWaiting: Boolean,
  h: MountainSection.Hour?,
  footM: Int?,
  topM: Int?,
  hour: String,
  now: Long,
  w: Float,
  pal: BoardPalette,
  onFailed: () -> Unit,
) {
  val off = p.utcOffsetS
  val villageM = (place as? DrawnMountain)?.villageM
  val ask =
    if (snowWaiting) null
    else
      SceneAsk(DrawnScenes.instant(h?.ts ?: now, now), off, DrawnScenes.mountainWeather(p, h, atFoot, footM, topM, villageM, now), snowFromM = DrawnScenes.snowFromM(snow, below))
        .let { MountainKinds.onto(place, footM, topM, it) }
  val line =
    if (snowWaiting) null else DrawnScenes.snowLine(place, snow, below, deeper, MountainSection.groundDate(snow?.modelDate, now, off))
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    SectionHeader(place.subject, pal) { Text(hour, color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1) }
    DrawnSceneView(place, ask, "$hour · ${DrawnScenes.mountainWords(h, atFoot)}", line, w, pal, onFailed)
  }
}

/**
 * A beach at an hour of its own ribbon: its drawing under the weather and the sea of [p] and the waves [spot] forecasts, the 72 hours
 * a finger goes through, and the words of the one chosen.
 */
@Composable
internal fun BeachDrawing(place: DrawnPlace, p: PointNow, spot: SpotWaves, now: Long, w: Float, pal: BoardPalette, onFailed: () -> Unit) {
  val off = p.utcOffsetS
  // Rain or snow by the code alone, as in the words and in the drawing: the rule of the cold of a mountain is not that of a beach.
  val hours = remember(p, now) { MountainSection.hours(p, null, now).map { it.copy(topC = null) } }
  // The bars do not depend on heights: none here.
  val ribbon = remember(hours, now, off, w, Lang.en) { MountainSection.ribbon(hours, now, off, 0, 0, w) }
  var chosen by rememberSaveable(place) { mutableStateOf<Long?>(null) }
  val index = ribbon?.let { SeaBoard.ribbonIndex(it.hours, chosen) } ?: 0
  val ts = hours.getOrNull(index)?.ts ?: now
  val waves = DrawnScenes.wavesAt(p, ts, now, spot)
  val ask = SceneAsk(DrawnScenes.instant(ts, now), off, DrawnScenes.weatherAt(p, ts, now), waveM = waves?.heightM, periodS = waves?.periodS)
  val line = DrawnScenes.beachLine(p, ts, now, spot)
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    SectionHeader(place.subject, pal) {}
    val hour = ribbon?.let { SeaBoard.ribbonLabel(it.hours, index, now, off) } ?: HomeBoard.hm(now, off)
    DrawnSceneView(place, ask, "$hour · $line", null, w, pal, onFailed)
    if (ribbon != null) SectionRibbon(ribbon, index, hour, pal) { chosen = if (it <= 0) null else ribbon.hours[it] }
    // Under the ribbon and on two lines whatever they say: nothing moves under the finger that slides over the hours.
    Text(line, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, minLines = 2)
  }
}

/**
 * A surf spot on a beach the app draws, over the ribbon of its page: its drawing at the hour chosen there ([at], [hour] its words), under
 * the sky and the sea the page says for that hour.
 */
@Composable
internal fun SpotDrawing(place: DrawnPlace, beach: Beach, at: Long, hour: String, now: Long, offsetS: Int, w: Float, pal: BoardPalette, onFailed: () -> Unit) {
  val ask = DrawnScenes.spotAsk(beach, at, now, offsetS)
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    SectionHeader(place.subject, pal) {}
    DrawnSceneView(place, ask, hour, DrawnScenes.spotLine(ask), w, pal, onFailed)
  }
}
