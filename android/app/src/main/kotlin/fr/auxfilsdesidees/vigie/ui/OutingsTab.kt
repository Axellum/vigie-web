package fr.auxfilsdesidees.vigie.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.Favourites
import fr.auxfilsdesidees.vigie.data.FollowedArea
import fr.auxfilsdesidees.vigie.data.FollowedBeach
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.GoMountain
import fr.auxfilsdesidees.vigie.data.GoOrNot
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.Outing
import fr.auxfilsdesidees.vigie.data.PlaceAsks
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.CoverGo
import fr.auxfilsdesidees.vigie.ui.board.FamilyIcon
import fr.auxfilsdesidees.vigie.ui.board.ListedBeach
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.OutingsBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaCover
import fr.auxfilsdesidees.vigie.ui.board.SkiCover
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.board.toneOf
import fr.auxfilsdesidees.vigie.ui.map.RouteFormat
import fr.auxfilsdesidees.vigie.ui.scene.BeachKinds
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.MountainKinds
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.Still
import fr.auxfilsdesidees.vigie.ui.scene.StillPicture

/*
 * « Sorties » (the author, 2027-01-01): the sea, the mountain and the saved trips on one page, a card each with its answer; a touch opens its page. Where a
 * place has one of them alone, its page opens at once ([OutingsBoard.direct]), with « ‹ Sorties » for the rest. What is shown is chosen at the foot.
 */

private const val MIN = 60L

/** The weather is read for this many trips, the first ones: each asks the server for its whole way every 5 minutes. The map tells that of the others. */
private const val TRIPS_READ = 5

/** What a touch elsewhere asks « Sorties » to open, in the place whose key is [place]; null, in the one shown. */
data class AskedOuting(val outing: Outing, val place: String?)

/** Goes from a page of « Sorties » back to its cards; null everywhere else. */
internal val LocalOutingsBack = staticCompositionLocalOf<(() -> Unit)?> { null }

/** What the page opens around it. [trip]: a saved trip, for its departure when it leaves soon; [newTrip]: the map, to draw one; [places]: « Lieux », where beaches and areas are followed. */
internal class OutingLinks(
  val beach: (FollowedBeach) -> Unit,
  val area: (FollowedArea) -> Unit,
  val trip: (SavedRoute, leavesUtc: Long?) -> Unit,
  val newTrip: () -> Unit,
  val places: () -> Unit,
)

/** The chip « ‹ Sorties », first of the row of a page. */
@Composable
internal fun OutingsBackChip(ground: Color, edge: Color, ink: Color, onBack: () -> Unit) {
  val shape = RoundedCornerShape(50)
  Row(
    Modifier.height(33.dp).clip(shape).background(ground).border(1.dp, edge, shape).clickable(role = Role.Button, onClick = onBack).padding(start = 7.dp, end = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Icon(painterResource(R.drawable.ic_back), null, tint = ink, modifier = Modifier.size(15.dp))
    Text(stringResource(R.string.tab_outings), color = ink, fontSize = fs(13f), fontWeight = FontWeight.Medium, maxLines = 1)
  }
}

/** The same over a page without a picture, whose chips are its own. */
@Composable
internal fun OutingsBackLine() {
  val back = LocalOutingsBack.current ?: return
  val pal = BoardPalette.current
  OutingsBackChip(pal.text.copy(alpha = 0.06f), pal.rule, pal.text, back)
}

/** The switches of what « Sorties » shows, here and in the settings. */
@Composable
internal fun OutingSwitches(s: AppSettings, set: (AppSettings) -> Unit) {
  LineList {
    Outing.entries.forEachIndexed { i, o ->
      if (i > 0) RowRule()
      SwitchRow(stringResource(outingLabel(o)), s.shows(o)) { set(s.show(o, it)) }
    }
  }
}

private fun outingLabel(o: Outing): Int =
  when (o) {
    Outing.Sea -> R.string.tab_sea
    Outing.Mountain -> R.string.outing_mountain
    Outing.Trips -> R.string.outing_trips
  }

/** What « Sorties » shows from elsewhere where the place has none of its own; [known]: all that tells it was read, or failed. */
private class Elsewhere(val beach: FollowedBeach?, val area: FollowedArea?, val known: Boolean)

/**
 * The beach and the ski area followed elsewhere, by the rule of the Accueil ([GoOrNot.onHome]: within 60 km, farther when it is asked for). A followed
 * place that is at a beach or at an area itself counts, without a star: the catalogues of all are awaited.
 */
@Composable
private fun elsewhere(place: FollowedPlace, choices: Choices, around: Around, now: Long, nearby: NearbyReads): Elsewhere {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val afar = lookAt(place).farBeaches
  val beaches = followedBeaches(place, choices, nearby)
  val areas = followedAreas(place, choices, now, nearby)
  val at = place.place
  val beach = remember(beaches, at, afar, around) { if (around.sea != null) null else GoOrNot.followedBeach(at, !beaches.inland, GoOrNot.onHome(at, beaches.beaches, afar)) }
  val area = remember(areas, at, afar, around) { if (around.ski || !areas.known) null else GoMountain.areaFor(at, null, GoOrNot.onHome(at, areas.areas, afar)) }
  val base = nearby.baseUrl
  val spots = Favourites.spots(choices).isNotEmpty()
  val known =
    if (!around.known) false
    else {
      val others = choices.places.map { it.place }
      val sea = around.sea != null || !OutingsBoard.awaitsOthers(beaches.inland, own = false) || others.filter { NearbyParser.hasBathingSites(it.lat, it.lon) }.none { reads[NearbyReader.beaches(base, it.lat, it.lon).first].waiting } && !(spots && reads[NearbyReader.spots(base).first].waiting)
      val ski = around.ski || !OutingsBoard.awaitsOthers(areas.known, areas.own != null) || others.filter { NearbyParser.inMainland(it.lat, it.lon) }.none { reads[NearbyReader.areas(base, it.lat, it.lon).first].waiting }
      sea && ski
    }
  return Elsewhere(beach, area, known)
}

/**
 * The tab « Sorties » of [place]: its cards, or the page one of them opens ([page]), which is the one kept in [view]: null, as [OutingsBoard.direct] has it;
 * [OutingsBoard.CARDS], the cards. [asked]: what a touch elsewhere or a notification opens. [card]: the top of a page without a picture.
 */
@Composable
internal fun OutingsPage(
  place: FollowedPlace,
  state: HomeState.Ready,
  choices: Choices,
  sea: SeaReads,
  nearby: NearbyReads,
  view: String?,
  onView: (String?) -> Unit,
  asked: Outing?,
  onAsked: () -> Unit,
  links: OutingLinks,
  card: @Composable (@Composable () -> Unit) -> Unit,
  page: @Composable (NearbyBoard.Fourth) -> Unit,
) {
  val at = place.place
  val now = rememberWallNowUtc()
  val store = AppSettingsStore.of(LocalContext.current)
  val settings by store.settings.collectAsStateWithLifecycle()
  val around = aroundOf(at, place.spots.isNotEmpty(), nearby)
  val far = elsewhere(place, choices, around, now, nearby)
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val tripReader = LocalGoTrip.current
  val saved = tripReader?.routes?.collectAsStateWithLifecycle()?.value.orEmpty()
  val trips = if (settings.shows(Outing.Trips)) saved else emptyList()
  val beaches = reads[NearbyReader.beaches(nearby.baseUrl, at.lat, at.lon).first].of<Catalogue<NearBeach>>()?.items.orEmpty()
  val areas = reads[NearbyReader.areas(nearby.baseUrl, at.lat, at.lon).first].of<Catalogue<SkiArea>>()?.items.orEmpty()

  // What was asked for by its name opens its own page, whatever the cards show; that page then takes the name.
  val shown = LocalPageShown.current
  val spot by sea.askedSpot.collectAsStateWithLifecycle()
  val beach by nearby.askedBeach.collectAsStateWithLifecycle()
  val area by nearby.askedArea.collectAsStateWithLifecycle()
  LaunchedEffect(shown, asked, spot, beach, area, beaches, areas) {
    if (!shown) return@LaunchedEffect
    if (asked != null) {
      onView(asked.key)
      onAsked()
    }
    if (spot in place.spots || beaches.any { it.id == beach }) onView(Outing.Sea.key) else if (areas.any { it.id == area }) onView(Outing.Mountain.key)
  }

  val seaCard = settings.shows(Outing.Sea)
  val skiCard = settings.shows(Outing.Mountain)
  val own = listOfNotNull(Outing.Sea.takeIf { seaCard && around.sea != null }, Outing.Mountain.takeIf { skiCard && around.ski })
  val others = trips.size + (if (seaCard && far.beach != null) 1 else 0) + (if (skiCard && far.area != null) 1 else 0)
  val direct = OutingsBoard.direct(own, others)
  // A beach of the list farther than those that make the page of the sea may be asked for by its name.
  val open =
    when (if (view == null) direct else OutingsBoard.pageOf(view)) {
      Outing.Sea -> around.sea ?: NearbyBoard.Fourth.Beaches.takeIf { beaches.isNotEmpty() }
      Outing.Mountain -> NearbyBoard.Fourth.Ski.takeIf { around.ski }
      else -> null
    }
  // Nothing is shown before what may stand beside is known: the page would change under the finger.
  val waits = if (view == null) !(around.known && far.known) else open == null && view != OutingsBoard.CARDS && !around.known
  if (waits) return card { Text(stringResource(R.string.loading), color = BoardPalette.current.t2, fontSize = fs(15f)) }
  if (open != null) {
    val back = { onView(OutingsBoard.CARDS) }
    BackHandler(enabled = shown && view.orEmpty().startsWith(OutingsBoard.CARDS), onBack = back)
    CompositionLocalProvider(LocalOutingsBack provides back) { page(open) }
    return
  }
  var choosing by rememberSaveable(place.key) { mutableStateOf(false) }
  card {
    Column(verticalArrangement = Arrangement.spacedBy(gapDp(10))) {
      var any = false
      if (seaCard) {
        val own0 = around.sea
        if (own0 != null) {
          any = true
          OwnSea(place, state, own0, beaches, sea, nearby, now) { onView(OutingsBoard.fromCard(Outing.Sea)) }
        } else
          far.beach?.let { b ->
            any = true
            FarSea(place, state, b, choices, sea, nearby, now, links.beach)
          }
      }
      if (skiCard) {
        val kept by nearby.kept.collectAsStateWithLifecycle()
        val mine = if (around.ski) areas.firstOrNull { it.id in kept } ?: areas.firstOrNull() else null
        if (mine != null) {
          any = true
          Mountain(place, mine, mine.id in kept, state.snapshot.point.serverUtc, nearby, now) { onView(OutingsBoard.fromCard(Outing.Mountain)) }
        } else
          far.area?.let { a ->
            any = true
            Mountain(place, a.area, a.starred, state.snapshot.point.serverUtc, nearby, now) { links.area(a) }
          }
      }
      if (settings.shows(Outing.Trips)) {
        trips.forEachIndexed { i, trip -> TripCard(trip, requireNotNull(tripReader), i < TRIPS_READ, state, now, links.trip) }
        if (trips.isEmpty() && !any) NoOuting()
        PageButton(stringResource(if (trips.isEmpty()) R.string.outing_first_trip else R.string.outing_new_trip), links.newTrip)
      } else if (!any) Text(stringResource(R.string.outings_empty), color = BoardPalette.current.t2, fontSize = fs(15f))
      Quiet(R.drawable.ic_add, stringResource(R.string.outings_add), links.places)
      Quiet(R.drawable.ic_tune, stringResource(R.string.outings_choose)) { choosing = true }
    }
  }
  if (choosing)
    AddSheet(stringResource(R.string.outings_choice), { choosing = false }) {
      OutingSwitches(settings, store::set)
      FarRows(place, choices, nearby, offered = true)
    }
}

/** The beach of the place its page opens on: the first spot followed, else the first of the list. */
@Composable
private fun OwnSea(place: FollowedPlace, state: HomeState.Ready, kind: NearbyBoard.Fourth, beaches: List<NearBeach>, sea: SeaReads, nearby: NearbyReads, now: Long, onOpen: () -> Unit) {
  val kept by nearby.kept.collectAsStateWithLifecycle()
  if (kind == NearbyBoard.Fourth.Sea) SpotCard(place, state, place.spots.first(), state.snapshot.spots.firstOrNull { it.id == place.spots.first() }?.name, sea, nearby, now, onOpen = onOpen)
  else ListedBeach.first(ListedBeach.chips(beaches, kept, null))?.let { ListedCard(place, state, it, null, nearby, now, onOpen = onOpen) }
}

/**
 * A beach followed elsewhere, from its spot or from the list of the place that shows it. A followed place that is at a beach itself names none: its card is
 * that of its first spot, else of its nearest open beach, and its page opens on that one ([OutingsBoard.beachAt]).
 */
@Composable
private fun FarSea(place: FollowedPlace, state: HomeState.Ready, b: FollowedBeach, choices: Choices, sea: SeaReads, nearby: NearbyReads, now: Long, onOpen: (FollowedBeach) -> Unit) {
  val name = GoBlock.nameOf(b)
  val spot = b.spot
  if (spot != null) return SpotCard(place, state, spot.id, name, sea, nearby, now) { onOpen(b) }
  val holder = choices.places.firstOrNull { it.key == b.holder }
  val own = b.beachId == null
  val first = holder?.spots?.firstOrNull()
  if (own && first != null) return SpotCard(place, state, first, null, sea, nearby, now, near = b.at.name) { onOpen(b) }
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val listed =
    remember(b, choices.places, reads) {
      fun around(p: FollowedPlace) = reads[NearbyReader.beaches(nearby.baseUrl, p.place.lat, p.place.lon).first].of<Catalogue<NearBeach>>()?.items.orEmpty()
      if (own) holder?.let { OutingsBoard.beachAt(it.place, around(it)) } else choices.places.firstNotNullOfOrNull { p -> around(p).firstOrNull { it.id == b.beachId } }
    }
  if (listed != null) ListedCard(place, state, listed, name.takeIf { !own }, nearby, now, near = b.at.name.takeIf { own }) { onOpen(b.copy(beachId = listed.id)) }
}

/** How far [lat], [lon] is from the place; nothing under a kilometre. */
private fun away(place: FollowedPlace, lat: Double?, lon: Double?): String? =
  if (lat == null || lon == null) null else Geo.km(place.place.lat, place.place.lon, lat, lon).takeIf { it >= 1 }?.let { Lang.pick("à ${Words.km(it)}", "${Words.km(it)} away") }

/** « Hossegor · à 32 km ». */
private fun whereIs(near: String?, away: String?): String? = listOfNotNull(near, away).joinToString(" · ").ifEmpty { null }

@Composable
private fun SpotCard(place: FollowedPlace, state: HomeState.Ready, id: String, name: String?, sea: SeaReads, nearby: NearbyReads, now: Long, near: String? = null, onOpen: () -> Unit) {
  LaunchedEffect(id, state.snapshot.point.serverUtc) { sea.ask(id, 10 * MIN) }
  val read by sea.beaches.collectAsStateWithLifecycle()
  val b = read[id]?.beach
  val said = name ?: b?.spot?.name ?: stringResource(R.string.tab_sea)
  BeachCard(place, state, b, said, whereIs(near, away(place, b?.spot?.lat, b?.spot?.lon)), read[id]?.failed == true, state.snapshot.point.utcOffsetS, nearby, null, now, onOpen)
}

@Composable
private fun ListedCard(place: FollowedPlace, state: HomeState.Ready, b: NearBeach, name: String?, nearby: NearbyReads, now: Long, near: String? = null, onOpen: () -> Unit) {
  val read = listedRead(b, nearby, state.snapshot.point.serverUtc, now)
  BeachCard(place, state, read.beach, name ?: b.name, whereIs(near, away(place, b.lat, b.lon)), read.weather?.failed == true, read.offsetS, nearby, read.weather, now, onOpen, b)
}

/** The card of a beach: its drawing at the hour under way, its answer and the figures of its page. */
@Composable
private fun BeachCard(
  place: FollowedPlace,
  state: HomeState.Ready,
  beach: Beach?,
  name: String,
  where: String?,
  failed: Boolean,
  offsetS: Int,
  nearby: NearbyReads,
  weather: NearbyRead?,
  now: Long,
  onOpen: () -> Unit,
  listed: NearBeach? = null,
) {
  val drawn = remember(beach?.spot, listed) { if (listed != null) DrawnScenes.beachListed(listed.lat, listed.lon) ?: BeachKinds.of(listed) else beach?.spot?.let { DrawnScenes.beachOf(it) ?: BeachKinds.of(it) } }
  val go = beach?.let { beachGo(state, place, it, name, now, nearby, weather) }
  OutingCard(
    name = name,
    where = where,
    weather = beach?.let { remember(it, now, Lang.en, Units.temp) { SeaCover.weather(it, now, false) } },
    still = if (beach != null && drawn != null) Still(drawn, DrawnScenes.spotAsk(beach, now, now, offsetS)) else null,
    plain = R.drawable.go_beach_clear,
    go = go,
    figures = beach?.let { remember(it, now, offsetS, Lang.en, Units.wind, Units.height) { SeaCover.figures(it, now, offsetS) } }.orEmpty(),
    status = waitingWords(beach != null, failed),
    credit = drawn?.let(DrawnScenes::reliefCredit),
    onOpen = onOpen,
  )
}

/** The card of a ski area: its drawing, its answer in the season and the figures of its page. What it reads is what that page reads. */
@Composable
private fun Mountain(place: FollowedPlace, a: SkiArea, kept: Boolean, placeReadUtc: Long, nearby: NearbyReads, now: Long, onOpen: () -> Unit) {
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val footM = a.footM
  val topM = a.topM
  val whole = footM != null && topM != null && footM < topM
  val topAsk = NearbyReader.height(base, a, topM).first
  val footAsk = if (whole) NearbyReader.height(base, a, footM).first else null
  val snowAsk = if (whole && footM >= 0) PlaceAsks.snow(base, a, footM, topM) else null
  AskAgain(a.id, placeReadUtc, nearby) { pulled ->
    nearby.askEnds(a, 15 * MIN, pulled)
    val bulletin = NearbyReader.avalanches(base, a)
    nearby.ask(bulletin, 30 * MIN, NearbyParser::bulletin, pulled || dangerOver(reads[bulletin.first], now))
    snowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow, pulled) }
  }
  val snow = snowAsk?.let { reads[it.first].of<SnowDepth>() }
  val belowAsk = snowBelowAsk(base, a, snow)
  AskAgain(belowAsk?.first, placeReadUtc, nearby) { pulled -> belowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow, pulled) } }
  val below = belowAsk?.let { reads[it.first].of<SnowDepth>() }
  val top = reads[topAsk].of<PointNow>()
  val foot = footAsk?.let { reads[it].of<PointNow>() }
  val drawn = remember(a) { DrawnScenes.mountainOf(a.id) ?: MountainKinds.of(a) }
  val h = remember(top, foot, now) { MountainSection.hours(top, foot, now) }.firstOrNull()
  val waits = snowAsk != null && reads[snowAsk.first].waiting || belowAsk != null && reads[belowAsk.first].waiting
  val still =
    if (drawn == null || top == null || h == null || waits) null
    else {
      val villageM = DrawnScenes.mountainOf(a.id)?.villageM
      val ask = SceneAsk(DrawnScenes.instant(h.ts, now), top.utcOffsetS, DrawnScenes.mountainWeather(foot ?: top, h, foot != null, footM, topM, villageM, now), snowFromM = DrawnScenes.snowFromM(snow, below))
      Still(drawn, MountainKinds.onto(drawn, footM, topM, ask))
    }
  val heights = if (whole) "${NearbyBoard.thousands(footM)}–${NearbyBoard.metres(topM)}" else null
  OutingCard(
    name = NearbyBoard.shortName(a.name),
    where = listOfNotNull(away(place, a.lat, a.lon), heights).joinToString(" · ").ifEmpty { null },
    weather = if (top != null && h != null) remember(h, top, foot, Lang.en, Units.temp) { SkiCover.weather(h, top, foot, false) } else null,
    still = still,
    plain = R.drawable.go_mountain_clear,
    go = areaGo(place, a, kept, snow, below, now, nearby),
    figures = if (top != null && h != null) remember(h, top, snow, now, Lang.en, Units.wind) { SkiCover.figures(h, top, snow, now, top.utcOffsetS) } else emptyList(),
    status = waitingWords(top != null, reads[topAsk]?.failed == true),
    credit = drawn?.let(DrawnScenes::reliefCredit),
    onOpen = onOpen,
  )
}

@Composable
private fun waitingWords(read: Boolean, failed: Boolean): String? = if (read) null else stringResource(if (failed) R.string.sea_unread else R.string.sea_loading)

private val CARD_SHAPE = RoundedCornerShape(16.dp)

/** The ground of every card: the whole of it is one button. */
@Composable
private fun CardGround(onOpen: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
  val pal = BoardPalette.current
  Column(
    Modifier.fillMaxWidth().clip(CARD_SHAPE).background(pal.text.copy(alpha = 0.05f)).border(1.dp, pal.rule, CARD_SHAPE).clickable(role = Role.Button, onClick = onOpen).semantics(mergeDescendants = true) {},
    content = content,
  )
}

/** The name over the picture with the weather beside it, then the answer and three figures under it. [plain]: the picture where none is drawn; [status]: what is said while nothing is read. */
@Composable
private fun OutingCard(
  name: String,
  where: String?,
  weather: CoverWeather?,
  still: Still?,
  @DrawableRes plain: Int,
  go: CoverGo?,
  figures: List<CoverFigure>,
  status: String?,
  credit: String?,
  onOpen: () -> Unit,
) {
  val pal = BoardPalette.current
  CardGround(onOpen) {
    Box(Modifier.fillMaxWidth().heightIn(min = 150.dp)) {
      val image: @Composable () -> Unit = { Image(painterResource(plain), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
      if (still != null) StillPicture(still, Modifier.matchParentSize(), image) else Box(Modifier.matchParentSize()) { if (status == null) image() else Spacer(Modifier.fillMaxSize().background(pal.text.copy(alpha = 0.05f))) }
      // White on the picture whatever its hour: the dark of its top is that of the covers.
      Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to CoverInk.Plate.copy(alpha = 0.72f), 0.45f to CoverInk.Plate.copy(alpha = 0.45f), 1f to Color.Transparent), RectangleShape))
      Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
          Text(name, color = Color.White, fontSize = fs(20f), lineHeight = fs(24f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
          if (where != null) Text(where, color = Color.White, fontSize = fs(13f), fontWeight = FontWeight.Medium)
        }
        if (weather != null) {
          if (weather.kind != null) FamilyIcon(weather.kind, 30.dp, BoardPalette.Dark)
          if (weather.temp != null) Text(weather.temp, color = Color.White, fontSize = fs(24f), lineHeight = fs(28f), fontWeight = FontWeight.Bold, maxLines = 1)
        }
      }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      if (status != null) Text(status, color = pal.t2, fontSize = fs(15f))
      if (go != null) AnswerLine(go.words)
      if (figures.isNotEmpty())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          figures.forEach { f ->
            Column(Modifier.weight(1f)) {
              Text(f.key, color = pal.t3, fontSize = fs(12f), lineHeight = fs(15f), maxLines = 1, overflow = TextOverflow.Ellipsis)
              Text(f.value, color = pal.toneOf(f.tone), fontSize = fs(17f), lineHeight = fs(21f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
              f.detail?.let { Text(it, color = pal.t3, fontSize = fs(12f), lineHeight = fs(15f), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
          }
        }
      if (credit != null && still != null) Text(credit, color = pal.t4, fontSize = fs(10.5f), lineHeight = fs(13f))
    }
  }
}

/** « Plutôt oui : de 10 h à 16 h » on one line, its answer in bold; never two colons in it. */
@Composable
private fun AnswerLine(words: GoWords, more: Boolean = true) {
  val pal = BoardPalette.current
  val rest = listOfNotNull(words.line, words.more.takeIf { more }).joinToString(", ") { it.replaceFirstChar(Char::lowercase) }
  Text(
    buildAnnotatedString {
      withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(words.head) }
      if (rest.isNotEmpty()) append((if (":" in rest) ", " else Lang.pick(" : ", ": ")) + rest)
    },
    color = pal.text,
    fontSize = fs(16f),
    lineHeight = fs(21f),
    fontWeight = FontWeight.Medium,
  )
}

/**
 * A saved trip: its name, its answer, the rain along the way and its hours, for its next departure when one is near, else leaving now. Its weather is read
 * ([reads]) as on the Accueil, by who has an account; without one the map tells it, a touch away.
 */
@Composable
private fun TripCard(trip: SavedRoute, reader: GoTripViewModel, reads: Boolean, state: HomeState.Ready, now: Long, open: (SavedRoute, Long?) -> Unit) {
  val pal = BoardPalette.current
  val snap = state.snapshot
  val mine = remember(reader, trip) { reader.of(trip) }
  val serverNow = GoBlock.nowUtc(snap, now)
  val ahead by rememberUpdatedState(serverNow - now)
  val leaves = remember(trip, serverNow) { RouteStore.nextDeparture(trip, GoBlock.WAY, serverNow) }
  val shown = LocalPageShown.current
  val owner = LocalLifecycleOwner.current
  LaunchedEffect(trip, leaves, mine, owner, shown, reads) { if (reads && shown && trip.samples.size >= 2) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { mine.follow(trip, leaves) { ahead } } }
  val read by mine.read.collectAsStateWithLifecycle()
  val card = remember(state, read, trip, now) { read?.takeIf { it.trip == trip }?.let { GoBlock.trip(it, snap, now) } }
  val leavesUtc = card?.leavesUtc
  val offset = card?.offsetS ?: leaves?.offsetS ?: snap.point.utcOffsetS
  val rain = remember(read, trip, card) { if (card == null) emptyList() else read?.weather?.let { OutingsBoard.rain(trip, it, leavesUtc ?: serverNow) }.orEmpty() }
  CardGround({ open(trip, leavesUtc) }) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(R.drawable.ic_route), null, tint = pal.accent, modifier = Modifier.size(18.dp))
        Text(trip.name.ifBlank { trip.waypoints.mapNotNull { it.label }.joinToString(" → ") }, color = pal.text, fontSize = fs(18f), lineHeight = fs(22f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_chevron), null, tint = pal.t3, modifier = Modifier.size(16.dp))
      }
      if (card != null) AnswerLine(GoWords.of(card.answer, offset, leavesUtc), more = leavesUtc == null)
      else Text(stringResource(if (reads && trip.samples.size >= 2 && mine.signedIn()) R.string.sea_loading else R.string.outing_trip_open), color = pal.t2, fontSize = fs(15f))
      if (rain.isNotEmpty())
        Row(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
          rain.forEach { p ->
            val mm = p.rainMmH
            Spacer(Modifier.weight(p.lengthM.toFloat()).fillMaxSize().background(if (mm == null) pal.text.copy(alpha = 0.08f) else if (mm < OutingsBoard.DRY_BELOW) pal.text.copy(alpha = 0.24f) else pal.rainOf(mm)))
          }
        }
      val ends = OutingsBoard.ends(leavesUtc, serverNow, trip.nominalDurationS, offset)
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val small: @Composable (String) -> Unit = { Text(it, color = pal.t3, fontSize = fs(12.5f), lineHeight = fs(16f)) }
        if (card != null) small(ends.first)
        small(RouteFormat.distance(trip.distanceM))
        small(if (card != null) ends.second else RouteFormat.duration(trip.nominalDurationS))
      }
    }
  }
}

/** Neither a beach, nor an area, nor a trip: what the page is for. */
@Composable
private fun NoOuting() {
  val pal = BoardPalette.current
  Column(
    Modifier.fillMaxWidth().clip(CARD_SHAPE).background(pal.text.copy(alpha = 0.05f)).padding(horizontal = 24.dp, vertical = 22.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Icon(painterResource(R.drawable.ic_route), null, tint = pal.accent, modifier = Modifier.size(32.dp))
    Text(stringResource(R.string.outing_no_trip), color = pal.text, fontSize = fs(19f), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    Text(stringResource(R.string.outing_no_trip_hint), color = pal.t2, fontSize = fs(15f), lineHeight = fs(21f), textAlign = TextAlign.Center)
  }
}

@Composable
private fun PageButton(label: String, onClick: () -> Unit) {
  val pal = BoardPalette.current
  val shape = RoundedCornerShape(14.dp)
  Row(
    Modifier.fillMaxWidth().clip(shape).border(1.dp, pal.accent, shape).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(R.drawable.ic_add), null, tint = pal.accent, modifier = Modifier.size(18.dp))
    Text(label, color = pal.accent, fontSize = fs(16f), fontWeight = FontWeight.Bold)
  }
}

@Composable
private fun Quiet(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
  val pal = BoardPalette.current
  Row(
    Modifier.fillMaxWidth().clip(CARD_SHAPE).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(icon), null, tint = pal.t2, modifier = Modifier.size(16.dp))
    Text(label, color = pal.t2, fontSize = fs(14f), fontWeight = FontWeight.Bold)
  }
}
