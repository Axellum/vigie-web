package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.ui.PageSentence
import fr.auxfilsdesidees.vigie.ui.PageWords
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.chosenMark
import fr.auxfilsdesidees.vigie.ui.hourRing
import fr.auxfilsdesidees.vigie.ui.scene.BeachKinds
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.rememberDrawn
import fr.auxfilsdesidees.vigie.ui.smoothPath
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import fr.auxfilsdesidees.vigie.ui.windArrow
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The Sea page of the Home Assistant card, drawn natively in its narrow layout (one column), under the head of the app's card:
 * a tab per followed spot ([tabs], when there are two or more), then for the beach shown its name with the tide and the
 * water, the ribbon of its 72 hours with its one cursor (a finger on it, its arrows or « Maintenant »), the six tiles at the
 * hour chosen, the activities hour by hour and who the values are from. Without its [beach] yet: its [name] and [status] (« Chargement… », or why it is not there). [note]: a line under
 * the name when the beach shown is an old copy. The logic is [SeaBoard]'s; the sizes are the card's px in dp, the texts keep
 * their size whatever the phone's font scale, with the card's « normal » line height (its `.pile`). [named] false: the beach's name is not
 * written, its sheet on the sea map already says it. [star]: the star of the beach shown, in its tab (the tabs show then even
 * for one beach). A spot on a beach the app draws has its drawing first, the ribbon under it. The tiles of the waves and the
 * swell open what the sea is made of in place of the activities, at their height. [under]: a line under the sentence of the beach, what
 * its pill says on the sea map. The Plage and Vent tabs have their table of the hours only with [table], a setting; [onHours] opens the
 * Heures page from the title of the ribbon of the Plage tab. [scene] false: no sea is drawn, the beach is that of a lake.
 */
@Composable
fun SeaBoardView(
  tabs: List<String>,
  selected: Int,
  onSelect: (Int) -> Unit,
  name: String,
  beach: Beach?,
  status: String?,
  note: String?,
  now: Long,
  offsetS: Int,
  modifier: Modifier = Modifier,
  named: Boolean = true,
  bells: SlotBells? = null,
  star: BeachStar? = null,
  under: (@Composable () -> Unit)? = null,
  table: Boolean = false,
  onHours: (() -> Unit)? = null,
  scene: Boolean = true,
) {
  val pal = BoardPalette.current
  var asked by rememberSaveable { mutableStateOf("plage") }
  val surf = beach?.listed == null
  val tab = if (asked == "surf" && !surf) "plage" else asked
  // Kept with the unit of the settings it was chosen under: once that one changes, the switch follows it again.
  var speeds by rememberSaveable { mutableStateOf("") }
  val knots = if (speeds.startsWith("${Units.wind.key}:")) speeds.endsWith(":kn") else Units.wind == WindUnit.Kn
  ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
      val w = maxWidth.value
      Column {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          if (tabs.size > 1 || star != null) BeachTabs(tabs, selected, onSelect, pal, star)
          if (beach == null) {
            if (named) HeadView(SeaBoard.Head(name, null, null), pal)
            if (note != null) Text(note, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium)
            if (status != null) Text(status, color = pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 8.dp))
          } else {
            // The one cursor of the ribbon: the hour chosen (null: now), kept as its time so that it stays on its hour.
            var chosen by rememberSaveable(beach.spot.id) { mutableStateOf<Long?>(null) }
            val wide = w >= 600f
            // On the Wind tab in the unit chosen there, as its tiles.
            val windUnit = if (tab == "wind") SeaWind.unit(knots) else Units.windUnit()
            val ribbon = remember(beach, now, offsetS, w, windUnit, Lang.en) { SeaBoard.ribbon(beach, now, offsetS, w, wide, windUnit) }
            val index = ribbon?.let { SeaBoard.ribbonIndex(it.hours, chosen) } ?: 0
            val at = ribbon?.let { SeaBoard.ribbonTime(it.hours, index, now) } ?: now
            // At the hour chosen, as the scene and the tiles; in knots on the page of the wind when they are chosen.
            PageSentence(PageWords.sea(SeaScene.seaAt(beach, at)?.waveM, SeaScene.windAt(beach, at), knots.takeIf { tab == "wind" }))
            under?.invoke()
            // The tab of the beach, above its head as in the card: Plage, Surf or Vent, the same for every beach.
            SeaTabsView(tab, pal, surf) { asked = it }
            HeadView(SeaBoard.head(beach, name, now, offsetS), pal, named)
            if (note != null) Text(note, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium)
            val choose = { i: Int -> chosen = if (i <= 0 || ribbon == null) null else ribbon.hours[i] }
            val label = ribbon?.let { SeaBoard.ribbonLabel(it.hours, index, now, offsetS) }
            val (drawn, undraw) = rememberDrawn(if (tab == "plage") DrawnScenes.beachOf(beach.spot) ?: BeachKinds.of(beach.spot) else null)
            if (drawn != null) {
              SpotDrawing(drawn, beach, at, label ?: HomeBoard.hm(now, offsetS), now, offsetS, w, pal, undraw)
            } else if (tab == "plage" && scene) {
              // The living scene at the hour chosen.
              val words = remember(beach, at, at != now, Lang.en) { SeaScene.words(beach, at, at != now) }
              SceneView(remember(beach, at) { SeaScene.moment(beach, at) }, SeaScene.tideWord(SeaScene.tideAt(beach, at)), SeaScene.aria(words), w, at)
            }
            // Right under the picture: the finger that slides over the hours does not hide it.
            if (ribbon != null && label != null) RibbonView(ribbon, index, label, wide, pal, onHours.takeIf { tab == "plage" }, choose)
            if (tab == "plage") {
              // An hour chosen that becomes the one under way keeps its time, on the very minute: whether it is now is a key too.
              remember(beach, at, at != now, drawn != null, Lang.en) { SeaScene.line(beach, at, at != now, drawn != null) }?.let { SeaLineView(it, w, wide, pal) }
              // The hours around the hour chosen, the card's table, for who asked for it; a touch on one chooses it.
              if (table && ribbon != null) SeaScene.table(beach, ribbon.hours, index, w, offsetS, now, wide)?.let { HoursTableView(it, pal, choose) }
            }
            SeaTabBody(tab, beach, at, now, offsetS, ribbon, index, table, knots, w, wide, pal, bells, { speeds = "${Units.wind.key}:${if (it) "kn" else "other"}" }, choose)
          }
        }
        SeaCredits(beach, tab, pal)
      }
    }
  }
}

/**
 * What a tab of the beach has under its ribbon, at the hour chosen ([at], the [index] of the [ribbon]): the page of the surf, that of the wind, or
 * the tiles and the activities; [covered]: the tiles in the place of what a cover says ([SeaBoard.tiles]).
 */
@Composable
internal fun SeaTabBody(
  tab: String,
  beach: Beach,
  at: Long,
  now: Long,
  offsetS: Int,
  ribbon: SeaBoard.Ribbon?,
  index: Int,
  table: Boolean,
  knots: Boolean,
  w: Float,
  wide: Boolean,
  pal: BoardPalette,
  bells: SlotBells?,
  onKnots: (Boolean) -> Unit,
  choose: (Int) -> Unit,
  covered: List<SeaBoard.Tile>? = null,
) {
  when (tab) {
    "surf" -> {
      // The profile of the floor chosen (null: the card's choice), for this beach.
      var profile by rememberSaveable(beach.spot.id) { mutableStateOf<Int?>(null) }
      val page = remember(beach, at, now, offsetS, profile, Lang.en) { SeaSurf.page(beach, at, now, offsetS, profile) }
      var detail by rememberSaveable(beach.spot.id) { mutableStateOf(false) }
      // In words: the round is the one of the head of the tab, unless the way the beach faces, and so that round, is not known.
      val made = SeaBoard.parts(beach, at, offsetS)
      SurfView(page, null, w, wide, pal, detail, { detail = it }, { made?.let { PartsView(it, pal, round = page.partsRound) } }) { profile = it }
    }
    "wind" -> {
      val page = remember(beach, at, knots, Lang.en) { SeaWind.page(beach, at, knots) }
      val figures = if (table && ribbon != null) remember(beach, ribbon.hours, index, w, offsetS, now, knots, Lang.en) { SeaWind.table(beach, ribbon.hours, index, w, offsetS, now, knots) } else null
      WindView(page, figures, knots, w, pal, null, onKnots, choose)
    }
    else -> {
      // What the sea is made of stands in for the activities, at the height of their rows at least, when a tile asks for it.
      val parts = SeaBoard.parts(beach, at, offsetS)
      var open by rememberSaveable(beach.spot.id) { mutableStateOf(false) }
      TilesView(w, pal, open && parts != null, { open = !open }) { level -> SeaBoard.tiles(beach, at, offsetS, level, parts != null, covered) }
      if (open && parts != null) PartsView(parts, pal, SeaBoard.partsHeight(beach)) { open = false }
      else SeaBoard.activities(beach, now, offsetS).takeIf { it.isNotEmpty() }?.let { ActivitiesView(it, SeaBoard.ticks(now, offsetS), w, pal, bells) }
    }
  }
}

@Composable
internal fun SeaCredits(beach: Beach?, tab: String, pal: BoardPalette) {
  beach?.listed?.let { listed ->
    AlertSources(pal, SeaBoard.providers(beach), listOfNotNull(listed.credit, DetailsBoard.cloudCredit(beach.weather?.credit)).joinToString("\n"))
    return
  }
  // On the Plage tab, who the values are from is one line that unfolds.
  val folded = beach?.takeIf { tab == "plage" }
  listOfNotNull(beach?.takeIf { folded == null }?.let { SeaBoard.credits(it, floor = tab == "surf") }, DetailsBoard.cloudCredit(beach?.weather?.credit)).forEach {
    Text(it, color = pal.t4, fontSize = fs(13f), fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
  }
  AlertSources(pal, folded?.let(SeaBoard::providers), folded?.let { SeaBoard.credits(it) })
}

/** The colour of a tone of [SeaBoard]. */
internal fun BoardPalette.toneOf(tone: String?): Color =
  when (tone) {
    "t2" -> t2
    "t3" -> t3
    "t4" -> t4
    "green" -> green
    "yellow" -> yellow
    "orange" -> orange
    "red" -> red
    "wind" -> wind
    "rain" -> rain
    "night" -> glowNight
    "accent" -> accent
    "sun" -> iconRoles.getValue("vs")
    else -> windStep(tone) ?: text
  }

private fun parts(list: List<SeaBoard.Part>, pal: BoardPalette): AnnotatedString = buildAnnotatedString {
  list.forEach { p ->
    if (p.tone == null && !p.bold) append(p.text)
    else withStyle(SpanStyle(color = if (p.tone != null) tileInk(pal, p.tone) else Color.Unspecified, fontWeight = if (p.bold) FontWeight.Bold else null)) { append(p.text) }
  }
}

/**
 * The colour of a tone in a tile: the card's, made to read at 4.5 to 1 on each ground of the theme where it does not (the gold
 * of the sun and the green of « Clair » on white, the red of « Ciel Vigie »).
 */
internal fun tileInk(pal: BoardPalette, tone: String?): Color = TempScale.readableOn(pal.toneOf(tone), pal.grounds)

// ---------------------------------------------------------------------------------------------------- tabs and head

/** The star of the beach shown, in its tab: full and gold when [on]; [label] is what a screen reader says. */
class BeachStar(val on: Boolean, val label: String, val onClick: () -> Unit)

/**
 * The beaches of the page, one chip each, the one shown in the green of the hour (the card's `.schs`). With [star], the tab of
 * the one shown carries it: one pill of two buttons, as high as the other tabs (the card's `.schx`, sketch B « dans l'onglet »).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BeachTabs(tabs: List<String>, selected: Int, onSelect: (Int) -> Unit, pal: BoardPalette, star: BeachStar? = null) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    tabs.forEachIndexed { i, label ->
      val on = i == selected
      val shape = RoundedCornerShape(999.dp)
      if (on && star != null) {
        StarredTab(label, star, pal) { onSelect(i) }
        return@forEachIndexed
      }
      Box(
        Modifier.chosenMark(on, shape)
          .clickable { onSelect(i) }
          .semantics {
            role = Role.Tab
            this.selected = on
          }
          .padding(horizontal = 13.dp, vertical = 5.dp)
      ) {
        Text(label, color = if (on) pal.chosenInk else pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1)
      }
    }
  }
}

@Composable
private fun StarredTab(label: String, star: BeachStar, pal: BoardPalette, onSelect: () -> Unit) {
  val shape = RoundedCornerShape(999.dp)
  Row(
    Modifier.height(IntrinsicSize.Min).chosenMark(true, shape),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      Modifier.clickable(onClick = onSelect)
        .semantics {
          role = Role.Tab
          selected = true
        }
        .padding(start = 13.dp, end = 4.dp, top = 5.dp, bottom = 5.dp)
    ) {
      Text(label, color = pal.chosenInk, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1)
    }
    Box(
      Modifier.width(44.dp).fillMaxHeight().clip(shape).clickable(role = Role.Button, onClickLabel = star.label, onClick = star.onClick).semantics { contentDescription = star.label },
      contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(if (star.on) R.drawable.ic_star else R.drawable.ic_star_outline), null, tint = if (star.on) pal.yellow else pal.t2, modifier = Modifier.size(16.dp))
    }
  }
}

@Composable
private fun HeadView(h: SeaBoard.Head, pal: BoardPalette, named: Boolean = true) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      if (named) Text(h.name, color = pal.text, fontSize = fs(18f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
      if (h.line != null) Text(h.line, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.25.em)
    }
    if (h.water != null) {
      Column(horizontalAlignment = Alignment.End) {
        Text(SeaBoard.waterLabel(), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, lineHeight = 1.05.em)
        // The water in the colour of its temperature, as the card's (`beachHead`).
        Text(h.water, color = h.waterC?.let { pal.temperature(it) } ?: pal.rain, fontSize = fs(24f), fontWeight = FontWeight.Bold, lineHeight = 1.05.em)
      }
    }
  }
}

// ----------------------------------------------------------------------------------------------------------- the tiles

/**
 * The tiles, three a row. As the card does when a word of a tile is cut, the words get shorter (level 1, then 2) until they
 * all fit the width of a tile. The waves and the swell may open what the sea is made of ([onParts]), their border in the green of
 * the hour while it is [open]. [at]: the tiles at a level.
 */
@Composable
internal fun TilesView(w: Float, pal: BoardPalette, open: Boolean = false, onParts: () -> Unit = {}, at: (Int) -> List<SeaBoard.Tile>) {
  val measurer = rememberTextMeasurer()
  val density = LocalDensity.current
  val k11 = TextStyle(fontSize = fs(11f), fontWeight = FontWeight.Medium)
  val v15 = TextStyle(fontSize = fs(15f), fontWeight = FontWeight.Bold)
  // A tile's inner width: the third of the row less the gaps, its padding and its border.
  val inner = with(density) { ((w - 12f) / 3f - 16f - 3f).dp.toPx() }
  fun fits(t: SeaBoard.Tile): Boolean {
    fun width(s: AnnotatedString, style: TextStyle) = measurer.measure(s, style, softWrap = false, maxLines = 1).size.width
    val arrow = if (t.deg != null) with(density) { 17.dp.toPx() } else 0f
    return width(parts(t.key, pal), k11) <= inner && width(AnnotatedString(t.value), v15) + arrow <= inner && width(parts(t.detail, pal), k11) <= inner
  }
  val tiles = (0..2).map(at).firstOrNull { level -> level.all(::fits) } ?: at(2)
  if (tiles.isEmpty()) return
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    tiles.chunked(3).forEach { row ->
      Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        row.forEach { TileView(it, pal, Modifier.weight(1f).fillMaxHeight(), open, onParts) }
        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

@Composable
internal fun TileView(t: SeaBoard.Tile, pal: BoardPalette, modifier: Modifier, open: Boolean = false, onParts: () -> Unit = {}) {
  val colour = tileInk(pal, t.tone)
  val shape = RoundedCornerShape(12.dp)
  val touch =
    if (!t.opens) Modifier
    else Modifier.clip(shape).clickable(role = Role.Button, onClickLabel = SeaBoard.tileOpenLabel(open), onClick = onParts).semantics { selected = open }
  Column(
    modifier.then(touch).border(1.5.dp, if (t.opens && open) pal.accent else pal.rule, shape).padding(horizontal = 8.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(1.dp),
  ) {
    Text(parts(t.key, pal), color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      if (t.deg != null) Canvas(Modifier.size(13.dp)) { windArrow(size.width / 2, size.height / 2, size.width / 1.1f, t.deg, colour) }
      Text(t.value, color = colour, fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val detail = parts(t.detail, pal)
    if (detail.isNotEmpty()) Text(detail, color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

// ------------------------------------------------------------------------------------------------------ the activities

/**
 * The bells of the activities of the Mer tab (sketch E2 of the alerts, chosen by the author on 30/11/2026): [followed], the
 * activities whose slot alert is on at this spot (their bell gold); [onBell] opens the sheet of the slot of an activity.
 */
class SlotBells(val followed: Set<String>, val onBell: (String) -> Unit)

/**
 * Each verdict with its best slot or why it is not good, then its 24 hours from the one under way, the night dark. With
 * [bells], a bell ends each line of an activity judged here: 44 dp wide over the row's 34 high, its touch reaching 48 by 48 dp
 * by the minimum touch target of Compose.
 */
@Composable
internal fun ActivitiesView(rows: List<SeaBoard.ActivityRow>, ticks: List<String>, w: Float, pal: BoardPalette, bells: SlotBells? = null) {
  val (nameW, verdW) = SeaBoard.activityWidths(w)
  val left = nameW + 8 + verdW
  Column {
    Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
      Row(Modifier.width(left.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(SeaBoard.activitiesHeader(), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Bold, letterSpacing = 0.06.em, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(nameW.dp))
        Spacer(Modifier.width(8.dp))
        Text(SeaBoard.in24hLabel(), color = pal.t4, fontSize = fs(10f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(verdW.dp))
      }
      Spacer(Modifier.width(8.dp))
      Ticks(ticks, pal, Modifier.weight(1f).height(13.dp))
      if (bells != null) Spacer(Modifier.width(BELL_W.dp))
    }
    Spacer(Modifier.height(2.dp))
    rows.forEach { r ->
      Row(
        Modifier.fillMaxWidth().height(34.dp).drawTopRule(pal.rule),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(if (r.available) Modifier.width(left.dp) else Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
          Row(verticalAlignment = Alignment.Bottom) {
            Text(r.name, color = pal.text, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 1.15.em, modifier = Modifier.width(nameW.dp).alignByBaseline())
            Spacer(Modifier.width(8.dp))
            Text(r.word, color = pal.toneOf(r.tone), fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 1.15.em, modifier = (if (r.available) Modifier.width(verdW.dp) else Modifier.weight(1f)).alignByBaseline())
          }
          if (r.why != null) Text(r.why, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 1.15.em)
        }
        if (r.available) {
          Spacer(Modifier.width(8.dp))
          Strip(r.strip, pal, Modifier.weight(1f).height(14.dp))
        }
        if (bells != null) {
          if (r.available && r.id.isNotEmpty()) SlotBell(r.id in bells.followed, r.name, pal) { bells.onBell(r.id) }
          else Spacer(Modifier.width(BELL_W.dp))
        }
      }
    }
    Text(SeaBoard.rulesNote(), color = pal.t4, fontSize = fs(13f), fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
  }
}

/** The width of the bell at the end of an activity line. */
private const val BELL_W = 44

/** The bell of an activity: gold on a gold disc when its slot alert is on, grey otherwise. */
@Composable
private fun SlotBell(followed: Boolean, name: String, pal: BoardPalette, onClick: () -> Unit) {
  val label = SeaBoard.slotBellLabel(followed, name)
  BoardBell(followed, label, pal, Modifier.width(BELL_W.dp).fillMaxHeight(), onClick)
}

/**
 * A bell of the app in a page of the card (E2 of the Mer tab, G2 of the Détails): gold on a gold disc when its alert is on
 * ([on]), grey otherwise; [label] is what a screen reader says. Its touch reaches 48 by 48 dp by Compose's minimum touch target.
 */
@Composable
internal fun BoardBell(on: Boolean, label: String, pal: BoardPalette, modifier: Modifier, onClick: () -> Unit) {
  val followed = on
  Box(
    modifier.clickable(role = Role.Button, onClickLabel = label, onClick = onClick).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
  ) {
    Box(
      Modifier.size(24.dp).background(if (followed) VigieColors.Accent.copy(alpha = 0.22f) else Color.Transparent, CircleShape),
      contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(R.drawable.ic_bell), contentDescription = null, tint = if (followed) VigieColors.Accent else pal.t3, modifier = Modifier.size(15.dp))
    }
  }
}

/** A line of 1 px on top of a row (the card's `border-top`). */
private fun Modifier.drawTopRule(colour: Color): Modifier = drawBehind { drawLine(colour, Offset(0f, density / 2), Offset(size.width, density / 2), strokeWidth = density) }

/** The hours over the strips: all four when they fit, or first and last only when they would overlap at 360 dp. */
@Composable
private fun Ticks(ticks: List<String>, pal: BoardPalette, modifier: Modifier) {
  Layout(
    content = { ticks.forEach { Text(it, color = pal.t3, fontSize = fs(10f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) } },
    modifier = modifier,
  ) { measurables, constraints ->
    val placeables = measurables.map { it.measure(Constraints()) }
    val width = constraints.maxWidth
    val placed = SeaBoard.placeTicks(placeables.map { it.width }, width, (3 * density).toInt())
    layout(width, constraints.maxHeight) { placed.forEach { (i, x) -> placeables[i].placeRelative(x, 0) } }
  }
}

/** The 24 hours of a verdict: a cell each, in the colour of its verdict, the night and the hours without one dark. */
@Composable
private fun Strip(strip: List<String?>, pal: BoardPalette, modifier: Modifier) {
  Canvas(modifier) {
    val k = density
    val n = strip.size.coerceAtLeast(1)
    val cw = (size.width - (n - 1) * k) / n
    strip.forEachIndexed { i, tone ->
      drawRoundRect(if (tone != null) pal.toneOf(tone) else pal.rule, Offset(i * (cw + k), 0f), androidx.compose.ui.geometry.Size(cw, size.height), androidx.compose.ui.geometry.CornerRadius(2 * k))
    }
  }
}

// ----------------------------------------------------------------------------------------------------------- the ribbon

/** The colour of a word of the ribbon: its tone made to read at 4.5 to 1 on each ground of the theme under each of its layers. */
internal fun ribbonInk(pal: BoardPalette, word: SeaBoard.RibbonWord): Color = TempScale.readableOn(pal.toneOf(word.tone), ribbonGrounds(pal, word.layers))

/** The grounds of the theme, and each with every set of [layers] over it (a night, the baïnes, the water of the tide). */
internal fun ribbonGrounds(pal: BoardPalette, layers: List<SeaBoard.Layer>): List<Color> {
  var out = pal.grounds
  for (l in layers) out = out + out.map { TempScale.over(pal.toneOf(l.tone).copy(alpha = l.alpha), it) }
  return out
}

/**
 * The ribbon of the 72 hours (the card's `marineRibbonBox`): a title, the pill of the hour chosen with an arrow each side (an
 * hour each) and « Maintenant » on its right, then the ribbon, where a finger, a touch or the arrows move the one cursor
 * ([onIndex]). For a screen reader it is a slider of the hours, its value the words of the pill.
 */
@Composable
internal fun RibbonView(r: SeaBoard.Ribbon, index: Int, label: String, wide: Boolean, pal: BoardPalette, onHours: (() -> Unit)?, onIndex: (Int) -> Unit) {
  val measurer = rememberTextMeasurer()
  // The rims have a measurer of their own: it keeps its last texts, and would give a word the thick stroke of its rim.
  val rims = rememberTextMeasurer()
  val dens = LocalDensity.current
  val inks = remember(r, pal) { r.words.map { ribbonInk(pal, it) } }
  val halo = remember(pal) { pal.grounds.let { g -> TempScale.mix(g.first(), g.last(), 0.5) } }
  val layouts =
    remember(r, pal, dens) {
      r.words.mapIndexed { i, wd -> measurer.measure(wd.text, TextStyle(color = inks[i], fontSize = with(dens) { wd.size.dp.toSp() }, fontWeight = FontWeight.Bold), softWrap = false, maxLines = 1) }
    }
  val halos =
    remember(r, pal, dens) {
      r.words.map { wd ->
        if (!wd.halo) null
        else rims.measure(wd.text, TextStyle(color = halo, fontSize = with(dens) { wd.size.dp.toSp() }, fontWeight = FontWeight.Bold, drawStyle = Stroke(width = with(dens) { 3.dp.toPx() }, join = StrokeJoin.Round)), softWrap = false, maxLines = 1)
      }
    }
  val paths =
    remember(r, dens) {
      val k = dens.density
      fun pts(run: List<Pair<Float, Float>>) = run.map { (x, y) -> Offset(x * k, y * k) }
      val tide = r.tide.map { run -> smoothPath(pts(run)) to pts(run) }
      // An hour alone is a dash of its own width: a gust between two hours without one is seen.
      val half = r.w / r.hours.size / 2 * k
      fun line(run: List<Pair<Float, Float>>) = Path().apply {
        val p = pts(run).let { if (it.size == 1) listOf(it[0].copy(x = it[0].x - half), it[0].copy(x = it[0].x + half)) else it }
        p.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) }
      }
      Triple(tide, r.wind.map(::line), r.gusts.map(::line))
    }
  val pillW = SeaBoard.pillWidth(wide)
  val n = r.hours.size
  Column {
    Box(Modifier.zIndex(2f)) {
      SectionHeader(SeaBoard.ribbonTitle(), pal) {
        if (onHours == null) Text(SeaBoard.ribbonRight(), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text(SeaBoard.ribbonMore(), color = pal.accent, fontSize = fs(11f), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable(role = Role.Button, onClick = onHours))
      }
    }
    Spacer(Modifier.height(6.dp))
    // Above the title in the order of the touches (`zIndex`): the touch of an arrow reaches up over it, never onto the ribbon. The way to the
    // Heures page stands above the arrows in turn: they give way where its words are, and there alone.
    Box(Modifier.width(r.w.dp).height(SeaBoard.PILL_ROW.dp).zIndex(1f)) {
      val left = SeaBoard.pillLeft(r, index, wide)
      Row(
        Modifier.offset(x = left.dp).width(pillW.dp).height(23.dp).chosenMark(true, RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        PillArrow("◀", index > 0, pal)
        Text(label, color = pal.chosenInk, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        PillArrow("▶", index < n - 1, pal)
      }
      val (earlier, later) = SeaBoard.arrowTouches(left, pillW, r.w)
      ArrowTouch(earlier, SeaBoard.ribbonPrev(), index > 0) { onIndex(index - 1) }
      ArrowTouch(later, SeaBoard.ribbonNext(), index < n - 1) { onIndex(index + 1) }
      Box(
        Modifier.align(Alignment.TopEnd).height(23.dp).clip(RoundedCornerShape(50)).border(1.dp, pal.rule, RoundedCornerShape(50)).clickable(role = Role.Button) { onIndex(0) }.padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(SeaBoard.ribbonNow(), color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.SemiBold, maxLines = 1)
      }
    }
    Canvas(
      Modifier.width(r.w.dp)
        .height(r.h.dp)
        .pointerInput(r) { detectTapGestures { o -> onIndex(r.indexAt(o.x / density)) } }
        .pointerInput(r) {
          detectHorizontalDragGestures(onDragStart = { o -> onIndex(r.indexAt(o.x / density)) }) { change, _ ->
            change.consume()
            onIndex(r.indexAt(change.position.x / density))
          }
        }
        .semantics {
          contentDescription = SeaBoard.ribbonAria()
          stateDescription = label
          progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..(n - 1).toFloat(), steps = max(0, n - 2))
          setProgress { v ->
            onIndex(v.roundToInt().coerceIn(0, n - 1))
            true
          }
        }
    ) {
      val k = density
      // the days' midnights, under everything
      r.midnights.forEach { x -> drawLine(pal.rule, Offset(x * k, 0f), Offset(x * k, r.bottom * k), strokeWidth = k) }
      r.boxes.forEach { b ->
        val c = pal.toneOf(b.tone).copy(alpha = b.alpha)
        if (b.round) drawRoundRect(c, Offset(b.x * k, b.y * k), Size(b.w * k, b.h * k), CornerRadius(1.5f * k))
        else drawRect(c, Offset(b.x * k, b.y * k), Size(b.w * k, b.h * k))
      }
      val (tide, wind, gusts) = paths
      tide.forEach { (curve, pts) ->
        val area = Path().apply {
          addPath(curve)
          lineTo(pts.last().x, r.tideFloor * k)
          lineTo(pts.first().x, r.tideFloor * k)
          close()
        }
        drawPath(area, pal.rain.copy(alpha = 0.14f))
        drawPath(curve, pal.rain, style = Stroke(2.4f * k))
      }
      r.rules.forEach { y -> drawLine(pal.rule, Offset(0f, y * k), Offset(r.w * k, y * k), strokeWidth = k) }
      r.extremes.forEach { (x, y) -> drawCircle(pal.text, 3.5f * k, Offset(x * k, y * k)) }
      gusts.forEach { drawPath(it, pal.orange, style = Stroke(1.6f * k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * k, 3 * k)), join = StrokeJoin.Round)) }
      wind.forEach { drawPath(it, pal.wind, style = Stroke(2.2f * k, join = StrokeJoin.Round)) }
      r.words.forEachIndexed { i, wd ->
        val lay = layouts[i]
        val left = when (wd.anchor) { "start" -> wd.x * k; "end" -> wd.x * k - lay.size.width; else -> wd.x * k - lay.size.width / 2f }
        val top = wd.y * k - lay.firstBaseline
        halos[i]?.let { drawText(it, topLeft = Offset(left, top)) }
        drawText(lay, topLeft = Offset(left, top))
      }
      // now (dotted), then the one cursor and its dots on the tide and the wind
      r.nowX?.let { x -> drawLine(pal.t2, Offset(x * k, (r.tideTop - 2) * k), Offset(x * k, r.bottom * k), strokeWidth = 1.5f * k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(2 * k, 3 * k))) }
      val cx = r.x(index) * k
      hourRing(cx, r.w * k / n, (r.tideTop - 2) * k, r.bottom * k, pal.accent)
      r.tideY[index]?.let { y ->
        drawCircle(halo, 7f * k, Offset(cx, y * k))
        drawCircle(pal.accent, 5f * k, Offset(cx, y * k))
      }
      r.windY[index]?.let { y ->
        drawCircle(halo, 6f * k, Offset(cx, y * k))
        drawCircle(pal.wind, 4f * k, Offset(cx, y * k))
      }
    }
  }
}

/**
 * An arrow of the pill as drawn: an hour earlier or later; faded where there is none. Its touch, and what a screen reader
 * says of it, is an [ArrowTouch]: the glyph itself is hidden from the reader.
 */
@Composable
internal fun PillArrow(glyph: String, on: Boolean, pal: BoardPalette) {
  Box(Modifier.width(SeaBoard.ARROW_W.dp).fillMaxHeight().clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
    Text(glyph, color = pal.chosenInk.copy(alpha = if (on) 1f else 0.35f), fontSize = fs(11f), maxLines = 1)
  }
}

/**
 * The touch of an arrow of the pill: a square of Android's 48 dp starting at [x] (dp), ending where the ribbon begins
 * ([SeaBoard.ARROW_TOUCH_TOP]), drawing nothing. None where there is no hour that way: the faded arrow takes no touch and
 * a screen reader does not stop on it. [label] is what the reader says (« Heure précédente », « Heure suivante »).
 *
 * The row of the pill is [SeaBoard.PILL_ROW] high, less than the square: `size` alone would be held to the row's height,
 * leaving a touch 25 dp high, mostly over the title, that missed the arrow as drawn (seen on an emulator on 2026-12-21,
 * where the reader's tree still showed 48 dp, Android widening it for the reader). Unbounded, the square keeps its 48 dp
 * from its top down to the ribbon.
 */
@Composable
internal fun ArrowTouch(x: Float, label: String, on: Boolean, onClick: () -> Unit) {
  if (!on) return
  val side = SeaBoard.ARROW_TOUCH
  Box(
    Modifier.offset(x = x.dp, y = SeaBoard.ARROW_TOUCH_TOP.dp)
      .wrapContentSize(Alignment.TopStart, unbounded = true)
      .size(side.dp)
      .clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = label },
  )
}

/** Writes [text] (bold by default) with its baseline at [y] (dp), anchored at [x] as SVG's `text-anchor` (`start`, `middle`, `end`). */
private fun DrawScope.baseline(m: TextMeasurer, text: String, x: Float, y: Float, sizePx: Float, colour: Color, anchor: String, weight: FontWeight = FontWeight.Bold) {
  val r = m.measure(text, TextStyle(color = colour, fontSize = sizePx.dp.toSp(), fontWeight = weight), softWrap = false, maxLines = 1)
  val k = density
  val left = when (anchor) { "start" -> x * k; "end" -> x * k - r.size.width; else -> x * k - r.size.width / 2f }
  drawText(r, topLeft = Offset(left, y * k - r.firstBaseline))
}
