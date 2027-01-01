package fr.auxfilsdesidees.vigie.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/** The pages « Accueil » opens. */
internal class HomeLinks(val spots: () -> Unit, val strip: (days: Boolean) -> Unit, val lines: () -> Unit)

/**
 * « Accueil », in the settings and under the Accueil itself: the place shown, drawn small over its settings ([LookPreview]) and
 * following them at once. Its blocks first ([BlocksChoice]): those that have settings of their own open them, how the hours and the days are
 * drawn ([StripScreen]) and the lines of « Jour et heures » ([LinesScreen]). Then what it says of yesterday and of the beaches far away, and what is on trial.
 */
@Composable
internal fun HomeLookScreen(viewModel: HomeViewModel, sea: SeaViewModel, nearby: NearbyViewModel, open: HomeLinks, onBack: () -> Unit) {
  val store = HomeLookStore.of(LocalContext.current)
  val look by store.look.collectAsStateWithLifecycle()
  val layouts by store.layouts.collectAsStateWithLifecycle()
  val home by viewModel.app.collectAsStateWithLifecycle()
  SettingsPage(R.string.look_title, onBack) {
    Pinned({ LookPreview(viewModel, sea, nearby, it) }) {
      BlocksChoice(home.choices.currentPlace, nearby, open)

      // The same for every place, said under the temperature of now.
      LineList {
        SwitchRow(stringResource(R.string.look_yesterday), look.againstYesterday, hint = stringResource(R.string.look_yesterday_hint)) {
          store.set(look.copy(againstYesterday = it))
        }
      }
      home.choices.currentPlace?.let { FarBeaches(it, home.choices, nearby) }

      BlockTitle(stringResource(R.string.look_certainty_title))
      LineList {
        val appStore = AppSettingsStore.of(LocalContext.current)
        val app by appStore.settings.collectAsStateWithLifecycle()
        SwitchRow(stringResource(R.string.look_certainty), app.iconCertainty) { appStore.set(app.copy(iconCertainty = it)) }
      }
      SettingHint(R.string.look_certainty_hint)
      SettingHint(R.string.look_hint)
    }
  }
}

/**
 * The blocks of the Accueil of [place]: four ready made to start from, the blocks shown in their order (a handle to move one, a cross to
 * take it off, a touch for the settings of one that has some), the drawer of all of them ([BlocksSheet]), whether all this is for that place
 * alone, and the way back to the first Accueil. A start chosen over blocks one had arranged can be taken back.
 */
@Composable
private fun BlocksChoice(place: FollowedPlace?, nearby: NearbyViewModel, open: HomeLinks) {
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

  OrderTitle(R.string.look_blocks)
  LineList {
    OrderedRows(look.drawn, { it.key }, { stringResource(blockLabel(it)) }, { from, to -> set(look.move(from, to).layout) }) { _, b ->
      val name = stringResource(blockLabel(b))
      BlockRow(
        if (b == HomeBlock.Go) stringResource(R.string.look_block_go_name) else name,
        said = stringResource(R.string.home_remove, name),
        sub =
          when (b) {
            HomeBlock.Hours -> stripSaid(look, days = false)
            HomeBlock.Days -> stripSaid(look, days = true)
            HomeBlock.DayHours -> pluralStringResource(R.plurals.lines_count, look.lines.size, look.lines.size)
            else -> null
          },
        onOpen =
          when (b) {
            HomeBlock.Hours -> ({ open.strip(false) })
            HomeBlock.Days -> ({ open.strip(true) })
            HomeBlock.DayHours -> open.lines
            else -> null
          },
        // One block stays, or there would be no Accueil.
        onRemove = if (!look.last(b)) ({ set(look.show(b, false).layout) }) else null,
      )
    }
  }

  AccentAction(R.drawable.ic_add, stringResource(R.string.home_add)) { adding = true }
  if (adding) BlocksSheet(place, look, nearby, open.spots, set) { adding = false }

  // The strips this Accueil does not have: their drawing is that of every place, and of the sheet of a town on the map.
  val away = stripsAway(look)
  if (away.isNotEmpty()) {
    LineList {
      away.forEachIndexed { i, b ->
        if (i > 0) RowRule()
        val days = b == HomeBlock.Days
        LinkRow(stringResource(blockLabel(b)), stripSaid(look, days)) { open.strip(days) }
      }
    }
    SettingHint(R.string.look_strips_away)
  }

  if (place != null) {
    LineList {
      SwitchRow(stringResource(R.string.home_only_here, place.place.label), own, hint = stringResource(if (own) R.string.home_only_here_on else R.string.home_only_here_off)) { on ->
        if (on) store.keepOnlyAt(place.key) else store.share(place.key)
      }
    }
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
  FarRows(place, choices, nearby, offered = lookAt(place).shows(HomeBlock.Go))
}

/** The switches of the beaches and ski areas followed far from [place]: the same choice for the Accueil and for « Sorties », which has it at its foot. */
@Composable
internal fun FarRows(place: FollowedPlace, choices: Choices, nearby: NearbyReads, offered: Boolean) {
  val store = HomeLookStore.of(LocalContext.current)
  val look by store.look.collectAsStateWithLifecycle()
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
  LineList {
    far.forEachIndexed { i, (key, name, km) ->
      if (i > 0) RowRule()
      SwitchRow("$name · ${Words.km(km)}", key in look.farBeaches) { on -> store.set(store.look.value.fromAfar(key, on)) }
    }
  }
  SettingHint(R.string.look_far_hint)
}

/** The tabs of the drawer and the families each holds. */
private val SHELVES = listOf(listOf(BlockFamily.Weather), listOf(BlockFamily.Sea, BlockFamily.Surf), listOf(BlockFamily.Mountain))

/** Every block by what it tells, to add or to take off: the drawer « Ajouter un bloc », opened on the weather. */
@Composable
private fun BlocksSheet(place: FollowedPlace?, look: HomeLook, nearby: NearbyViewModel, onSpots: () -> Unit, set: (HomeLayout) -> Unit, onClose: () -> Unit) {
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
        onSpots()
      }
  }
}

/** The hours and the days this [look] does not show: their drawing, which other places and the map have, stays within reach. */
internal fun stripsAway(look: HomeLook): List<HomeBlock> = listOf(HomeBlock.Hours, HomeBlock.Days).filterNot(look::shows)

/** « Nuages, 72 heures »: how the hours or the [days] are drawn, and how much of them. */
@Composable
private fun stripSaid(look: HomeLook, days: Boolean): String {
  val long = if (days) pluralStringResource(R.plurals.look_days_long, look.daysShown, look.daysShown) else pluralStringResource(R.plurals.look_hours_long, look.hoursShown, look.hoursShown)
  return stringResource(R.string.look_strip, stringResource(styleLabel(if (days) look.days else look.hours)), long)
}

/**
 * A block in the list: its [name], what is chosen in it ([sub]) and the way to its settings ([onOpen]), and the cross that takes it off ([said]:
 * what a screen reader says); none on the last one ([onRemove] null).
 */
@Composable
internal fun BlockRow(name: String, said: String, sub: String? = null, onOpen: (() -> Unit)? = null, onRemove: (() -> Unit)?) {
  Row(
    Modifier.fillMaxWidth()
      .then(if (onOpen != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onOpen) else Modifier)
      .heightIn(min = 52.dp)
      .padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(name, color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge)
      if (sub != null) Text(sub, color = VigieColors.Text3, style = MaterialTheme.typography.bodyMedium)
    }
    if (onOpen != null) Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(16.dp))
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
