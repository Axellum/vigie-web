package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import fr.auxfilsdesidees.vigie.data.FollowedPlace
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
import fr.auxfilsdesidees.vigie.ui.board.BeachStar
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyChip
import fr.auxfilsdesidees.vigie.ui.board.NearbyChips
import fr.auxfilsdesidees.vigie.ui.board.ReadNotes
import fr.auxfilsdesidees.vigie.ui.board.SkiBoardView
import fr.auxfilsdesidees.vigie.ui.board.SkiCoverPage
import fr.auxfilsdesidees.vigie.ui.board.SkiReads
import fr.auxfilsdesidees.vigie.ui.scene.BeachKinds
import fr.auxfilsdesidees.vigie.ui.scene.DrawnBeach
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.MountainKinds
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves
import fr.auxfilsdesidees.vigie.ui.scene.rememberDrawn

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

/** What the fourth tab is at a place: its [page], null where there is none; [known]: the catalogues that tell it have answered, or failed to. */
internal data class FourthTab(val page: NearbyBoard.Fourth?, val known: Boolean)

/** The fourth tab of [place], from the catalogues read so far: a town far from the sea and from the runs has none, rather than an empty page. */
@Composable
internal fun fourthOf(place: Place, followsSpots: Boolean, nearby: NearbyViewModel): FourthTab {
  val reads = nearby.reads.collectAsStateWithLifecycle()
  // Read apart: the pages around are not drawn again at each read of a beach or of an area.
  val tab by
    remember(place.pointKey, followsSpots, nearby, reads) {
      derivedStateOf {
        if (followsSpots) FourthTab(NearbyBoard.Fourth.Sea, true)
        else {
          val beaches = reads.value[NearbyReader.beaches(nearby.baseUrl, place.lat, place.lon).first]
          val areas = reads.value[NearbyReader.areas(nearby.baseUrl, place.lat, place.lon).first]
          val page = NearbyBoard.fourth(false, beaches.of<Catalogue<NearBeach>>()?.items, areas.of<Catalogue<SkiArea>>()?.items)
          // « Pistes » waits for the beaches, which come before it: the tab does not change its name under the finger.
          if (beaches.waiting) FourthTab(null, false) else FourthTab(page, page != null || !areas.waiting)
        }
      }
    }
  return tab
}

/** What the page of a cover has from the app around: the top of every page, at the hour chosen. */
internal class CoverFrame(val place: FollowedPlace, val head: @Composable (hour: String?) -> Unit)

/**
 * The page of the fourth tab under the head of the card ([card]): its chips, then the page of the chip chosen. A ski area the app draws has its cover
 * in place of that head ([cover]).
 */
@Composable
internal fun NearbyPage(fourth: NearbyBoard.Fourth, place: Place, placeRead: PointNow, nearby: NearbyViewModel, cover: CoverFrame, card: @Composable (@Composable () -> Unit) -> Unit) {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val base = nearby.baseUrl
  val placeReadUtc = placeRead.serverUtc
  val now = rememberWallNowUtc()
  val loading = stringResource(R.string.sea_loading)
  val unread = stringResource(R.string.sea_unread)
  fun status(name: String) = if (reads[name]?.failed == true) unread else loading
  fun point(name: String): PointNow? = reads[name].of<PointNow>()
  val framed: @Composable (@Composable () -> Unit) -> Unit = { page -> card { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { page() } } }
    when (fourth) {
      NearbyBoard.Fourth.Beaches -> framed {
        val items = reads[NearbyReader.beaches(base, place.lat, place.lon).first].of<Catalogue<NearBeach>>()?.items.orEmpty()
        var selected by rememberSaveable(place.pointKey) { mutableStateOf<String?>(null) }
        var showAll by rememberSaveable(place.pointKey) { mutableStateOf(false) }
        // The beach « J'y vais ou pas ? » answered for, once.
        val askedBeach by nearby.askedBeach.collectAsStateWithLifecycle()
        val pageShown = LocalPageShown.current
        LaunchedEffect(askedBeach, items, pageShown) {
          if (pageShown && items.any { it.id == askedBeach }) {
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
          AskAgain(ask.first, placeReadUtc, nearby) { pulled -> nearby.ask(ask, 15 * MIN, VigieParser::point, pulled) }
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
            waves = DrawnScenes.beachAt(place.lat, place.lon)?.takeIf { DrawnScenes.onOpenSea(it, items, nearestIsCalm = calm != null) }?.let { wavesOf(it, nearby, placeReadUtc, now) } ?: BeachKinds.waves(tellsSea = calm == null),
            notes = ReadNotes.of(listOf(ReadNotes.Source(ReadNotes.weather(), reads[ask.first], missed = false)), now, placeRead.utcOffsetS),
          )
        } else {
          val b = opened
          val ask = NearbyReader.beach(base, b)
          val tideAsk = NearbyReader.tide(base, b, now)
          val bathAsk = NearbyReader.bathing(base, b)
          val hasTide = b.tellsSea && b.lat in 41.0..51.5 && b.lon in -5.5..9.8
          val bathing = NearbyParser.hasBathingSites(b.lat, b.lon)
          AskAgain(ask.first, placeReadUtc, nearby) { pulled ->
            nearby.ask(ask, 10 * MIN, VigieParser::point, pulled)
            // The tide: Vigie has it in mainland France only (the sketch's rule), on the open sea. The bathing water: mainland France and the
            // five overseas departments, where the API lists the monitored bathing sites.
            if (hasTide) nearby.ask(tideAsk, 30 * MIN, NearbyParser::tide, pulled)
            if (bathing) nearby.ask(bathAsk, 24 * 60 * MIN, { NearbyParser.bathingQuality(it, b.lat, b.lon) })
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
            waves = DrawnScenes.beachListed(b.lat, b.lon)?.takeIf { b.tellsSea }?.let { wavesOf(it, nearby, placeReadUtc, now) } ?: BeachKinds.waves(b.tellsSea),
            notes =
              ReadNotes.of(
                listOfNotNull(
                  ReadNotes.Source(ReadNotes.weather(), reads[ask.first], missed = false),
                  if (hasTide) ReadNotes.Source(ReadNotes.tide(), reads[tideAsk.first], dated = false) else null,
                  if (bathing) ReadNotes.Source(ReadNotes.bathing(), reads[bathAsk.first], dated = false) else null,
                ),
                now,
                placeRead.utcOffsetS,
              ),
          )
        }
      }
      NearbyBoard.Fourth.Ski -> {
        val areas = reads[NearbyReader.areas(base, place.lat, place.lon).first].of<Catalogue<SkiArea>>()?.items.orEmpty()
        if (areas.isNotEmpty()) SkiPage(areas, place, kept, reads, nearby, placeReadUtc, now, ::status, cover, framed) else framed {}
      }
      NearbyBoard.Fourth.Sea -> Unit
    }
}

/**
 * The waves of a beach drawn, hour by hour: those of its nearest surf spot, as on the site. Nothing of them is read but for the
 * drawing: the list of the spots once a day, then the hours of that one as often as the Mer tab reads its own. A copy that could not
 * be read again says its age, by the rule of that tab ([DrawnScenes.oldSince]). [placeReadUtc]: when the place of the page was read ([AskAgain]).
 */
@Composable
internal fun wavesOf(beach: DrawnBeach, nearby: NearbyViewModel, placeReadUtc: Long, now: Long): SpotWaves = beach.sites.first().let { wavesOf(it.lat, it.lon, nearby, placeReadUtc, now) }

/** The same for a shore at this point. */
@Composable
internal fun wavesOf(lat: Double, lon: Double, nearby: NearbyViewModel, placeReadUtc: Long, now: Long): SpotWaves {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val spotsAsk = NearbyReader.spots(nearby.baseUrl)
  AskAgain(spotsAsk.first, placeReadUtc, nearby) { nearby.ask(spotsAsk, 24 * 60 * MIN, VigieParser::catalogue) }
  val spots = reads[spotsAsk.first]
  val spot = spots.of<List<CatalogueSpot>>()?.let { DrawnScenes.spotOfWaves(it, lat, lon) }
  val ask = spot?.let { NearbyReader.spotHours(nearby.baseUrl, it.id) }
  AskAgain(ask?.first, placeReadUtc, nearby) { pulled -> ask?.let { nearby.ask(it, 10 * MIN, BeachParser::spotHours, pulled) } }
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
  placeReadUtc: Long,
  now: Long,
  status: (String) -> String,
  cover: CoverFrame,
  framed: @Composable (@Composable () -> Unit) -> Unit,
) {
        val base = nearby.baseUrl
        val uri = LocalUriHandler.current
        fun point(name: String): PointNow? = reads[name].of<PointNow>()
        var selected by rememberSaveable(place.pointKey) { mutableStateOf<String?>(null) }
        var listOpen by rememberSaveable(place.pointKey) { mutableStateOf(false) }
        // The area a notification of fresh snow named, once.
        val askedArea by nearby.askedArea.collectAsStateWithLifecycle()
        val pageShown = LocalPageShown.current
        LaunchedEffect(askedArea, areas, pageShown) {
          val asked = askedArea ?: return@LaunchedEffect
          if (pageShown && areas.any { it.id == asked }) {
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
        val chips = chipAreas.map { NearbyChip(NearbyBoard.shortName(it.name), kept = it.id in kept) } + if (rest > 0) listOf(NearbyChip(NearbyBoard.moreAround(rest), more = true)) else emptyList()
        val pick = { i: Int ->
          if (i >= chipAreas.size) listOpen = !listOpen
          else {
            selected = chipAreas[i].id
            listOpen = false
          }
        }
        val chipsView: @Composable () -> Unit = { NearbyChips(chips, if (listOpen) chipAreas.size else chipAreas.indexOf(shown), pick) }
        if (listOpen) framed {
          chipsView()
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
          AskAgain(a.id, placeReadUtc, nearby) { pulled ->
            // The top and the foot in one read of `/v1/points` (the two reads of `/v1/point` with a server that cannot).
            nearby.askEnds(a, 15 * MIN, pulled)
            nearby.ask(avAsk, 30 * MIN, NearbyParser::bulletin, pulled || dangerOver(reads[avAsk.first], now))
            snowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow, pulled) }
          }
          val snow = snowAsk?.let { reads[it.first].of<SnowDepth>() }
          val belowAsk = snowBelowAsk(base, a, snow)
          AskAgain(belowAsk?.first, placeReadUtc, nearby) { pulled -> belowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow, pulled) } }
          val top = point(topAsk.first)
          val foot = footAsk?.let { point(it.first) }
          val below = belowAsk?.let { reads[it.first].of<SnowDepth>() }
          val bulletin = dangerNow(reads[avAsk.first], now)
          val footFailed = footAsk?.let { reads[it.first]?.failed } == true
          val snowWaiting = snowAsk != null && reads[snowAsk.first].waiting || belowAsk != null && reads[belowAsk.first].waiting
          val notes = skiNotes(reads[topAsk.first], footAsk?.let { reads[it.first] }, reads[avAsk.first], snowAsk?.let { reads[it.first] }, now, (top ?: foot)?.utcOffsetS ?: 0)
          val onBulletin: (String) -> Unit = { url -> openHttpsUri(uri, url) }
          val snowAlert = link?.let { snowButton(it, a) }
          // An area the app has a drawing for opens on it, once its top is read; the others keep their page.
          val size = rememberCoverSize(mountain = true)
          val (drawn, undraw) = rememberDrawn(DrawnScenes.mountainOf(a.id) ?: MountainKinds.of(a))
          val hours = remember(top, foot, now) { MountainSection.hours(top, foot, now) }
          val footM = a.footM
          val topM = a.topM
          if (drawn != null && top != null && footM != null && topM != null && MountainSection.draws(hours, footM, topM)) {
            SkiCoverPage(
              size,
              drawn,
              undraw,
              a,
              footM,
              topM,
              SkiReads(top, foot, hours, bulletin, snow, below, snowWaiting, footFailed, notes),
              chips = chips.map { it.label },
              selected = chipAreas.indexOf(a),
              onSelect = pick,
              star = BeachStar(on = a.id in kept, label = NearbyBoard.starLabel(a.id in kept)) { nearby.toggle(a.id) },
              go = areaGo(cover.place, a, a.id in kept, snow, below, now, nearby),
              now = now,
              snowAlert = snowAlert,
              onBulletin = onBulletin,
              head = cover.head,
            )
          } else framed {
            chipsView()
            SkiBoardView(
              area = a,
              kept = a.id in kept,
              onStar = { nearby.toggle(a.id) },
              top = top,
              foot = foot,
              status = status(topAsk.first),
              bulletin = bulletin,
              onBulletin = onBulletin,
              now = now,
              snowAlert = snowAlert,
              snow = snow,
              snowBelow = below,
              topFailed = reads[topAsk.first]?.failed == true,
              footFailed = footFailed,
              snowWaiting = snowWaiting,
              notes = notes,
            )
          }
        }
}

/**
 * The bulletin of an area while it holds. Past its validity (a phone without a network since yesterday, or Météo-France silent in the
 * evening), its level is not the danger of now, and the Accueil does not show it either.
 */
internal fun dangerNow(read: NearbyRead?, now: Long): AvalancheBulletin? = read.of<AvalancheBulletin>()?.takeIf { it.inForce(now) }

/** Whether the bulletin known is past its validity: the next one is then asked for every five minutes, as after a pull, rather than thirty. */
internal fun dangerOver(read: NearbyRead?, now: Long): Boolean = read.of<AvalancheBulletin>()?.inForce(now) == false

/**
 * What the page and the map's sheet of an area say of the reads that failed: its weather and its avalanches when their copy is old, its
 * avalanches and its snow when there is none, a bulletin past its validity being none ([dangerNow]). The snow says the day of its model
 * beside it.
 */
internal fun skiNotes(top: NearbyRead?, foot: NearbyRead?, avalanches: NearbyRead?, snow: NearbyRead?, now: Long, offsetS: Int): List<String> =
  ReadNotes.of(
    listOf(
      ReadNotes.Source(ReadNotes.weather(), ReadNotes.worst(top, foot), missed = false),
      ReadNotes.Source(ReadNotes.avalanches(), avalanches?.let { if (dangerOver(it, now)) it.copy(value = null) else it }),
      ReadNotes.Source(ReadNotes.snow(), snow, dated = false),
    ),
    now,
    offsetS,
  )
