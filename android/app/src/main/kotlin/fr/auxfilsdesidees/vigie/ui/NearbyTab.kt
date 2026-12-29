package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.BeachTide
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlaceAsks
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.board.AreasListView
import fr.auxfilsdesidees.vigie.ui.board.AroundBoardView
import fr.auxfilsdesidees.vigie.ui.board.BeachBoardView
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyChip
import fr.auxfilsdesidees.vigie.ui.board.NearbyChips
import fr.auxfilsdesidees.vigie.ui.board.SkiBoardView
import fr.auxfilsdesidees.vigie.ui.scene.DrawnBeach
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves

/*
 * The fourth tab when it is not « Mer » (NearbyBoard.fourth): « Plages » by the sea, « Pistes » near a ski area. Its reads go
 * through [NearbyViewModel], each asked when the page shows it; the catalogues are read once a day, the sea of the place every
 * 15 minutes, a beach every 10, the top and the foot of an area every 15, its bulletin every 30. After a pull to refresh of the
 * place (its point read again), what the page shows is read again after a minute.
 */

private const val MIN = 60L

/** The catalogues of a place, read once a day: what makes the fourth tab « Plages » or « Pistes ». Nothing is asked where spots are followed. */
@Composable
internal fun AskCatalogues(place: Place, followsSpots: Boolean, nearby: NearbyViewModel) {
  LaunchedEffect(place.pointKey, followsSpots) {
    if (followsSpots) return@LaunchedEffect
    nearby.ask(NearbyReader.beaches(nearby.baseUrl, place.lat, place.lon), 24 * 60 * MIN, NearbyParser::beaches)
    nearby.ask(NearbyReader.areas(nearby.baseUrl, place.lat, place.lon), 24 * 60 * MIN, NearbyParser::areas)
  }
}

/** What the fourth tab is at [place], from the catalogues read so far. */
@Composable
internal fun fourthOf(place: Place, followsSpots: Boolean, nearby: NearbyViewModel): NearbyBoard.Fourth {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  if (followsSpots) return NearbyBoard.Fourth.Sea
  val beaches = reads[NearbyReader.beaches(nearby.baseUrl, place.lat, place.lon).first].of<Catalogue<NearBeach>>()
  val areas = reads[NearbyReader.areas(nearby.baseUrl, place.lat, place.lon).first].of<Catalogue<SkiArea>>()
  return NearbyBoard.fourth(false, beaches?.items, areas?.items)
}

/** The page of the fourth tab under the head of the card: its chips, then the page of the chip chosen. */
@Composable
internal fun NearbyPage(fourth: NearbyBoard.Fourth, place: Place, placeRead: PointNow, nearby: NearbyViewModel) {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val base = nearby.baseUrl
  // A pull to refresh reads the place again: what the page shows is then read again after a minute.
  val firstRead = remember(place.pointKey) { placeRead.serverUtc }
  val again = placeRead.serverUtc != firstRead
  fun age(normal: Long) = if (again) MIN else normal
  val now = rememberWallNowUtc()
  val loading = stringResource(R.string.sea_loading)
  val unread = stringResource(R.string.sea_unread)
  fun status(name: String) = if (reads[name]?.failed == true) unread else loading
  fun point(name: String): PointNow? = reads[name].of<PointNow>()
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    when (fourth) {
      NearbyBoard.Fourth.Beaches -> {
        val items = reads[NearbyReader.beaches(base, place.lat, place.lon).first].of<Catalogue<NearBeach>>()?.items.orEmpty()
        var selected by rememberSaveable(place.pointKey) { mutableStateOf<String?>(null) }
        var showAll by rememberSaveable(place.pointKey) { mutableStateOf(false) }
        // The beach « J'y vais ou pas ? » answered for, once.
        val askedBeach by nearby.askedBeach.collectAsStateWithLifecycle()
        LaunchedEffect(askedBeach, items) {
          if (items.any { it.id == askedBeach }) {
            selected = askedBeach
            nearby.beachShown()
          }
        }
        val keptHere = kept.mapNotNull { id -> items.firstOrNull { it.id == id } }
        val opened = items.firstOrNull { it.id == selected }
        val chipBeaches = keptHere + listOfNotNull(opened?.takeIf { it !in keptHere })
        NearbyChips(
          listOf(NearbyChip(NearbyBoard.aroundChip())) + chipBeaches.map { NearbyChip(NearbyBoard.shortName(it.name), kept = it.id in kept) },
          if (opened == null) 0 else chipBeaches.indexOf(opened) + 1,
        ) { i -> selected = if (i == 0) null else chipBeaches[i - 1].id }
        if (opened == null) {
          val ask = NearbyReader.placeSea(base, place.lat, place.lon)
          LaunchedEffect(ask.first, again) { nearby.ask(ask, age(15 * MIN), VigieParser::point) }
          val calm = NearbyBoard.calmBeach(items, place.lat, place.lon)
          val around = point(ask.first)?.let { NearbyBoard.withSea(it, calm == null) }
          AroundBoardView(
            nearName = place.nearName,
            around = around,
            aroundStatus = status(ask.first),
            calm = calm,
            beaches = items,
            lat = place.lat,
            lon = place.lon,
            kept = kept,
            showAll = showAll,
            onShowAll = { showAll = true },
            onOpen = { selected = it.id },
            onStar = { nearby.toggle(it.id) },
            now = now,
            waves = DrawnScenes.beachAt(place.lat, place.lon)?.takeIf { DrawnScenes.onOpenSea(it, items, nearestIsCalm = calm != null) }?.let { wavesOf(it, nearby, ::age, again, now) } ?: SpotWaves.None,
          )
        } else {
          val b = opened
          val ask = NearbyReader.beach(base, b)
          val tideAsk = NearbyReader.tide(base, b, now)
          val bathAsk = NearbyReader.bathing(base, b)
          val hasTide = b.tellsSea && b.lat in 41.0..51.5 && b.lon in -5.5..9.8
          val bathing = NearbyParser.hasBathingSites(b.lat, b.lon)
          LaunchedEffect(ask.first, again) {
            nearby.ask(ask, age(10 * MIN), VigieParser::point)
            // The tide: Vigie has it in mainland France only (the sketch's rule), on the open sea. The bathing water: mainland France and the
            // five overseas departments, where the API lists the monitored bathing sites.
            if (hasTide) nearby.ask(tideAsk, age(30 * MIN), NearbyParser::tide)
            if (bathing) nearby.ask(bathAsk, 24 * 60 * MIN) { NearbyParser.bathingQuality(it, b.lat, b.lon) }
          }
          BeachBoardView(
            beach = b,
            where = NearbyBoard.beachWhere(b.distanceKm, NearbyBoard.at(place.lat, place.lon, b.lat, b.lon), b.sea, b.openSea == true),
            kept = b.id in kept,
            onStar = { nearby.toggle(b.id) },
            point = point(ask.first)?.let { NearbyBoard.withSea(it, b.tellsSea) },
            status = status(ask.first),
            tide = if (hasTide) reads[tideAsk.first].of<BeachTide>() else null,
            quality = if (bathing) reads[bathAsk.first].of<String>() else null,
            now = now,
            waves = DrawnScenes.beachListed(b.lat, b.lon)?.takeIf { b.tellsSea }?.let { wavesOf(it, nearby, ::age, again, now) } ?: SpotWaves.None,
          )
        }
      }
      NearbyBoard.Fourth.Ski -> {
        val areas = reads[NearbyReader.areas(base, place.lat, place.lon).first].of<Catalogue<SkiArea>>()?.items.orEmpty()
        if (areas.isNotEmpty()) SkiPage(areas, place, kept, reads, nearby, ::age, again, now, ::status)
      }
      NearbyBoard.Fourth.Sea -> Unit
    }
  }
}

/**
 * The waves of a beach drawn, hour by hour: those of its nearest surf spot, as on the site. Nothing of them is read but for the
 * drawing: the list of the spots once a day, then the hours of that one as often as the Mer tab reads its own. A copy that could not
 * be read again says its age, by the rule of that tab ([DrawnScenes.oldSince]).
 */
@Composable
internal fun wavesOf(beach: DrawnBeach, nearby: NearbyViewModel, age: (Long) -> Long, again: Boolean, now: Long): SpotWaves {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val spotsAsk = NearbyReader.spots(nearby.baseUrl)
  LaunchedEffect(spotsAsk.first) { nearby.ask(spotsAsk, 24 * 60 * MIN, VigieParser::catalogue) }
  val spots = reads[spotsAsk.first]
  val spot = spots.of<List<CatalogueSpot>>()?.let { DrawnScenes.spotOfWaves(it, beach) }
  val ask = spot?.let { NearbyReader.spotHours(nearby.baseUrl, it.id) }
  LaunchedEffect(ask?.first, again) { ask?.let { nearby.ask(it, age(10 * MIN), BeachParser::spotHours) } }
  val read = if (ask == null) spots else reads[ask.first]
  return when {
    read.waiting -> SpotWaves.Reading
    ask != null -> read.of<Catalogue<SeaHour>>()?.let { SpotWaves.Known(it.items, it.attribution, oldSince = DrawnScenes.oldSince(read?.readUtc ?: 0, read?.failed == true, now)) } ?: SpotWaves.Unread
    read.of<List<CatalogueSpot>>() == null -> SpotWaves.Unread
    else -> SpotWaves.None
  }
}

/**
 * What to ask for the snow between the village of an area drawn and its foot, once the [snow] of the area is read; null, nothing: the
 * area is not drawn, or what was read says enough.
 */
internal fun snowBelowAsk(base: String, area: SkiArea, snow: SnowDepth?): Pair<String, String>? {
  val villageM = DrawnScenes.askedBelow(area.id, area.footM, snow) ?: return null
  return area.topM?.let { PlaceAsks.snow(base, area, villageM, it) }
}

/** « Pistes »: the chips of the areas (the kept ones, else the nearest, and the next one), « + n autour » for the list, then the area. */
@Composable
private fun SkiPage(
  areas: List<SkiArea>,
  place: Place,
  kept: List<String>,
  reads: Map<String, NearbyRead>,
  nearby: NearbyViewModel,
  age: (Long) -> Long,
  again: Boolean,
  now: Long,
  status: (String) -> String,
) {
        val base = nearby.baseUrl
        val uri = LocalUriHandler.current
        fun point(name: String): PointNow? = reads[name].of<PointNow>()
        var selected by rememberSaveable(place.pointKey) { mutableStateOf<String?>(null) }
        var listOpen by rememberSaveable(place.pointKey) { mutableStateOf(false) }
        // The area a notification of fresh snow named, once.
        val askedArea by nearby.askedArea.collectAsStateWithLifecycle()
        LaunchedEffect(askedArea, areas) {
          val asked = askedArea ?: return@LaunchedEffect
          if (areas.any { it.id == asked }) {
            selected = asked
            listOpen = false
            nearby.areaShown()
          }
        }
        val keptHere = kept.mapNotNull { id -> areas.firstOrNull { it.id == id } }
        val first = keptHere.ifEmpty { listOf(areas.first()) }
        val next = areas.firstOrNull { it !in first }
        val opened = areas.firstOrNull { it.id == selected }
        val chipAreas = (first + listOfNotNull(next) + listOfNotNull(opened)).distinct()
        val rest = areas.size - chipAreas.size
        val shown = opened ?: chipAreas.first()
        NearbyChips(
          chipAreas.map { NearbyChip(NearbyBoard.shortName(it.name), kept = it.id in kept) } + if (rest > 0) listOf(NearbyChip(NearbyBoard.moreAround(rest), more = true)) else emptyList(),
          if (listOpen) chipAreas.size else chipAreas.indexOf(shown),
        ) { i ->
          if (i >= chipAreas.size) listOpen = !listOpen
          else {
            selected = chipAreas[i].id
            listOpen = false
          }
        }
        if (listOpen) {
          AreasListView(areas, kept, onOpen = { a -> selected = a.id; listOpen = false }, onStar = { nearby.toggle(it.id) })
        } else {
          val a = shown
          val topAsk = NearbyReader.height(base, a, a.topM)
          val footAsk = a.footM?.takeIf { a.topM != null && it < a.topM }?.let { NearbyReader.height(base, a, it) }
          val avAsk = NearbyReader.avalanches(base, a)
          // The snow on the ground from the foot to the top (Météo-France's model, once a day): read every hour.
          val snowAsk = a.footM?.let { f -> a.topM?.takeIf { f in 0 until it }?.let { t -> PlaceAsks.snow(base, a, f, t) } }
          // F2: under the sentence of the area, to be told of its fresh snow.
          val link = LocalSpotAlerts.current
          LaunchedEffect(a.id, again) {
            // The top and the foot in one read of `/v1/points` (the two reads of `/v1/point` with a server that cannot).
            nearby.askEnds(a, age(15 * MIN))
            nearby.ask(avAsk, age(30 * MIN), NearbyParser::bulletin)
            snowAsk?.let { nearby.ask(it, age(60 * MIN), PlaceParser::snow) }
          }
          val snow = snowAsk?.let { reads[it.first].of<SnowDepth>() }
          val belowAsk = snowBelowAsk(base, a, snow)
          LaunchedEffect(belowAsk?.first, again) { belowAsk?.let { nearby.ask(it, age(60 * MIN), PlaceParser::snow) } }
          SkiBoardView(
            area = a,
            kept = a.id in kept,
            onStar = { nearby.toggle(a.id) },
            top = point(topAsk.first),
            foot = footAsk?.let { point(it.first) },
            status = status(topAsk.first),
            bulletin = reads[avAsk.first].of<AvalancheBulletin>(),
            onBulletin = { url -> openHttpsUri(uri, url) },
            now = now,
            snowAlert = link?.let { snowButton(it, a) },
            snow = snow,
            snowBelow = belowAsk?.let { reads[it.first].of<SnowDepth>() },
            topFailed = reads[topAsk.first]?.failed == true,
            footFailed = footAsk?.let { reads[it.first]?.failed } == true,
            snowWaiting = snowAsk != null && reads[snowAsk.first].waiting || belowAsk != null && reads[belowAsk.first].waiting,
          )
        }
}
