package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import fr.auxfilsdesidees.vigie.data.SnowSide
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.board.AreasListView
import fr.auxfilsdesidees.vigie.ui.board.BeachStar
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyChip
import fr.auxfilsdesidees.vigie.ui.board.NearbyChips
import fr.auxfilsdesidees.vigie.ui.board.ReadNotes
import fr.auxfilsdesidees.vigie.ui.board.SkiBoardView
import fr.auxfilsdesidees.vigie.ui.board.SkiCoverPage
import fr.auxfilsdesidees.vigie.ui.board.SkiReads
import fr.auxfilsdesidees.vigie.ui.runs.RunsPage
import fr.auxfilsdesidees.vigie.ui.runs.RunsPages
import fr.auxfilsdesidees.vigie.ui.runs.rememberRuns
import fr.auxfilsdesidees.vigie.ui.scene.DrawnBeach
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.MountainKinds
import fr.auxfilsdesidees.vigie.ui.scene.RunsMountains
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves
import fr.auxfilsdesidees.vigie.ui.scene.rememberDrawn

/*
 * The pages « Sorties » opens from what is around a place (NearbyBoard.around): « Mer » of the beaches where no surf spot is followed ([BeachesPage]),
 * « Pistes » near a ski area. Their reads go through [NearbyViewModel], each asked when the page shows it; the catalogues are read once a day, a beach
 * every 10 minutes, the top and the foot of an area every 15, its bulletin every 30. After a pull to refresh of the place (its point read again), what
 * the page shows is read again after a minute.
 */

private const val MIN = 60L

/** The catalogues of a place, read once a day: what « Sorties » opens there. The beaches are not asked for where spots are followed. */
@Composable
internal fun AskCatalogues(place: Place, followsSpots: Boolean, nearby: NearbyReads) {
  LaunchedEffect(place.pointKey, followsSpots) {
    if (!followsSpots) nearby.ask(NearbyReader.beaches(nearby.baseUrl, place.lat, place.lon), 24 * 60 * MIN, NearbyParser::beaches)
    nearby.ask(NearbyReader.areas(nearby.baseUrl, place.lat, place.lon), 24 * 60 * MIN, NearbyParser::areas)
  }
}

/** The [pages] a place has of its own in « Sorties », the sea first; [known]: the catalogues that tell them have answered, or failed to. */
internal data class Around(val pages: List<NearbyBoard.Fourth>, val known: Boolean) {
  val sea: NearbyBoard.Fourth?
    get() = pages.firstOrNull { it != NearbyBoard.Fourth.Ski }

  val ski: Boolean
    get() = NearbyBoard.Fourth.Ski in pages
}

/** The pages of [place], from the catalogues read so far. */
@Composable
internal fun aroundOf(place: Place, followsSpots: Boolean, nearby: NearbyReads): Around {
  val reads = nearby.reads.collectAsStateWithLifecycle()
  // Read apart: the pages around are not drawn again at each read of a beach or of an area.
  val around by
    remember(place.pointKey, followsSpots, nearby, reads) {
      derivedStateOf {
        val beaches = reads.value[NearbyReader.beaches(nearby.baseUrl, place.lat, place.lon).first]
        val areas = reads.value[NearbyReader.areas(nearby.baseUrl, place.lat, place.lon).first]
        Around(
          NearbyBoard.around(followsSpots, beaches.of<Catalogue<NearBeach>>()?.items, areas.of<Catalogue<SkiArea>>()?.items),
          (followsSpots || !beaches.waiting) && !areas.waiting,
        )
      }
    }
  return around
}

/** What the page of a cover has from the app around: its place and what was read of it, the way to the Heures page (null: not in the bar), the top of every page at the hour chosen. */
internal class CoverFrame(val place: FollowedPlace, val state: HomeState.Ready, val onHours: (() -> Unit)?, val head: @Composable (hour: String?) -> Unit)

/**
 * A page « Sorties » opens, under the head of the card ([card]): its chips, then the page of the chip chosen. A beach or a ski area the app draws has its cover
 * in place of that head ([cover]).
 */
@Composable
internal fun NearbyPage(fourth: NearbyBoard.Fourth, place: Place, placeRead: PointNow, nearby: NearbyReads, cover: CoverFrame, card: @Composable (@Composable () -> Unit) -> Unit) {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val base = nearby.baseUrl
  val placeReadUtc = placeRead.serverUtc
  val now = rememberWallNowUtc()
  val loading = stringResource(R.string.sea_loading)
  val unread = stringResource(R.string.sea_unread)
  fun status(name: String) = if (reads[name]?.failed == true) unread else loading
  val framed: @Composable (@Composable () -> Unit) -> Unit = { page -> card { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { page() } } }
    when (fourth) {
      NearbyBoard.Fourth.Beaches -> {
        val beaches = reads[NearbyReader.beaches(base, place.lat, place.lon).first].of<Catalogue<NearBeach>>()?.items.orEmpty()
        BeachesPage(beaches, place, kept, nearby, placeReadUtc, now, ::status, cover, framed)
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
internal fun wavesOf(beach: DrawnBeach, nearby: NearbyReads, placeReadUtc: Long, now: Long): SpotWaves = beach.sites.first().let { wavesOf(it.lat, it.lon, nearby, placeReadUtc, now) }

/** The same for a shore at this point. */
@Composable
internal fun wavesOf(lat: Double, lon: Double, nearby: NearbyReads, placeReadUtc: Long, now: Long): SpotWaves {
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
  nearby: NearbyReads,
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
          // By the way a slope faces, for the runs.
          val sidesAsk = a.footM?.let { f -> a.topM?.takeIf { f in 0 until it && RunsMountains.of(a.id) != null }?.let { t -> PlaceAsks.sides(base, a, f, t) } }
          // F2: under the sentence of the area, to be told of its fresh snow.
          val link = LocalSpotAlerts.current
          AskAgain(a.id, placeReadUtc, nearby) { pulled ->
            // The top and the foot in one read of `/v1/points` (the two reads of `/v1/point` with a server that cannot).
            nearby.askEnds(a, 15 * MIN, pulled)
            nearby.ask(avAsk, 30 * MIN, NearbyParser::bulletin, pulled || dangerOver(reads[avAsk.first], now))
            snowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow, pulled) }
            sidesAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::sides, pulled) }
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
          // An area whose runs the app has shows them on its mountain, while there is snow to ski on.
          val withItsRuns = RunsMountains.of(a.id)
          val runs = rememberRuns(withItsRuns)
          var runsFailed by remember(a.id) { mutableStateOf(false) }
          val withRuns = !runsFailed && withItsRuns != null && RunsPages.fits(size) && RunsPages.snowy(snow, now, top?.utcOffsetS ?: 0)
          val map = runs.map
          if (withRuns && map != null && foot != null && top != null && footM != null && topM != null && MountainSection.draws(hours, footM, topM)) {
            key(a.id) {
              RunsPage(
                size,
                withItsRuns,
                map,
                onFailed = { runsFailed = true },
                area = a,
                footM = footM,
                topM = topM,
                reads = SkiReads(top, foot, hours, bulletin, snow, below, snowWaiting, footFailed, notes, sidesAsk?.let { reads[it.first].of<List<SnowSide>>() }.orEmpty(), bulletinWaiting = reads[avAsk.first].waiting, bulletinFailed = reads[avAsk.first]?.failed == true),
                foot = foot,
                chips = chips.map { it.label },
                selected = chipAreas.indexOf(a),
                onSelect = pick,
                star = BeachStar(on = a.id in kept, label = NearbyBoard.starLabel(a.id in kept)) { nearby.toggle(a.id) },
                now = now,
                snowAlert = snowAlert,
                onBulletin = onBulletin,
                head = cover.head,
              )
            }
          } else if (withRuns && runs.waiting) framed { chipsView() }
          else if (drawn != null && top != null && footM != null && topM != null && MountainSection.draws(hours, footM, topM)) {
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
