package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.BeachTide
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.AlertButton
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
import fr.auxfilsdesidees.vigie.ui.PageSentence
import fr.auxfilsdesidees.vigie.ui.PageWords
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.scene.DrawnBeach
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves
import fr.auxfilsdesidees.vigie.ui.scene.rememberDrawn
import java.util.Locale

/*
 * The Plages and Pistes tab, in the card of the head (the sketches chosen by the author on 28/11/2026): chips (« Autour »
 * and the beaches kept, or the ski areas), then « Autour » (the sea here, the beaches within 14 km, the wind and showers of
 * 24 hours), a beach (its tiles, its 24 hours, its 7 days with the UV) or an area (its sentence, top and foot, the avalanche
 * level at its heights and the bulletin, 24 hours at the top and at the foot with the 0 °C, 7 days at the top with the
 * snow). The hours and the days are the Accueil's columns ([drawHours], [drawDays]) with a line of their own under them. The
 * words are [NearbyBoard]'s; the sizes are the card's px in dp, the texts keep their size whatever the phone's font scale.
 */

/** A chip of the tab: its label, a star when it is kept, [more] a dashed chip that opens the list. */
data class NearbyChip(val label: String, val kept: Boolean = false, val more: Boolean = false)

/** The colour of a tone of [NearbyBoard] (and of the season's words). */
internal fun BoardPalette.nearbyTone(t: String?, tempC: Double? = null): Color =
  if (tempC != null) temperature(tempC)
  else
    when (t) {
      "green", "vert" -> green
      "yellow", "jaune" -> yellow
      "orange" -> orange
      "red", "rouge" -> red
      "rain" -> rain
      "t2" -> t2
      "t3" -> t3
      "sun" -> iconRoles["vs"] ?: yellow
      else -> windStep(t) ?: text
    }

private fun parts(list: List<NearbyBoard.Part>, pal: BoardPalette): AnnotatedString = buildAnnotatedString {
  list.forEach { p ->
    if (p.tone == null && p.tempC == null && !p.bold) append(p.text)
    else withStyle(SpanStyle(color = pal.nearbyTone(p.tone, p.tempC), fontWeight = FontWeight.Bold)) { append(p.text) }
  }
}

/** The chips, one row that wraps; the one shown in the green of the hour, a star before a kept one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyChips(chips: List<NearbyChip>, selected: Int, onSelect: (Int) -> Unit) {
  val pal = BoardPalette.current
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    chips.forEachIndexed { i, c ->
      val on = i == selected
      val shape = RoundedCornerShape(999.dp)
      val edge = if (on) pal.accent else pal.rule
      Row(
        Modifier.clip(shape)
          .background(if (on) pal.accent.copy(alpha = CHOSEN_VEIL) else Color.Transparent)
          .then(
            if (c.more) Modifier.drawBehind { drawRoundRect(edge, style = Stroke(1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * density, 3 * density))), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)) }
            else Modifier.border(1.5.dp, edge, shape)
          )
          .clickable { onSelect(i) }
          .semantics {
            role = Role.Tab
            this.selected = on
          }
          .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        if (c.kept) Icon(painterResource(R.drawable.ic_star), null, tint = pal.nearbyTone("sun"), modifier = Modifier.size(13.dp))
        Text(c.label, color = if (on) pal.chosenInk else if (c.more) pal.t3 else pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

/** The star of a beach or an area: full when kept; a touch keeps it or lets it go. */
@Composable
private fun Star(kept: Boolean, size: Int, onClick: () -> Unit, pal: BoardPalette) {
  val words = NearbyBoard.starLabel(kept)
  Box(Modifier.size((size + 16).dp).clip(RoundedCornerShape(999.dp)).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = words }, contentAlignment = Alignment.Center) {
    Icon(painterResource(if (kept) R.drawable.ic_star else R.drawable.ic_star_outline), null, tint = if (kept) pal.nearbyTone("sun") else pal.t3, modifier = Modifier.size(size.dp))
  }
}

/** A block's title: its name in capitals, then a note in small letters (« LA MER ICI · lue à Sainte-Anne à 13 h 10 »). */
@Composable
private fun Title(name: String, note: String, pal: BoardPalette) {
  Text(
    buildAnnotatedString {
      withStyle(SpanStyle(color = pal.t3, fontWeight = FontWeight.Bold, letterSpacing = 0.06.em)) { append(name.uppercase(NearbyBoard.upperLocale())) }
      if (note.isNotEmpty()) withStyle(SpanStyle(color = pal.t4, fontWeight = FontWeight.Medium, fontSize = fs(11f))) { append(" · $note") }
    },
    fontSize = fs(11f),
    maxLines = 2,
    overflow = TextOverflow.Ellipsis,
  )
}

/** A framed block (the card's tiles: a line of 1.5 px, corners of 12). */
@Composable
private fun Frame(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  val pal = BoardPalette.current
  Column(modifier.border(1.5.dp, pal.rule, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
}

/** A line of small values under columns, one under each (the UV, the snow, the 0 °C). */
@Composable
private fun UnderColumns(values: List<String>, colour: Color) {
  Row(Modifier.fillMaxWidth()) {
    values.forEach { Text(it, color = colour, fontSize = fs(11f), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f)) }
  }
}

/** 24 hours in the Accueil's columns, a title over them, [under] a line under each column. */
@Composable
private fun HoursColumns(title: String, note: String, p: PointNow, now: Long, w: Float, pal: BoardPalette, under: ((HomeBoard.HourSlot) -> String)? = null, underColour: Color = pal.t2) {
  val h = HomeBoard.hours(p, now, w) ?: return
  val measurer = rememberTextMeasurer()
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Title(title, note, pal)
    Canvas(Modifier.width(w.dp).height(hoursHeight(h.slots).dp)) { drawHours(measurer, h, p.utcOffsetS, w, pal) }
    if (under != null) UnderColumns(h.slots.map(under), underColour)
  }
}

/** 7 days in the Accueil's columns, [under] a line under each day. */
@Composable
private fun DaysColumns(title: String, note: String, p: PointNow, now: Long, w: Float, pal: BoardPalette, under: (String) -> String, underColour: Color) {
  val days = HomeBoard.days(p, now, 7).takeIf { it.size >= 2 } ?: return
  val measurer = rememberTextMeasurer()
  val curve = remember(p, now, days) { DayCurve.prepare(p, days, now) }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Title(title, note, pal)
    Canvas(Modifier.width(w.dp).height(daysHeight(days).dp)) { drawDays(measurer, days, w, pal, curve) }
    UnderColumns(days.map { under(it.date) }, underColour)
  }
}

@Composable
private fun Credit(text: String, pal: BoardPalette) {
  Text(text, color = pal.t4, fontSize = fs(11f), fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Status(text: String?, pal: BoardPalette) {
  if (text != null) Text(text, color = pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 8.dp))
}

/** The credit of the sea: the models its attribution names. */
private fun seaCredit(p: PointNow?, spot: SpotWaves = SpotWaves.None): String? {
  val a = listOfNotNull(p?.marine?.attribution, (spot as? SpotWaves.Known)?.attribution).joinToString()
  return listOfNotNull("Open-Meteo".takeIf { "Open-Meteo" in a }, "DWD".takeIf { "DWD" in a }, "Copernicus".takeIf { "Copernicus" in a }).takeIf { it.isNotEmpty() }?.joinToString(", ")
}

// ------------------------------------------------------------------------------------------------------------ Autour

/**
 * « Autour »: the sea and the sky of the place ([around], read with its sea; [aroundStatus] while it is not there), the
 * beaches of [beaches] within 14 km with where they are from the place ([lat], [lon]) and their star, the wind and the
 * showers of 24 hours. A place on a beach the app draws has its drawing first, with the [waves] of its nearest surf spot; the sea
 * read too long ago for that drawing is then left out of the words around it too. [showAll] opens the rest of the list. [calm]: the
 * nearest beach, where there is no sea to tell because it has none ([NearbyBoard.calmBeach]).
 */
@Composable
internal fun AroundBoardView(
  nearName: String,
  around: PointNow?,
  aroundStatus: String?,
  calm: NearBeach?,
  beaches: List<NearBeach>,
  lat: Double,
  lon: Double,
  kept: List<String>,
  showAll: Boolean,
  onShowAll: () -> Unit,
  onOpen: (NearBeach) -> Unit,
  onStar: (NearBeach) -> Unit,
  now: Long,
  waves: SpotWaves = SpotWaves.None,
  notes: List<String> = emptyList(),
) {
  val pal = BoardPalette.current
  ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
      val w = maxWidth.value
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val (drawn, undraw) = rememberDrawn(DrawnScenes.beachAt(lat, lon))
        val told = around?.let { NearbyBoard.beachShown(it, drawn != null, now) }
        val here = told?.point
        val sea = calm == null && told?.seaLeftOut != true
        Title(NearbyBoard.seaHereTitle(sea), around?.let { NearbyBoard.readNote(nearName, it.serverUtc, it.utcOffsetS, sea) } ?: "", pal)
        if (here == null) Status(aroundStatus, pal)
        else {
          ReadNotesLines(notes, pal)
          PageSentence(PageWords.sea(here.marine?.waveM, here.windKmh) ?: PageWords.nextHours(here, now))
          calm?.let { Text(NearbyBoard.calmNote(beaches, it, drawn?.let { d -> DrawnScenes.listed(d, beaches) }?.takeIf(NearBeach::tellsSea)), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.25.em) }
          drawn?.let { BeachDrawing(it, here, waves, now, w, pal, undraw) }
          val minis = NearbyBoard.seaAround(here, now)
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            minis.chunked(4).forEach { row ->
              Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { m ->
                  Column(
                    Modifier.weight(1f).fillMaxHeight().border(1.5.dp, pal.rule, RoundedCornerShape(12.dp)).padding(horizontal = 4.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                  ) {
                    Text(m.value, color = pal.nearbyTone(m.tone, m.tempC), fontSize = fs(18f), fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(m.label, color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                  }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
              }
            }
          }
        }
        if (beaches.isNotEmpty()) {
          Frame(Modifier.fillMaxWidth()) {
            Title(NearbyBoard.beachesWithinTitle(beaches.size), "", pal)
            val shown = if (showAll) beaches else beaches.take(10)
            shown.forEachIndexed { i, b ->
              Row(
                Modifier.fillMaxWidth().then(if (i > 0) Modifier.drawBehind { drawLine(pal.rule, Offset(0f, 0f), Offset(size.width, 0f), density) } else Modifier).clickable { onOpen(b) }.padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(Modifier.weight(1f)) {
                  Text(NearbyBoard.shortName(b.name), color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  Text(NearbyBoard.beachWhere(b.distanceKm, NearbyBoard.at(lat, lon, b.lat, b.lon), b.sea, b.openSea == true), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1)
                }
                Star(b.id in kept, 20, { onStar(b) }, pal)
              }
            }
            if (!showAll && beaches.size > 10) {
              Text(NearbyBoard.seeOthers(beaches.size - 10), color = pal.accent, fontSize = fs(15f), fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onShowAll).padding(vertical = 6.dp))
            }
          }
        }
        around?.let { HoursColumns(NearbyBoard.windShowersTitle(), "", it, now, w, pal) }
        Credit(NearbyBoard.aroundCredit(seaCredit(around, waves), around?.provider), pal)
        DetailsBoard.cloudCredit(around?.weatherAttribution)?.let { Credit(it, pal) }
      }
    }
  }
}

// --------------------------------------------------------------------------------------------------------- a beach

/**
 * A beach (kept, or opened from the list): its name, how far and where it is, its star; its tiles, its 24 hours and its
 * 7 days with the UV. [point] is its weather and sea read at the beach; [status] while it is not there. A beach the app draws has
 * its drawing before its tiles, with the [waves] of its nearest surf spot; its sea read too long ago for that drawing is then left out
 * of the page, as in « Autour ».
 */
@Composable
internal fun BeachBoardView(
  beach: NearBeach,
  where: String,
  kept: Boolean,
  onStar: () -> Unit,
  point: PointNow?,
  status: String?,
  tide: BeachTide?,
  quality: String?,
  now: Long,
  waves: SpotWaves = SpotWaves.None,
  notes: List<String> = emptyList(),
) {
  val pal = BoardPalette.current
  val (drawn, undraw) = rememberDrawn(DrawnScenes.beachListed(beach.lat, beach.lon))
  val told = point?.let { NearbyBoard.beachShown(it, drawn != null, now) }
  val here = told?.point
  ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
      val w = maxWidth.value
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(beach.name, color = pal.text, fontSize = fs(18f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val read = told?.let { NearbyBoard.beachReadNote(it.point.serverUtc, it.point.utcOffsetS, beach.tellsSea && !it.seaLeftOut) } ?: ""
            Text("$where$read", color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.25.em)
          }
          Star(kept, 26, onStar, pal)
        }
        if (here == null) Status(status, pal)
        else {
          ReadNotesLines(notes, pal)
          PageSentence(PageWords.sea(here.marine?.waveM, here.windKmh))
          drawn?.let { BeachDrawing(it, here, waves, now, w, pal, undraw) }
          Tiles(NearbyBoard.beachTiles(here, now, tide, quality), pal)
          HoursColumns(NearbyBoard.beachHoursTitle(), "", here, now, w, pal)
          val uvOf = here.days.associate { it.date to it.uvMax }
          DaysColumns(NearbyBoard.days7Title(), NearbyBoard.days7Note(), here, now, w, pal, { d -> uvOf[d]?.let { "UV ${HomeBoard.fmt(it)}" } ?: "" }, pal.orange)
          Credit(NearbyBoard.beachCredit(seaCredit(here, waves), here.provider, tide, quality != null), pal)
          DetailsBoard.cloudCredit(here.weatherAttribution)?.let { Credit(it, pal) }
        }
      }
    }
  }
}

/** The reads that failed, under the title, in the grey of the note of the Mer tab ([ReadNotes]). */
@Composable
internal fun ReadNotesLines(notes: List<String>, pal: BoardPalette) {
  if (notes.isEmpty()) return
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    notes.forEach { Text(it, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.25.em) }
  }
}

/** The tiles, three a row. */
@Composable
private fun Tiles(tiles: List<NearbyBoard.Tile>, pal: BoardPalette) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    tiles.chunked(3).forEach { row ->
      Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        row.forEach { t -> TileView(t, pal, Modifier.weight(1f).fillMaxHeight()) }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

/**
 * « À la plage », over the weather of a beach in the map's sheet: its next high and low waters, its waves, its water, its UV and
 * the class of its bathing water ([NearbyBoard.beachSheetTiles]), and their credit. Nothing while nothing of it is known. [drawn]:
 * the drawing of that beach, first, with its sea ([sea], [DrawnScenes.tellsSea]) and the [waves] of its nearest surf spot.
 */
@Composable
internal fun BeachPartView(
  point: PointNow,
  tide: BeachTide?,
  quality: String?,
  now: Long,
  drawn: DrawnBeach? = null,
  sea: Boolean = tide != null,
  waves: SpotWaves = SpotWaves.None,
) {
  val pal = BoardPalette.current
  val tiles = NearbyBoard.beachSheetTiles(point, now, tide, quality)
  val (place, undraw) = rememberDrawn(drawn)
  if (tiles.isEmpty() && place == null) return
  ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
      val w = maxWidth.value
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (place != null) BeachDrawing(place, NearbyBoard.withSea(point, sea), waves, now, w, pal, undraw)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          if (tiles.isNotEmpty()) {
            Title(NearbyBoard.atBeachTitle(), NearbyBoard.beachPartNote(point, tide), pal)
            Tiles(tiles, pal)
          }
          // The waves are told in the tiles with the tide, and by the drawing.
          val told = tide != null || (place != null && sea)
          val credit = NearbyBoard.beachPartCredit(seaCredit(point, waves).takeIf { told }, tide, quality != null)
          if (credit.isNotEmpty()) Credit(credit, pal)
        }
      }
    }
  }
}

@Composable
internal fun TileView(t: NearbyBoard.Tile, pal: BoardPalette, modifier: Modifier) {
  Column(modifier.border(1.5.dp, pal.rule, RoundedCornerShape(12.dp)).padding(horizontal = 9.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
    Text(t.key.uppercase(NearbyBoard.upperLocale()), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Bold, letterSpacing = 0.05.em, maxLines = 1, overflow = TextOverflow.Ellipsis)
    // A word too long for the tile (« Excellente », the class of a bathing water) gets smaller rather than cut.
    val size = fs(24f)
    BasicText(
      buildAnnotatedString {
        withStyle(SpanStyle(color = pal.nearbyTone(t.tone, t.tempC))) { append(t.value) }
        if (t.unit != null) withStyle(SpanStyle(color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)) { append(" ${t.unit}") }
      },
      style = LocalTextStyle.current.merge(TextStyle(fontSize = size, fontWeight = FontWeight.Bold)),
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      autoSize = TextAutoSize.StepBased(minFontSize = size * 0.5f, maxFontSize = size, stepSize = 0.5.sp),
    )
    if (t.detail.isNotEmpty()) {
      Text(tileDetail(t, pal), color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 1.2.em)
    }
  }
}

// ------------------------------------------------------------------------------------------------------- a ski area

/** The list of the areas around, opened by « + n autour »: one row each, its lifts and heights, its star. */
@Composable
fun AreasListView(areas: List<SkiArea>, kept: List<String>, onOpen: (SkiArea) -> Unit, onStar: (SkiArea) -> Unit) {
  val pal = BoardPalette.current
  Frame(Modifier.fillMaxWidth()) {
    Title(NearbyBoard.areasWithinTitle(areas.size), "", pal)
    areas.forEachIndexed { i, a ->
      Row(
        Modifier.fillMaxWidth().then(if (i > 0) Modifier.drawBehind { drawLine(pal.rule, Offset(0f, 0f), Offset(size.width, 0f), density) } else Modifier).clickable { onOpen(a) }.padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(Modifier.weight(1f)) {
          Text(NearbyBoard.shortName(a.name), color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(NearbyBoard.areaLine(a), color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Star(a.id in kept, 20, { onStar(a) }, pal)
      }
    }
  }
}

/**
 * The button of the fresh snow of an area (sketch F2 of the alerts, chosen by the author on 30/11/2026), under its sentence:
 * [thresholdCm] once its alert is on (null: none), [onClick] opens its sheet.
 */
class SnowButton(val thresholdCm: Int?, val onClick: () -> Unit)

/** F2: amber « Me prévenir de la neige fraîche », or outlined « Prévenu dès 15 cm de neige fraîche » once set. */
@Composable
private fun SnowAlertButton(b: SnowButton) {
  AlertButton(NearbyBoard.snowAlertLabel(b.thresholdCm), on = b.thresholdCm != null, onClick = b.onClick)
}

/**
 * A ski area: its name, lifts and heights, its star; the sentence; the top and the foot ([top], [foot], read at their
 * heights); the avalanche level on the area and the 0 °C; the bulletin ([bulletin], with its band of heights and the slopes
 * of its problems); 24 hours at the top, at the foot with the 0 °C, 7 days at the top with the snow. [snow]: the snow on the
 * ground from the foot to the top, under the tiles. [topFailed], [footFailed]: the last read of that end failed (its copy, if
 * any, stays shown), said under the section while that end is missing. [snowBelow]: the snow under the foot, read for the drawing of
 * the area alone. [snowWaiting]: [snow], or that one, is still being read for the first time.
 */
@Composable
fun SkiBoardView(
  area: SkiArea,
  kept: Boolean,
  onStar: () -> Unit,
  top: PointNow?,
  foot: PointNow?,
  status: String?,
  bulletin: AvalancheBulletin?,
  onBulletin: (String) -> Unit,
  now: Long,
  snowAlert: SnowButton? = null,
  snow: SnowDepth? = null,
  snowBelow: SnowDepth? = null,
  topFailed: Boolean = false,
  footFailed: Boolean = false,
  snowWaiting: Boolean = false,
  notes: List<String> = emptyList(),
) {
  val pal = BoardPalette.current
  val any = top ?: foot
  ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
      val w = maxWidth.value
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(NearbyBoard.shortName(area.name), color = pal.text, fontSize = fs(18f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(NearbyBoard.areaLine(area), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.25.em)
          }
          Star(kept, 26, onStar, pal)
        }
        if (any == null) {
          Status(status, pal)
          snowAlert?.let { SnowAlertButton(it) }
        } else {
          ReadNotesLines(notes, pal)
          SkiBody(area, top, foot, any, bulletin, onBulletin, now, w, pal, snowAlert, snow, snowBelow, topFailed, footFailed, snowWaiting)
        }
      }
    }
  }
}

@Composable
private fun SkiBody(
  area: SkiArea,
  top: PointNow?,
  foot: PointNow?,
  any: PointNow,
  bulletin: AvalancheBulletin?,
  onBulletin: (String) -> Unit,
  now: Long,
  w: Float,
  pal: BoardPalette,
  snowAlert: SnowButton?,
  snow: SnowDepth?,
  snowBelow: SnowDepth?,
  topFailed: Boolean,
  footFailed: Boolean,
  snowWaiting: Boolean,
) {
  val off = any.utcOffsetS
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val sentence = NearbyBoard.areaSentence(area, top, foot, bulletin, now, off)
        if (sentence.isNotEmpty()) Text(parts(sentence, pal), color = pal.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 1.35.em)
        snowAlert?.let { SnowAlertButton(it) }
        // The mountain in section (sketch B of the Montagne page): its tiles of the top and of the foot at the hour chosen take
        // the place of the two blocks of now, which stay where it cannot be drawn (no foot or no top to the area, or fewer than
        // two hours to put on its ribbon). Drawn as soon as one end is read, the other said as being read until it comes.
        val footM = area.footM
        val topM = area.topM
        val sectionHours = remember(top, foot, now) { MountainSection.hours(top, foot, now) }
        // An area the app draws has its drawing first, at the hour of the section; the weather is that of its village.
        val (mountain, undraw) = rememberDrawn(DrawnScenes.mountainOf(area.id))
        val drawing: (@Composable (MountainSection.Hour?, String) -> Unit)? =
          mountain?.let { place ->
            val deeper = DrawnScenes.askedBelow(area.id, footM, snow) != null
            ({ h, hour -> MountainDrawing(place, foot ?: any, foot != null, snow, snowBelow, deeper, snowWaiting, h, footM, topM, hour, now, w, pal, undraw) })
          }
        if (footM != null && topM != null && MountainSection.draws(sectionHours, footM, topM)) {
          val waiting = MountainSection.waiting(top != null, foot != null, topFailed, footFailed)
          MountainSectionView(area.id, footM, topM, sectionHours, any.utcOffsetS, bulletin, snow, now, w, pal, waiting, drawing)
        } else {
          drawing?.invoke(sectionHours.firstOrNull(), NearbyBoard.moment(now, off))
          Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeightBlock(NearbyBoard.heightTopTitle(area.topM), top, pal, Modifier.weight(1f).fillMaxHeight())
            if (foot != null && foot !== top) HeightBlock(NearbyBoard.heightBottomTitle(area.footM), foot, pal, Modifier.weight(1f).fillMaxHeight())
          }
        }
        val level = bulletin?.let { NearbyBoard.areaLevel(area, it) }?.takeIf { it in 1..5 }
        val iso = NearbyBoard.freezingNow(top, foot, now)
        if (level != null || iso != null) {
          Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (level != null) LevelBlock(level, bulletin!!, pal, Modifier.weight(1f).fillMaxHeight())
            if (iso != null) {
              Frame(Modifier.weight(1f).fillMaxHeight()) {
                Title(NearbyBoard.iso0Title(), "", pal)
                Text(iso.first, color = pal.text, fontSize = fs(24f), fontWeight = FontWeight.Bold, maxLines = 1)
                // What the temperatures say when the model's isotherm contradicted them, else the moment of the day.
                Text(iso.second ?: NearbyBoard.moment(now, off), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
              }
            }
          }
        }
        val displayBands = bulletin?.let(NearbyBoard::ratingBands).orEmpty()
        if (NearbyBoard.changesInTheDay(displayBands)) {
          Frame(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              displayBands.forEach { r ->
                Text(
                  parts(NearbyBoard.dayBandParts(r), pal),
                  color = pal.text,
                  fontSize = fs(13f),
                  fontWeight = FontWeight.Medium,
                  lineHeight = 1.3.em,
                )
              }
            }
          }
        }
        snow?.let { PlaceBoard.snow(it, now, off) }?.let { SnowBlock(it, pal) }
        if (bulletin != null) BulletinBlock(area, bulletin, now, off, onBulletin, pal)
        top?.let { HoursColumns(NearbyBoard.hoursTopTitle(), NearbyBoard.hoursTopNote(area.topM), it, now, w, pal) }
        foot?.takeIf { it !== top }?.let { f ->
          val hasIso = f.hours.any { it.freezingLevelM != null }
          HoursColumns(NearbyBoard.hoursBottomTitle(), NearbyBoard.hoursBottomNote(area.footM, hasIso), f, now, w, pal, if (hasIso) ({ s -> NearbyBoard.freezingKm(top, f, s.ts) ?: "" }) else null, pal.rain)
          // Under them, why an isotherm is not the model's (« ≈ », « < », « > »), when one is not.
          HomeBoard.hours(f, now, w)?.let { h -> NearbyBoard.isoNote(top, f, h.slots.map { it.ts }) }?.let {
            Text(it, color = pal.t4, fontSize = fs(11f), fontWeight = FontWeight.Medium, lineHeight = 1.35.em)
          }
        }
        top?.let { t ->
          val snowOf = t.days.associate { it.date to it.snowfallCm }
          DaysColumns(NearbyBoard.daysTopTitle(), NearbyBoard.daysTopNote(), t, now, w, pal, { d -> snowOf[d]?.let(NearbyBoard::freshSnowUnder) ?: "" }, pal.text)
        }
        Credit(NearbyBoard.skiCredit(bulletin?.attribution, PlaceBoard.snowCredit(snow), any.provider), pal)
        DetailsBoard.cloudCredit(any.weatherAttribution)?.let { Credit(it, pal) }
        AlertSources(pal)
  }
}

/**
 * The snow on the ground from the top down (the card's snowBlock): a line per height, a bar per level of the model on a fixed
 * scale (a dotted line per metre), the station that measured in blue, « pas de neige » where the model has none, the notes.
 */
@Composable
private fun SnowBlock(s: PlaceBoard.SnowPage, pal: BoardPalette) {
  val measurer = rememberTextMeasurer()
  val snowColour = pal.iconRoles["vg"] ?: pal.text
  val snowTitle = NearbyBoard.snowGroundTitle()
  val noSnow = NearbyBoard.noSnowLabel()
  Frame(Modifier.fillMaxWidth()) {
    Title(snowTitle, s.day, pal)
    val rowH = 26f
    val pad = 10f
    val labW = 66f
    val right = 92f
    val height = pad * 2 + rowH * (s.rows.size - 1)
    Canvas(Modifier.fillMaxWidth().height(height.dp).semantics { contentDescription = snowTitle }) {
      val k = density
      val wide = size.width / k
      fun x(cm: Double) = labW + (cm / s.scaleCm).toFloat() * (wide - labW - right)
      var m = 100
      while (m <= s.scaleCm) {
        drawLine(pal.rule, Offset(x(m.toDouble()) * k, (pad - 9) * k), Offset(x(m.toDouble()) * k, (height - pad + 9) * k), k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * k, 3 * k)))
        m += 100
      }
      s.rows.forEachIndexed { i, r ->
        val y = pad + i * rowH
        drawLine(pal.rule, Offset(labW * k, y * k), Offset((wide - 4) * k, y * k), k)
        textAt(measurer, r.elevation, labW - 8, y + 4f, 11f, if (r.measured) pal.rain else pal.t2, FontWeight.Medium, 1)
        if (r.depthCm > 0) {
          val col = if (r.measured) pal.rain else snowColour
          drawRoundRect(col, Offset(labW * k, (y - 7) * k), Size(maxOf(3f, x(r.depthCm) - labW) * k, 14 * k), androidx.compose.ui.geometry.CornerRadius(4 * k))
          textAt(measurer, r.words, x(r.depthCm) + 6, y + 4f, 12f, if (r.measured) pal.rain else pal.text, FontWeight.Bold, -1)
        } else if (r.measured) {
          drawCircle(pal.rain, 5 * k, Offset((labW + 6) * k, y * k))
          textAt(measurer, r.words, labW + 16, y + 4f, 12f, pal.rain, FontWeight.Bold, -1)
        } else {
          textAt(measurer, noSnow, labW + 4, y + 4f, 12f, pal.t4, FontWeight.Medium, -1)
        }
      }
    }
    Text(s.notes, color = pal.t4, fontSize = fs(11f), fontWeight = FontWeight.Medium, lineHeight = 1.35.em)
  }
}

@Composable
private fun HeightBlock(title: String, p: PointNow?, pal: BoardPalette, modifier: Modifier) {
  Frame(modifier) {
    Title(title, "", pal)
    if (p != null) HeightNow(p, pal)
  }
}

@Composable
private fun HeightNow(p: PointNow, pal: BoardPalette) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(Units.deg(p.tempC), color = pal.temperature(p.tempC), fontSize = fs(30f), fontWeight = FontWeight.Bold, maxLines = 1)
    val more = NearbyBoard.feelsWindLine(p.feelsLikeC, p.windKmh)
    // The feels-like in the colour of its temperature, as the card writes it (`tempSpan`).
    val feels = p.feelsLikeC
    val text = if (feels != null) coloured(more, Units.deg(feels), pal.temperature(feels)) else AnnotatedString(more)
    if (more.isNotEmpty()) Text(text, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, maxLines = 2)
  }
}

@Composable
private fun LevelBlock(level: Int, b: AvalancheBulletin, pal: BoardPalette, modifier: Modifier) {
  val col = pal.nearbyTone(HomeBoard.avalancheTone(level))
  Frame(modifier) {
    Title(NearbyBoard.avalanchesHereTitle(), "", pal)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Box(Modifier.size(36.dp).background(col, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        Text("$level", color = pal.onPill, fontSize = fs(18f), fontWeight = FontWeight.Bold)
      }
      Column(Modifier.weight(1f)) {
        Text(HomeBoard.avalancheWord(level, Lang.en), color = col, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(NearbyBoard.levelNote(level, b), color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 2, lineHeight = 1.2.em, overflow = TextOverflow.Ellipsis)
      }
    }
  }
}

/** The bulletin: who and when, the levels by height with the area's top and foot, the slopes of each problem, its words, the trend, the link. */
@Composable
private fun BulletinBlock(area: SkiArea, b: AvalancheBulletin, now: Long, offsetS: Int, onOpen: (String) -> Unit, pal: BoardPalette) {
  val measurer = rememberTextMeasurer()
  Frame(Modifier.fillMaxWidth()) {
    Title(NearbyBoard.bulletinTitle(b.region), "", pal)
    Text(NearbyBoard.bulletinLine(b, now, offsetS), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
    val displayBands = NearbyBoard.ratingBands(b)
    val dayChanges = NearbyBoard.changesInTheDay(displayBands)
    if (dayChanges) {
      Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        displayBands.forEach { r ->
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
              Modifier.size(width = 24.dp, height = 22.dp)
                .background(pal.nearbyTone(HomeBoard.avalancheTone(r.level)), RoundedCornerShape(6.dp)),
              contentAlignment = Alignment.Center,
            ) {
              Text("${r.level}", color = pal.onPill, fontSize = fs(13f), fontWeight = FontWeight.Bold)
            }
            Text(NearbyBoard.bandText(r), color = pal.text, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.3.em)
          }
        }
      }
      if (b.problems.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
          b.problems.take(3).forEach { p ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Rose(p.aspects, pal.orange, pal)
              Text(NearbyBoard.problem(p.type), color = pal.orange, fontSize = fs(13f), fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            }
          }
        }
      }
    } else {
      val drawBands = NearbyBoard.chartBands(b)
      Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (drawBands.isNotEmpty()) {
          val (lo, hi) = NearbyBoard.bandRange(area, b)
          Canvas(Modifier.weight(1f).height(160.dp)) {
            val k = density
            val h = size.height / k
            val x0 = size.width / k * 0.45f
            fun y(m: Int) = h - 4 - (m - lo).toFloat() / (hi - lo) * (h - 8)
            drawBands.forEach { r ->
              val a = maxOf(r.lowerM ?: lo, lo)
              val z = minOf(r.upperM ?: hi, hi)
              if (z <= a) return@forEach
              drawRect(pal.nearbyTone(HomeBoard.avalancheTone(r.level)), Offset(x0 * k, y(z) * k), Size(16 * k, (y(a) - y(z)) * k))
              textTop(measurer, "${r.level} ${HomeBoard.avalancheWord(r.level, Lang.en)}", x0 + 22, (y(a) + y(z)) / 2 - 7.5f, 12.5f, pal.text, FontWeight.Bold, -1)
            }
            NearbyBoard.threshold(b)?.takeIf { it in lo..hi }?.let { t -> textTop(measurer, NearbyBoard.metres(t), x0 - 6, y(t) - 7f, 11f, pal.t3, FontWeight.Medium, 1) }
            listOfNotNull(area.topM?.let { it to NearbyBoard.highShort() }, area.footM?.let { it to NearbyBoard.lowShort() }).forEach { (m, word) ->
              if (m !in lo..hi) return@forEach
              drawLine(pal.text, Offset((x0 - 4) * k, y(m) * k), Offset((x0 + 20) * k, y(m) * k), 2 * k)
              textTop(measurer, "$word ${NearbyBoard.metres(m)}", x0 - 8, y(m) - 7.5f, 11.5f, pal.text, FontWeight.Bold, 1)
            }
          }
        }
        if (b.problems.isNotEmpty()) {
          Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            b.problems.take(3).forEach { p ->
              Rose(p.aspects, pal.orange, pal)
              Text(NearbyBoard.problem(p.type), color = pal.orange, fontSize = fs(13f), fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            }
          }
        }
      }
    }
    listOfNotNull(b.activity, b.snowpack).forEach { Text(NearbyBoard.quote(it), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.3.em, modifier = Modifier.padding(bottom = 4.dp)) }
    NearbyBoard.trend(b, now, offsetS)?.let { (day, words) ->
      Text(
        buildAnnotatedString {
          withStyle(SpanStyle(color = pal.accent, fontWeight = FontWeight.Bold)) { append(day) }
          append("${NearbyBoard.trendColon()}$words")
        },
        color = pal.text,
        fontSize = fs(13f),
        fontWeight = FontWeight.Medium,
      )
    }
    b.url?.let { url -> Text(NearbyBoard.readFullBulletin(), color = pal.accent, fontSize = fs(15f), fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onOpen(url) }.padding(vertical = 4.dp)) }
  }
}

/** The slopes of a problem: eight sectors, those of [aspects] in [colour], N at the top and the four letters around. */
@Composable
private fun Rose(aspects: List<String>, colour: Color, pal: BoardPalette) {
  val measurer = rememberTextMeasurer()
  val order = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
  Canvas(Modifier.size(72.dp).semantics { contentDescription = aspects.joinToString(" ") }) {
    val k = density
    val c = Offset(size.width / 2, size.height / 2)
    val r = 26 * k
    order.forEachIndexed { i, a ->
      drawArc(
        if (a in aspects) colour else pal.text.copy(alpha = 0.08f),
        startAngle = i * 45f - 90f - 22.5f + 1.5f,
        sweepAngle = 42f,
        useCenter = true,
        topLeft = Offset(c.x - r, c.y - r),
        size = Size(2 * r, 2 * r),
      )
    }
    listOf("N" to 0f, "E" to 90f, "S" to 180f, NearbyBoard.roseWest() to 270f).forEach { (l, deg) ->
      val a = Math.toRadians((deg - 90).toDouble())
      val x = c.x / k + 32 * kotlin.math.cos(a).toFloat()
      val y = c.y / k + 32 * kotlin.math.sin(a).toFloat()
      textTop(measurer, l, x, y - 6f, 9.5f, pal.t3, FontWeight.Bold, 0)
    }
  }
}

/**
 * The line under the value of a tile of a beach kept or of a ski area: the feels-like written there in the colour of its temperature,
 * as the card writes it (`tempSpan`), the gust in the one of its step ([Step.Gust]); the words around, and a gust under the first
 * step, in the ink of the line.
 */
internal fun tileDetail(t: NearbyBoard.Tile, pal: BoardPalette): AnnotatedString =
  t.detailTempC?.let { coloured(t.detail, Units.deg(it), pal.temperature(it)) }
    ?: t.detailGustKmh?.let { g -> pal.stripTone(Step.Gust, g)?.let { coloured(t.detail, Units.windFigure(g), it) } }
    ?: AnnotatedString(t.detail)
