package fr.auxfilsdesidees.vigie.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.BlockFamily
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GoOrNot
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.HomeLayout
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.HomeLookStore
import fr.auxfilsdesidees.vigie.data.HomeTemplate
import fr.auxfilsdesidees.vigie.data.HourLine
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.SkyRain
import fr.auxfilsdesidees.vigie.data.SkyWind
import fr.auxfilsdesidees.vigie.data.StripStyle
import fr.auxfilsdesidees.vigie.data.Tap
import fr.auxfilsdesidees.vigie.data.moved
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * « Accueil », in the settings and under the Accueil itself: the place shown, drawn small over its settings ([LookPreview]) and
 * following them at once. First its blocks ([BlocksChoice]), then the settings of the Home Assistant card (vigie-api #275), the same for
 * every place: the drawing of the hours and of the days and how many of each; with the drawn sky, its rain, its wind and its motion;
 * what the Détails keep at a calm place; the table of the Mer page; what a touch opens. [onPlaces] opens « Mes lieux », where the beaches of a
 * place are followed.
 */
@Composable
internal fun HomeLookScreen(viewModel: HomeViewModel, sea: SeaViewModel, nearby: NearbyViewModel, onPlaces: () -> Unit, onBack: () -> Unit) {
  val context = LocalContext.current
  val store = HomeLookStore.of(context)
  val look by store.look.collectAsStateWithLifecycle()
  val layouts by store.layouts.collectAsStateWithLifecycle()
  val appStore = AppSettingsStore.of(context)
  val app by appStore.settings.collectAsStateWithLifecycle()
  val home by viewModel.app.collectAsStateWithLifecycle()
  SkyPage {
    SettingsHead(R.string.look_title, onBack)
    Pinned({ LookPreview(viewModel, sea, nearby, it) }) {
      BlocksChoice(home.choices.currentPlace, nearby, onPlaces)

      BlockTitle(stringResource(R.string.look_hours))
      StyleChoice(look.hours) { store.set(look.copy(hours = it)) }
      Pills(HomeLook.HOURS, look.hoursShown, { stringResource(R.string.look_hours_shown, it) }) { store.set(look.copy(hoursShown = it)) }
      BlockTitle(stringResource(R.string.look_days))
      StyleChoice(look.days) { store.set(look.copy(days = it)) }
      Pills(HomeLook.DAYS, look.daysShown, { stringResource(R.string.look_days_shown, it) }) { store.set(look.copy(daysShown = it)) }
      Text(stringResource(R.string.look_styles_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)

      if (look.drawsSky) {
        BlockTitle(stringResource(R.string.look_sky_title))
        Glass {
          OptionGroup(R.string.look_sky_rain, SkyRain.entries, look.skyRain, ::rainLabel) { store.set(look.copy(skyRain = it)) }
          OptionGroup(R.string.look_sky_wind, SkyWind.entries, look.skyWind, ::windLabel) { store.set(look.copy(skyWind = it)) }
          SwitchRow(stringResource(R.string.look_sky_animation), look.skyAnimation, enabled = true) { store.set(look.copy(skyAnimation = it)) }
          Text(stringResource(R.string.look_sky_animation_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
        }
      }

      // The same for every place, said under the temperature of now: nothing to say it under where no Accueil has that block.
      Glass(padding = 8.dp) {
        SwitchRow(stringResource(R.string.look_yesterday), look.againstYesterday, enabled = look.showsSomewhere(HomeBlock.Now, layouts)) { store.set(look.copy(againstYesterday = it)) }
      }
      Text(stringResource(R.string.look_yesterday_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)

      home.choices.currentPlace?.let { FarBeaches(it, home.choices, nearby) }

      BlockTitle(stringResource(R.string.look_details_title))
      Glass(padding = 8.dp) { SwitchRow(stringResource(R.string.look_details_full), app.detailsFull, enabled = true) { appStore.set(app.copy(detailsFull = it)) } }
      Text(stringResource(R.string.look_details_full_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)

      BlockTitle(stringResource(R.string.look_certainty_title))
      Glass(padding = 8.dp) { SwitchRow(stringResource(R.string.look_certainty), app.iconCertainty, enabled = true) { appStore.set(app.copy(iconCertainty = it)) } }
      Text(stringResource(R.string.look_certainty_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)

      BlockTitle(stringResource(R.string.look_sea_title))
      Glass(padding = 8.dp) { SwitchRow(stringResource(R.string.look_sea_table), app.seaTable, enabled = true) { appStore.set(app.copy(seaTable = it)) } }
      Text(stringResource(R.string.look_sea_table_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)

      BlockTitle(stringResource(R.string.tap_title))
      Glass {
        OptionGroup(R.string.tap_strip, Tap.entries, app.tapStrip, ::tapLabel) { appStore.set(app.copy(tapStrip = it)) }
        OptionGroup(R.string.tap_rain, Tap.entries, app.tapRain, ::tapLabel) { appStore.set(app.copy(tapRain = it)) }
      }
      Text(stringResource(R.string.look_hint), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
    }
  }
}

/**
 * The blocks of the Accueil of [place]: four ready made to start from, the blocks shown in their order (a handle to move one, a cross to
 * take it off), the drawer of all of them ([BlocksSheet]), whether all this is for that place alone, and the way back to the first Accueil. A start
 * chosen over blocks one had arranged can be taken back.
 */
@Composable
private fun BlocksChoice(place: FollowedPlace?, nearby: NearbyViewModel, onPlaces: () -> Unit) {
  val store = HomeLookStore.of(LocalContext.current)
  val layouts by store.layouts.collectAsStateWithLifecycle()
  val look = lookAt(place)
  val own = place != null && place.key in layouts
  val set = { l: HomeLayout -> store.arrange(place?.key, l) }
  // Blocks one had arranged, for as long as something else stands in their place.
  val aside by store.arranged.collectAsStateWithLifecycle()
  val before = remember(aside, look, own) { store.back(place?.key) }
  var adding by rememberSaveable { mutableStateOf(false) }

  BlockTitle(stringResource(R.string.home_start))
  Pills<HomeTemplate?>(HomeTemplate.entries, HomeTemplate.of(look), { stringResource(templateLabel(it ?: HomeTemplate.Weather)) }) { store.start(place?.key, it ?: HomeTemplate.Weather) }
  if (before != null) AccentAction(R.drawable.ic_back, stringResource(R.string.home_take_back)) { store.takeBack(place?.key) }

  Row(verticalAlignment = Alignment.CenterVertically) {
    BlockTitle(stringResource(R.string.look_blocks))
    Text(stringResource(R.string.order_hint), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
  }
  Glass(padding = 8.dp) {
    OrderedRows(look.drawn, { it.key }, { stringResource(blockLabel(it)) }, { from, to -> set(look.move(from, to).layout) }) { _, b ->
      val name = stringResource(blockLabel(b))
      // One block stays, or there would be no Accueil.
      BlockRow(name, stringResource(R.string.home_remove, name), if (!look.last(b)) ({ set(look.show(b, false).layout) }) else null)
    }
  }

  AccentAction(R.drawable.ic_add, stringResource(R.string.home_add)) { adding = true }
  if (adding) BlocksSheet(place, look, nearby, onPlaces, set) { adding = false }
  if (look.shows(HomeBlock.DayHours)) LinesChoice(place, look, onPlaces, set)

  if (place != null) {
    Glass(padding = 8.dp) {
      SwitchRow(stringResource(R.string.home_only_here, place.place.label), own, enabled = true) { on -> if (on) store.keepOnlyAt(place.key) else store.share(place.key) }
    }
    Text(stringResource(if (own) R.string.home_only_here_on else R.string.home_only_here_off), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
  }
  if (HomeTemplate.of(look) != HomeTemplate.Weather) AccentAction(R.drawable.ic_home, stringResource(R.string.home_first)) { store.start(place?.key, HomeTemplate.Weather) }
}

/**
 * The followed beaches, and in the season of the snow the followed ski areas, too far from [place] to be on its Accueil by themselves ([GoOrNot.far]), each with the switch that keeps it there all
 * the same: from Paris, the beach one goes to every summer, the village one skis in. The same for every place: one that is kept is there from any of them, to be taken
 * back. Nothing where no Accueil has « J'y vais ou pas ? », or without any of them.
 */
@Composable
private fun FarBeaches(place: FollowedPlace, choices: Choices, nearby: NearbyViewModel) {
  val store = HomeLookStore.of(LocalContext.current)
  val look by store.look.collectAsStateWithLifecycle()
  val layouts by store.layouts.collectAsStateWithLifecycle()
  if (!look.showsSomewhere(HomeBlock.Go, layouts)) return
  val offered = lookAt(place).shows(HomeBlock.Go)
  val followed = followedBeaches(place, choices, nearby, anywhere = true)
  // One that was kept when the page opened stays on the list once taken back, to be kept again.
  val opened = remember { look.farBeaches }
  val mountains = followedAreas(place, choices, rememberWallNowUtc(), nearby, anywhere = true)
  val far =
    remember(followed, mountains, place.place, look.farBeaches, offered) {
        val afar = opened + look.farBeaches
        val beaches = GoOrNot.far(place.place, followed.beaches, afar, offered && followed.inland).map { (b, km) -> Triple(b.key, GoBlock.nameOf(b), km) }
        val areas = GoOrNot.far(place.place, mountains.areas, afar, offered && mountains.known && mountains.own == null).map { (a, km) -> Triple(a.key, a.area.name, km) }
        (beaches + areas).distinctBy { it.first }.sortedBy { it.third }
      }
      .ifEmpty { return }
  BlockTitle(stringResource(R.string.look_far_title))
  Glass(padding = 8.dp) {
    far.forEach { (key, name, km) ->
      SwitchRow("$name · ${Words.km(km)}", key in look.farBeaches, enabled = true) { on -> store.set(store.look.value.fromAfar(key, on)) }
    }
  }
  Text(stringResource(R.string.look_far_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
}

/** The tabs of the drawer and the families each holds. */
private val SHELVES = listOf(listOf(BlockFamily.Weather), listOf(BlockFamily.Sea, BlockFamily.Surf), listOf(BlockFamily.Mountain))

/** Every block by what it tells, to add or to take off: the drawer « Ajouter un bloc », opened on the weather. */
@Composable
private fun BlocksSheet(place: FollowedPlace?, look: HomeLook, nearby: NearbyViewModel, onPlaces: () -> Unit, set: (HomeLayout) -> Unit, onClose: () -> Unit) {
  var shelf by rememberSaveable { mutableIntStateOf(0) }
  val families = SHELVES[shelf]
  // Said here, or a block added would seem not to work: it has nothing to draw at this place.
  val dry = place != null && place.spots.isEmpty() && BlockFamily.Sea in families
  // Asked here too: a place with beaches followed asks for no catalogue of its own.
  val areas = place?.let { NearbyReader.areas(nearby.baseUrl, it.place.lat, it.place.lon) }
  LaunchedEffect(areas) { if (areas != null) nearby.ask(areas, 24 * 60 * 60L, NearbyParser::areas) }
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val flat = place != null && BlockFamily.Mountain in families && reads[areas?.first]?.known == true && skiAreaOf(place, nearby) == null
  AddSheet(stringResource(R.string.home_add), onClose) {
    Pills(SHELVES, families, { stringResource(familyLabel(it.first())) }) { shelf = SHELVES.indexOf(it) }
    if (dry || flat) Text(stringResource(if (dry) R.string.home_no_beach else R.string.home_no_area), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
    PieceGrid(HomeBlock.entries.filter { it.family in families }, look::shows, look::last, { stringResource(blockLabel(it)) }) { b, on -> set(look.show(b, on).layout) }
    if (dry)
      AccentAction(R.drawable.ic_waves, stringResource(R.string.home_choose_beach)) {
        onClose()
        onPlaces()
      }
  }
}

/**
 * The lines of the block « Jour et heures », in their order: a handle to move one, a cross to take it off, and the drawer of all of
 * them. The last one stays.
 */
@Composable
private fun LinesChoice(place: FollowedPlace?, look: HomeLook, onPlaces: () -> Unit, set: (HomeLayout) -> Unit) {
  var adding by rememberSaveable { mutableStateOf(false) }
  BlockTitle(stringResource(R.string.lines_title))
  Glass(padding = 8.dp) {
    OrderedRows(look.lines, { it.key }, { stringResource(lineName(it)) }, { from, to -> set(look.copy(lines = moved(look.lines, from, to)).layout) }) { _, l ->
      val name = stringResource(lineName(l))
      BlockRow(name, stringResource(R.string.home_remove, name), if (look.lines.size > 1) ({ set(look.show(l, false).layout) }) else null)
    }
  }
  AccentAction(R.drawable.ic_add, stringResource(R.string.lines_add)) { adding = true }
  if (!adding) return
  val dry = place != null && place.spots.isEmpty()
  AddSheet(stringResource(R.string.lines_title), onClose = { adding = false }) {
    PieceGrid(HourLine.entries, { it in look.lines }, { look.lines.singleOrNull() == it }, { stringResource(lineName(it)) }) { l, on -> set(look.show(l, on).layout) }
    if (dry) {
      Text(stringResource(R.string.lines_no_beach), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
      AccentAction(R.drawable.ic_waves, stringResource(R.string.home_choose_beach)) {
        adding = false
        onPlaces()
      }
    }
  }
}

/** The name of a line in a list, where no height follows « Gel dès »: that of the block of the 0 °C. */
private fun lineName(l: HourLine): Int = if (l == HourLine.Freezing) R.string.look_block_freezing else lineLabel(l)

/** A block in the list: its [name], and the cross that takes it off ([said]: what a screen reader says); none on the last one ([onRemove] null). */
@Composable
private fun BlockRow(name: String, said: String, onRemove: (() -> Unit)?) {
  Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(name, color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    if (onRemove != null) IconButton(onClick = onRemove) { Icon(painterResource(R.drawable.ic_close), said, tint = VigieColors.Text3, modifier = Modifier.size(20.dp)) }
  }
}

@StringRes
private fun templateLabel(t: HomeTemplate): Int =
  when (t) {
    HomeTemplate.Weather -> R.string.home_weather
    HomeTemplate.Surf -> R.string.home_surf
    HomeTemplate.Beach -> R.string.home_beach
    HomeTemplate.Mountain -> R.string.home_mountain
  }

@StringRes
private fun familyLabel(f: BlockFamily): Int =
  when (f) {
    BlockFamily.Weather -> R.string.home_weather
    BlockFamily.Sea -> R.string.tab_sea
    BlockFamily.Surf -> R.string.home_surf
    BlockFamily.Mountain -> R.string.home_mountain
  }

@StringRes
private fun tapLabel(t: Tap): Int =
  when (t) {
    Tap.Day -> R.string.tap_day
    Tap.Details -> R.string.tap_details
    Tap.Nothing -> R.string.tap_nothing
  }

@StringRes
private fun blockLabel(b: HomeBlock): Int =
  when (b) {
    HomeBlock.Go -> R.string.look_block_go
    HomeBlock.Now -> R.string.look_block_now
    HomeBlock.SkyBand -> R.string.look_block_sky_band
    HomeBlock.RainHour -> R.string.look_block_rain_hour
    HomeBlock.Season -> R.string.look_block_season
    HomeBlock.Hours -> R.string.look_block_hours
    HomeBlock.Days -> R.string.look_block_days
    HomeBlock.DayHours -> R.string.look_block_day_hours
    HomeBlock.Tide -> R.string.look_block_tide
    HomeBlock.Water -> R.string.look_block_water
    HomeBlock.Surf -> R.string.look_block_surf
    HomeBlock.Swell -> R.string.look_block_swell
    HomeBlock.Freezing -> R.string.look_block_freezing
    HomeBlock.Avalanches -> R.string.look_block_avalanches
    HomeBlock.FreshSnow -> R.string.look_block_fresh_snow
  }

@StringRes
internal fun styleLabel(s: StripStyle): Int =
  when (s) {
    StripStyle.Clouds -> R.string.look_clouds
    StripStyle.Classic -> R.string.look_classic
    StripStyle.Sky -> R.string.look_sky
  }

@StringRes
private fun rainLabel(r: SkyRain): Int =
  when (r) {
    SkyRain.Veil -> R.string.look_rain_veil
    SkyRain.Ribbon -> R.string.look_rain_ribbon
    SkyRain.Columns -> R.string.look_rain_columns
  }

@StringRes
private fun windLabel(w: SkyWind): Int =
  when (w) {
    SkyWind.Band -> R.string.look_wind_band
    SkyWind.Pills -> R.string.look_wind_pills
    SkyWind.Line -> R.string.look_wind_line
  }

/** One choice among [options] under its [title]: a row each, its name and a dot, the one chosen in amber. */
@Composable
internal fun <T> OptionGroup(@StringRes title: Int, options: List<T>, chosen: T, label: (T) -> Int, onChoose: (T) -> Unit) {
  Text(stringResource(title), color = VigieColors.Text2, style = MaterialTheme.typography.labelLarge)
  Column {
    options.forEach { o ->
      val on = o == chosen
      Row(
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .selectable(selected = on, role = Role.RadioButton) { onChoose(o) }
          .heightIn(min = 44.dp)
          .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Canvas(Modifier.padding(start = 2.dp).size(18.dp)) {
          val r = size.height / 2
          val c = Offset(r, r)
          drawCircle(if (on) chosenEdge else VigieColors.Text3, r - 1.dp.toPx(), c, style = Stroke(2.dp.toPx()))
          if (on) drawCircle(chosenEdge, r - 5.dp.toPx(), c)
        }
        Text(stringResource(label(o)), color = if (on) chosenWords else VigieColors.Text, style = MaterialTheme.typography.bodyLarge)
      }
    }
  }
}

/** A style to choose for a strip: a small picture of each style and its name, the one chosen in an amber outline. */
@Composable
private fun StyleChoice(chosen: StripStyle, onChoose: (StripStyle) -> Unit) {
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    StripStyle.entries.forEach { s ->
      val on = s == chosen
      val shape = RoundedCornerShape(12.dp)
      Column(
        Modifier.weight(1f)
          .clip(shape)
          .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.12f), shape)
          .border(1.5.dp, if (on) chosenEdge else VigieColors.Ink.copy(alpha = 0.16f), shape)
          .selectable(selected = on, role = Role.RadioButton) { onChoose(s) }
          .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) { vignette(s) }
        Text(stringResource(styleLabel(s)), color = if (on) chosenWords else VigieColors.Text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
      }
    }
  }
}

/** A small picture of a style: three columns of it. */
private fun DrawScope.vignette(s: StripStyle) {
  val k = density
  val n = 3
  val cw = size.width / n
  val h = size.height
  for (i in 0 until n) {
    val x = cw * i + 2 * k
    val w = cw - 4 * k
    when (s) {
      StripStyle.Clouds -> {
        drawRoundRect(Color(0x33A9B6C4), Offset(x, 0f), Size(w, h), CornerRadius(5 * k))
        for (r in 0 until 3) drawRoundRect(VigieColors.Ink.copy(alpha = 0.25f + 0.2f * ((i + r) % 3)), Offset(x + 4 * k, (4 + r * 4) * k), Size(w - 8 * k, 2.5f * k), CornerRadius(1.25f * k))
      }
      StripStyle.Sky -> {
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF46566E), Color(0xFF5FA0E0)), startY = 0f, endY = h * 0.8f), Offset(x, 0f), Size(w, h * 0.8f), CornerRadius(5 * k))
        drawRoundRect(Color(0xFF0E1624), Offset(x, h * 0.8f), Size(w, h * 0.2f), CornerRadius(2 * k))
        drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(x + 3 * k, 3 * k), Size(w - 6 * k, (3.5f + i) * k), CornerRadius(2 * k))
        drawArc(Color(0xFFFFC94A).copy(alpha = 0.6f), 180f, 180f, true, Offset(x + 4 * k, h * 0.8f - 9 * k), Size(w - 8 * k, 18 * k))
      }
      StripStyle.Classic -> {
        drawRoundRect(VigieColors.Ink.copy(alpha = 0.10f), Offset(x, 0f), Size(w, h), CornerRadius(5 * k))
        drawCircle(Color(0xFFFFC83D), 4 * k, Offset(x + w / 2, 9 * k))
        drawRoundRect(Color(0xFF7BE495), Offset(x + w / 2 - 5 * k, 18 * k), Size(10 * k, 4 * k), CornerRadius(2 * k))
        drawRoundRect(VigieColors.Text2.copy(alpha = 0.6f), Offset(x + w / 2 - 6 * k, 26 * k), Size(12 * k, 3 * k), CornerRadius(1.5f * k))
      }
    }
  }
  if (s == StripStyle.Clouds || s == StripStyle.Sky) {
    val path = Path().apply {
      moveTo(cw * 0.5f, h * 0.72f)
      cubicTo(cw * 1.0f, h * 0.55f, cw * 1.2f, h * 0.62f, cw * 1.5f, h * 0.62f)
      cubicTo(cw * 1.9f, h * 0.62f, cw * 2.1f, h * 0.48f, cw * 2.5f, h * 0.5f)
    }
    drawPath(path, Color(0xFF7BE495), style = Stroke(2.5f * k))
  }
}
