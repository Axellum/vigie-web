package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import fr.auxfilsdesidees.vigie.ui.board.SkiCover
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.BlockFamily
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.Favourites
import fr.auxfilsdesidees.vigie.data.FollowedArea
import fr.auxfilsdesidees.vigie.data.FollowedBeach
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GoMountain
import fr.auxfilsdesidees.vigie.data.GoOrNot
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.HomeLookStore
import fr.auxfilsdesidees.vigie.data.HourLine
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.Outing
import fr.auxfilsdesidees.vigie.data.PlaceAsks
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.board.CoverGo
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.HomeCover
import fr.auxfilsdesidees.vigie.ui.board.HomeExtras
import fr.auxfilsdesidees.vigie.ui.board.HomeTileView
import fr.auxfilsdesidees.vigie.ui.board.HomeTiles
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.SectionHeader
import fr.auxfilsdesidees.vigie.ui.board.StaysNow
import fr.auxfilsdesidees.vigie.ui.board.SwellBlock
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes

private const val MIN = 60L

/** The look of the Accueil at a place: its own blocks when it has some, those of every place else. */
@Composable
internal fun lookAt(place: FollowedPlace?): HomeLook {
  val store = HomeLookStore.of(LocalContext.current)
  val look by store.look.collectAsStateWithLifecycle()
  val layouts by store.layouts.collectAsStateWithLifecycle()
  return look.with(place?.let { layouts[it.key] })
}

/** The ski area the blocks of the mountain tell of at a place: the first kept there (its star), else the nearest; null without one within 15 km. */
@Composable
internal fun skiAreaOf(place: FollowedPlace, nearby: NearbyReads): SkiArea? {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val areas = reads[NearbyReader.areas(nearby.baseUrl, place.place.lat, place.place.lon).first].of<Catalogue<SkiArea>>()?.items.orEmpty()
  return kept.firstNotNullOfOrNull { id -> areas.firstOrNull { it.id == id } } ?: areas.minByOrNull { it.distanceKm }
}

/** The added blocks that go on saying now when another hour is chosen: a water measured or worked out for now, a bulletin in force, the days to come. */
private val STAY_NOW = setOf(HomeBlock.Water, HomeBlock.Avalanches, HomeBlock.FreshSnow)

/** What a page of the Accueil opens from its blocks; null: nothing (the small Accueil of the settings). */
internal class HomeOpens(val hours: () -> Unit, val outing: (Outing) -> Unit, val spots: () -> Unit, val trip: (SavedRoute, leavesUtc: Long?) -> Unit, val beach: (FollowedBeach) -> Unit, val area: (FollowedArea) -> Unit)

/** The answers of « J'y vais ou pas ? » to draw, and the trip it tells of ([GoBlock.told]). */
private class GoShown(val cards: List<GoBlock.Card>, val trip: SavedRoute? = null)

/** The [beaches] followed, as far as they are read, and whether the place on show is at none ([inland]): false until those around it are read, it may be at one. */
internal class FollowedRead(val inland: Boolean, val beaches: List<FollowedBeach>)

/**
 * The beaches followed ([Favourites.beaches]), for [place]. Where they are is read once a day, with a copy on the phone:
 * the list of the surf spots, when some are followed, and the beaches around each followed place of France. None, and nothing is asked,
 * while [place] is not known to be at none, but for the settings ([anywhere]): they ask for all of it wherever they are opened, the beaches around
 * [place] too, which « J'y vais ou pas ? » alone asks for where spots are followed, and only once it is drawn.
 */
@Composable
internal fun followedBeaches(place: FollowedPlace, choices: Choices, nearby: NearbyReads, anywhere: Boolean = false): FollowedRead {
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  fun around(at: Place) = NearbyReader.beaches(base, at.lat, at.lon)
  fun beaches(at: Place) = reads[around(at).first].of<Catalogue<NearBeach>>()?.items
  val inland = beaches(place.place)?.let { !GoOrNot.atBeach(place.place, it) } == true
  val spots = NearbyReader.spots(base)
  val here = around(place.place)
  LaunchedEffect(here, anywhere) { if (anywhere) nearby.ask(here, 24 * 60 * MIN, NearbyParser::beaches) }
  LaunchedEffect(choices.places, inland, anywhere) {
    if (!inland && !anywhere) return@LaunchedEffect
    if (Favourites.spots(choices).isNotEmpty()) nearby.ask(spots, 24 * 60 * MIN, VigieParser::catalogue)
    choices.places.map { it.place }.filter { NearbyParser.hasBathingSites(it.lat, it.lon) }.forEach { nearby.ask(around(it), 24 * 60 * MIN, NearbyParser::beaches) }
  }
  return remember(choices.places, kept, reads, inland, anywhere) {
    FollowedRead(inland, if (inland || anywhere) Favourites.beaches(choices, reads[spots.first].of<List<CatalogueSpot>>().orEmpty(), kept) { beaches(it).orEmpty() } else emptyList())
  }
}

/**
 * The followed beach answered for while [place] is at none ([GoOrNot.followedBeach]): the nearest of those within
 * [GoOrNot.NEAR_KM] and of those kept from [afar]. The weather and the warnings of that one beach are read as often as on the site;
 * they have their copy on the phone. Null, and nothing of a beach is asked, without one.
 */
@Composable
private fun followedCard(place: FollowedPlace, choices: Choices, now: Long, nearby: NearbyReads, afar: Set<String>): GoBlock.Card? {
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val followed = followedBeaches(place, choices, nearby)
  val beach = remember(followed, place.place, afar) { GoOrNot.followedBeach(place.place, !followed.inland, GoOrNot.onHome(place.place, followed.beaches, afar)) } ?: return null
  val point = NearbyReader.followed(base, beach.at)
  val warnings = NearbyReader.followedWarnings(base, beach.at)
  LaunchedEffect(point.first, now) {
    nearby.ask(point, 15 * MIN, VigieParser::point)
    nearby.ask(warnings, 15 * MIN, VigieParser::vigilances)
  }
  return remember(beach, reads[point.first], reads[warnings.first], now) { GoBlock.followed(beach, reads[point.first], reads[warnings.first], now) }
}

/**
 * What « J'y vais ou pas ? » answers on the page of a [beach]: as the Accueil when [place] is at that one ([GoOrNot.sameShore]), else from the weather and the warnings of that
 * very beach, read as often as on the Accueil. Null while they are read, and where its position is not known. [weather]: the weather of that
 * beach where its page has read it already, which is then not asked again.
 */
@Composable
internal fun beachGo(state: HomeState.Ready, place: FollowedPlace, beach: Beach, name: String, now: Long, nearby: NearbyReads, weather: NearbyRead? = null): CoverGo? {
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val around = NearbyReader.beaches(base, place.place.lat, place.place.lon)
  val lat = beach.spot.lat
  val lon = beach.spot.lon
  val near = GoOrNot.sameShore(place.place, lat, lon)
  LaunchedEffect(around, near) { if (near) nearby.ask(around, 24 * 60 * MIN, NearbyParser::beaches) }
  val list = reads[around.first]
  val here =
    remember(state, place.place, list, near, now) {
      if (near) GoBlock.beach(state.snapshot, place.place, list.of<Catalogue<NearBeach>>()?.items.orEmpty(), state.warningsFailed, now) else null
    }
  if (here == null && (near && list.waiting || lat == null || lon == null)) return null
  val card =
    here
      ?: Place(name, requireNotNull(lat), requireNotNull(lon)).let { at ->
        val point = NearbyReader.followed(base, at)
        val warnings = NearbyReader.followedWarnings(base, at)
        LaunchedEffect(point.first, now) {
          if (weather == null) nearby.ask(point, 15 * MIN, VigieParser::point)
          nearby.ask(warnings, 15 * MIN, VigieParser::vigilances)
        }
        remember(at, weather ?: reads[point.first], reads[warnings.first], now) { GoBlock.followed(FollowedBeach(at, place.key), weather ?: reads[point.first], reads[warnings.first], now) }
      }
      ?: return null
  return coverGo(card, name, card.offsetS ?: state.snapshot.point.utcOffsetS)
}

/**
 * What « J'y vais ou pas ? » answers on the page of a ski [area], in the season of the snow: from what that page reads already, and the warnings
 * of the area, read as often as on the Accueil. Null while they are read.
 */
@Composable
internal fun areaGo(place: FollowedPlace, area: SkiArea, kept: Boolean, snow: SnowDepth?, below: SnowDepth?, now: Long, nearby: NearbyReads): CoverGo? {
  if (!GoMountain.inSnowSeason(now) || area.country != "FR") return null
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val told = remember(area, place.key, kept) { FollowedArea(area, place.key, kept) }
  val warnings = NearbyReader.followedWarnings(base, told.at)
  LaunchedEffect(warnings.first, now) { nearby.ask(warnings, 15 * MIN, VigieParser::vigilances) }
  val top = reads[NearbyReader.height(base, area, area.topM).first]
  val foot = reads[NearbyReader.height(base, area, area.footM).first]
  val bulletin = reads[NearbyReader.avalanches(base, area).first]
  val card = remember(told, top, foot, bulletin, reads[warnings.first], snow, below, now) { GoBlock.mountain(told, top, foot, bulletin, reads[warnings.first], DrawnScenes.snowFromM(snow, below), now) } ?: return null
  return coverGo(card, NearbyBoard.shortName(area.name), card.offsetS ?: 0).let { CoverGo(it.words, it.spoken, SkiCover.saysDanger(card.answer, card.tomorrow, area, bulletin.of<AvalancheBulletin>())) }
}

/** An answer as a cover says it, with its day when it is not today. */
private fun coverGo(card: GoBlock.Card, name: String, offsetS: Int): CoverGo {
  val words = GoWords.of(card.answer, offsetS)
  val shown = if (card.tomorrow) words.copy(head = "${GoWords.TOMORROW().replaceFirstChar { it.uppercase() }}, ${words.head.replaceFirstChar { it.lowercase() }}") else words
  return CoverGo(shown, words.spoken(card.subject, name, card.tomorrow))
}

/** The ski areas followed, as far as they are read: that of the place on show ([own]), and once those around it are read ([known]) the [areas] of the others. */
internal class FollowedAreas(val known: Boolean, val own: FollowedArea?, val areas: List<FollowedArea>)

/**
 * The ski areas followed ([Favourites.mountains]), for [place], in the season of the snow. Where they are is read once a day, with a copy
 * on the phone: the areas around [place], and those around the other followed places of France only while it is at none itself, but for the
 * settings ([anywhere]). Out of the season nothing is asked.
 */
@Composable
internal fun followedAreas(place: FollowedPlace, choices: Choices, now: Long, nearby: NearbyReads, anywhere: Boolean = false): FollowedAreas {
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val season = GoMountain.inSnowSeason(now)
  fun around(at: Place) = NearbyReader.areas(base, at.lat, at.lon)
  fun areas(at: Place) = reads[around(at).first].of<Catalogue<SkiArea>>()?.items
  val here = areas(place.place)
  val own = here?.let { GoMountain.areaAt(place.place, it, kept) }
  val others = (here != null && own == null) || anywhere
  LaunchedEffect(place.place.pointKey, season) { if (season) nearby.ask(around(place.place), 24 * 60 * MIN, NearbyParser::areas) }
  LaunchedEffect(choices.places, others, season) {
    if (others && season) choices.places.map { it.place }.filter { NearbyParser.inMainland(it.lat, it.lon) }.forEach { nearby.ask(around(it), 24 * 60 * MIN, NearbyParser::areas) }
  }
  return remember(choices.places, place.key, kept, reads, others, own, season) {
    if (!season) FollowedAreas(false, null, emptyList())
    else FollowedAreas(here != null, own?.let { FollowedArea(it, place.key, it.id in kept) }, if (others) Favourites.mountains(choices, kept) { areas(it).orEmpty() } else emptyList())
  }
}

/**
 * The answer of the ski area of [place], else of the nearest followed one within [GoOrNot.NEAR_KM] or kept from [afar]: its weather, its
 * bulletin and its warnings are read as often as on the site, and have their copy on the phone; the snow of its drawing once an hour. Null,
 * and nothing of an area is asked, without one.
 */
@Composable
private fun mountainCard(place: FollowedPlace, choices: Choices, now: Long, nearby: NearbyReads, afar: Set<String>): GoBlock.Card? {
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val followed = followedAreas(place, choices, now, nearby)
  val told =
    remember(followed, place.place, afar) { GoMountain.areaFor(place.place, followed.own, if (followed.known) GoOrNot.onHome(place.place, followed.areas, afar) else emptyList()) } ?: return null
  val a = told.area
  val heights = GoMountain.tellsHeights(a)
  val drawn = heights && DrawnScenes.mountainOf(a.id) != null
  val top = NearbyReader.height(base, a, a.topM).first
  val foot = NearbyReader.height(base, a, a.footM).first
  val bulletin = NearbyReader.avalanches(base, a)
  val warnings = NearbyReader.followedWarnings(base, told.at)
  val snowAsk = if (drawn) PlaceAsks.snow(base, a, requireNotNull(a.footM), requireNotNull(a.topM)) else null
  val snow = snowAsk?.let { reads[it.first].of<SnowDepth>() }
  val belowAsk = if (drawn) snowBelowAsk(base, a, snow) else null
  LaunchedEffect(a.id, now, belowAsk) {
    if (heights) nearby.askEnds(a, 15 * MIN)
    // One past its validity is asked again sooner, as on the Pistes page: that of tomorrow comes out in the afternoon.
    nearby.ask(bulletin, 15 * MIN, NearbyParser::bulletin, dangerOver(reads[bulletin.first], now))
    nearby.ask(warnings, 15 * MIN, VigieParser::vigilances)
    snowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow) }
    belowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow) }
  }
  val below = belowAsk?.let { reads[it.first].of<SnowDepth>() }
  return remember(told, reads[top], reads[foot], reads[bulletin.first], reads[warnings.first], snow, below, now) {
    GoBlock.mountain(told, reads[top], reads[foot], reads[bulletin.first], reads[warnings.first], DrawnScenes.snowFromM(snow, below), now)
  }
}

/**
 * What « J'y vais ou pas ? » answers at [place]: for its beach when it is at one, else for a followed one ([followedCard]); for its ski
 * area or a followed one, in the season of the snow ([mountainCard]); for the saved trip when there is one. Its own reads, only while the block is drawn: the beaches around a place whose spots are
 * followed, once a day (elsewhere they are read already, for « Sorties »), those of the followed beach, and the weather along the
 * trip, in front of the reader alone ([GoTripViewModel.follow]).
 */
@Composable
private fun goCards(state: HomeState.Ready, place: FollowedPlace, choices: Choices, now: Long, nearby: NearbyReads, afar: Set<String>): GoShown {
  val snap = state.snapshot
  val around = NearbyReader.beaches(nearby.baseUrl, place.place.lat, place.place.lon)
  val spots = place.spots.isNotEmpty()
  LaunchedEffect(around, spots) { if (spots) nearby.ask(around, 24 * 60 * MIN, NearbyParser::beaches) }
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val beach =
    remember(state, place.place, reads[around.first], now) { GoBlock.beach(snap, place.place, reads[around.first].of<Catalogue<NearBeach>>()?.items.orEmpty(), state.warningsFailed, now) } ?: followedCard(place, choices, now, nearby, afar)

  val mountain = mountainCard(place, choices, now, nearby, afar)

  val trips = LocalGoTrip.current ?: return GoShown(listOfNotNull(beach, mountain))
  val saved by trips.routes.collectAsStateWithLifecycle()
  val trip = remember(saved) { GoOrNot.tripOf(saved) }
  val owner = LocalLifecycleOwner.current
  val serverNow = GoBlock.nowUtc(snap, now)
  val ahead by rememberUpdatedState(serverNow - now)
  val leaves = remember(trip, serverNow) { trip?.let { RouteStore.nextDeparture(it, GoBlock.WAY, serverNow) } }
  val shown = LocalPageShown.current
  LaunchedEffect(trip, leaves, trips, owner, shown) { if (trip != null && shown) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) { trips.follow(trip, leaves) { ahead } } }
  val read by trips.read.collectAsStateWithLifecycle()
  val road = remember(state, read, trip, now) { read?.takeIf { it.trip == trip }?.let { GoBlock.trip(it, snap, now) } }
  return GoShown(listOfNotNull(beach, mountain, road), GoBlock.told(trip, road, trips.signedIn()))
}

/**
 * The blocks of the Accueil the weather of its place does not fill, for [look] at [place]: « J'y vais ou pas ? » where the place is at a
 * beach, one is followed or a trip is saved, which goes on saying now, or its departure ([goCards]); the day and its hours; the tide, the water, the surf and the swell of its first beach followed; the 0 °C, the avalanches and the fresh snow of its ski area. The day and the hour
 * are those of [chosen], in every block: the tide, the surf, the swell and the 0 °C are those of the hour [then] when it is not now; the
 * water, the avalanches and the snow of the days to come go on saying now. Only what a block or a line of the hours shown needs is read, as often as the Mer and Pistes pages read it: an Accueil without them asks for nothing more than before. A place
 * by the sea without a beach followed offers to choose one; far from the sea or from the mountain, their blocks leave their room.
 * [choices]: every place followed, for the beach answered for from afar. [drawing]: the picture over the page, which says the answer of what it shows
 * in place of its card, and only while the page is that of now; that card waits while the picture is not known. [pictured]: who the values of that picture are from, credited with those of the blocks.
 */
@Composable
internal fun homeExtras(state: HomeState.Ready, place: FollowedPlace, look: HomeLook, now: Long, chosen: HomeHour, sea: SeaReads, nearby: NearbyReads, opens: HomeOpens?, choices: Choices, then: Long? = null, drawing: HomeCover.Drawing = HomeCover.Drawing.None, pictured: PictureCredits? = null): Pair<HomeExtras, List<String>> {
  val snap = state.snapshot
  val bySea = BlockFamily.Sea in look.families || BlockFamily.Surf in look.families
  val seaBlocks = look.drawn.filter { it.family == BlockFamily.Sea || it.family == BlockFamily.Surf }
  val readAt = remember(place.key) { snap.point.serverUtc }
  val again = snap.point.serverUtc != readAt
  fun age(normal: Long) = if (again) MIN else normal

  val spot = place.spots.firstOrNull()?.takeIf { bySea }
  LaunchedEffect(spot, snap.point.serverUtc) { if (spot != null) sea.ask(spot, age(10 * MIN)) }
  val beaches by sea.beaches.collectAsStateWithLifecycle()
  val b = spot?.let { beaches[it] }
  val beach = b?.beach
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val base = nearby.baseUrl
  // By the sea, no beach followed: one line in the place of the first of its blocks, or under the hours when only their lines tell of it.
  val choose = bySea && place.spots.isEmpty() && reads[NearbyReader.beaches(base, place.place.lat, place.place.lon).first].of<Catalogue<NearBeach>>()?.items.orEmpty().any { it.sea }

  val mountain = look.drawn.any { it.family == BlockFamily.Mountain }
  LaunchedEffect(place.place.pointKey, mountain) { if (mountain) nearby.ask(NearbyReader.areas(base, place.place.lat, place.place.lon), 24 * 60 * MIN, NearbyParser::areas) }
  val area = if (mountain) skiAreaOf(place, nearby) else null
  val heights = HomeBlock.Freezing in look.drawn || HomeBlock.FreshSnow in look.drawn
  val danger = HomeBlock.Avalanches in look.drawn
  LaunchedEffect(area?.id, heights, danger, snap.point.serverUtc) {
    if (area == null) return@LaunchedEffect
    if (heights) nearby.askEnds(area, 15 * MIN)
    if (danger) nearby.ask(NearbyReader.avalanches(base, area), 30 * MIN, NearbyParser::bulletin)
  }
  val topRead = area?.let { reads[NearbyReader.height(base, it, it.topM).first] }
  val footRead = area?.footM?.takeIf { f -> area.topM != null && f < area.topM }?.let { reads[NearbyReader.height(base, area, it).first] }
  val bulletinRead = area?.let { reads[NearbyReader.avalanches(base, it).first] }
  val top = topRead.of<PointNow>()
  val foot = footRead.of<PointNow>()
  val bulletin = bulletinRead.of<AvalancheBulletin>()
  // A danger past its validity (a phone without a network since yesterday) is not the danger of now.
  val over = bulletin?.inForce(now) == false
  val off = snap.point.utcOffsetS

  // A tile once read, null when the answer has nothing for it; a title alone while it is being read, or « non lu ».
  fun tile(block: HomeBlock, at: Long = now): HomeTiles.Tile? =
    when (block.family) {
      BlockFamily.Sea,
      BlockFamily.Surf ->
        when {
          spot == null -> null
          beach == null -> HomeTiles.waiting(block, b?.failed == true)
          block == HomeBlock.Tide -> HomeTiles.tide(beach, if (at == now) now else Frise.tideInstant(at, now), off)
          block == HomeBlock.Water -> HomeTiles.water(beach, now)?.let { HomeTiles.aged(it, beach.readUtc, b?.failed == true || state.error != null, now, off) }
          else -> HomeTiles.surf(beach, now, off, at)
        }
      BlockFamily.Mountain ->
        when {
          area == null -> null
          block == HomeBlock.Avalanches -> if (bulletinRead?.known == true && !over) HomeTiles.avalanches(area, bulletin) else HomeTiles.waiting(block, over || bulletinRead?.failed == true)
          top == null && foot == null -> HomeTiles.waiting(block, topRead?.failed == true)
          block == HomeBlock.Freezing ->
            HomeTiles.freezing(area, top, foot, now, at)?.let { t ->
              // Judged by the temperatures of the two ends: as old as the older one. Another hour has only its forecast.
              val ends = listOfNotNull(topRead, footRead).filter { it.value != null }
              if (at != now) t else HomeTiles.aged(t, ends.minOf { it.readUtc }, ends.any { it.failed } || state.error != null, now, off)
            }
          else -> HomeTiles.freshSnow(area, top, now)
        }
      BlockFamily.Weather -> null
    }
  val openSea: (() -> Unit)? = opens?.takeIf { spot != null }?.let { o -> { o.outing(Outing.Sea) } }
  val go = if (HomeBlock.Go in look.drawn) goCards(state, place, choices, now, nearby, look.farBeaches) else GoShown(emptyList())
  val covered = go.cards.firstOrNull { HomeCover.answers(drawing, it) }
  val cards = go.cards.filter { it != covered && (it.trip != null || drawing != HomeCover.Drawing.Reading) }
  val openGo: ((GoBlock.Card) -> Unit)? = opens?.let { o -> { card -> card.trip?.let { o.trip(it, card.leavesUtc) } ?: card.area?.let(o.area) ?: card.followed?.let(o.beach) ?: o.outing(Outing.Sea) } }
  val skiAround = aroundOf(place.place, place.spots.isNotEmpty(), nearby).ski
  val openSki: (() -> Unit)? = opens?.takeIf { skiAround }?.let { o -> { o.outing(Outing.Mountain) } }

  val extras =
    HomeExtras(
      has = { block ->
        when {
          block == HomeBlock.Go -> cards.isNotEmpty()
          block == HomeBlock.DayHours -> true
          choose && block == seaBlocks.firstOrNull() -> true
          block == HomeBlock.Swell -> spot != null && (beach == null || SeaBoard.seaTiles(beach, now).isNotEmpty())
          else -> tile(block) != null
        }
      },
      toldTrip = go.trip,
      covered = covered,
      open = openGo,
    ) { block, modifier ->
      when {
        // A trip answered for its departure, which it tells, is not « maintenant ».
        block == HomeBlock.Go ->
          StaysNow(then != null && cards.any { it.leavesUtc == null }, modifier) {
            GoBlockView(cards, off, open = openGo)
          }
        block == HomeBlock.DayHours ->
          Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(stringResource(R.string.look_block_day_hours), BoardPalette.current, opens?.hours) {}
            // A place without a beach followed has no line of the sea; one line stays whatever was picked.
            val lines = look.lines.filter { spot != null || (it.family != BlockFamily.Sea && it.family != BlockFamily.Surf) }.ifEmpty { HourLine.START }
            DayHoursBlock(state, chosen, lines, beach, short = opens == null, top = top, foot = foot)
            if (choose && seaBlocks.isEmpty()) AccentAction(R.drawable.ic_add, stringResource(R.string.home_choose_beach), opens?.spots ?: {})
          }
        choose && block == seaBlocks.firstOrNull() -> Box(modifier) { AccentAction(R.drawable.ic_add, stringResource(R.string.home_choose_beach), opens?.spots ?: {}) }
        block == HomeBlock.Swell && beach != null && (then == null || SeaBoard.seaTiles(beach, then).isNotEmpty()) ->
          SwellBlock(beach, SeaBoard.shortName(beach.spot.name), then ?: now, if (openSea != null) modifier.clickable(role = Role.Button, onClick = openSea) else modifier)
        else -> {
          val follows = block !in STAY_NOW
          val shown =
            when {
              block != HomeBlock.Swell -> if (then != null && follows) tile(block, then) ?: tile(block)?.let { HomeTiles.nothing(block) } else tile(block)
              beach == null -> HomeTiles.waiting(block, b?.failed == true)
              else -> HomeTiles.nothing(block)
            }
          shown?.let { t ->
            val open = if (block.family == BlockFamily.Mountain) openSki else openSea
            StaysNow(then != null && !follows, modifier.holdHeight(remember(block) { intArrayOf(0) }, then != null)) { HomeTileView(t, Modifier, open) }
          }
        }
      }
    }
  val credits =
    listOfNotNull(
      beach?.let { SeaBoard.credits(it) },
      pictured?.sea,
      if (top != null || foot != null || bulletin != null || pictured?.mountain == true) NearbyBoard.skiCredit(bulletin?.attribution, pictured?.snow, (top ?: foot)?.provider ?: pictured?.weather) else null,
    )
      .distinct()
  return extras to credits
}
