package fr.auxfilsdesidees.vigie.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachTide
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.board.BeachStar
import fr.auxfilsdesidees.vigie.ui.board.BeachesListView
import fr.auxfilsdesidees.vigie.ui.board.ListedBeach
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyChip
import fr.auxfilsdesidees.vigie.ui.board.NearbyChips
import fr.auxfilsdesidees.vigie.ui.board.ReadNotes
import fr.auxfilsdesidees.vigie.ui.board.SeaBoardView
import fr.auxfilsdesidees.vigie.ui.board.SeaCoverPage
import fr.auxfilsdesidees.vigie.ui.scene.BeachKinds
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves
import fr.auxfilsdesidees.vigie.ui.scene.rememberDrawn

private const val MIN = 60L

/** A beach of the catalogue as read for its page: [beach], null before its [weather] is; [note]: what failed or is old. */
internal class ListedRead(val beach: Beach?, val weather: NearbyRead?, val note: String?, val offsetS: Int)

/** Asks for the beach [b] of the catalogue (its weather, its tide, its bathing water, the waves of the spot beside it) and gives what was read of it, for its page and its card in « Sorties ». */
@Composable
internal fun listedRead(b: NearBeach, nearby: NearbyReads, placeReadUtc: Long, now: Long): ListedRead {
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val ask = NearbyReader.beach(base, b)
  val tideAsk = NearbyReader.tide(base, b, now)
  val bathAsk = NearbyReader.bathing(base, b)
  // The tide: Vigie has it in mainland France only, on the open sea. The bathing water: mainland France and the five overseas departments.
  val hasTide = b.tellsSea && b.lat in 41.0..51.5 && b.lon in -5.5..9.8
  val bathing = NearbyParser.hasBathingSites(b.lat, b.lon)
  AskAgain(ask.first, placeReadUtc, nearby) { pulled ->
    nearby.ask(ask, 10 * MIN, VigieParser::point, pulled)
    if (hasTide) nearby.ask(tideAsk, 30 * MIN, NearbyParser::tide, pulled)
    if (bathing) nearby.ask(bathAsk, 24 * 60 * MIN, { NearbyParser.bathingQuality(it, b.lat, b.lon) })
  }
  val waves = if (b.tellsSea) wavesOf(b.lat, b.lon, nearby, placeReadUtc, now) else SpotWaves.None
  val wavesSpot = reads[NearbyReader.spots(base).first].of<List<CatalogueSpot>>()?.let { DrawnScenes.spotOfWaves(it, b.lat, b.lon) }
  val point = reads[ask.first].of<PointNow>()
  val tide = if (hasTide) reads[tideAsk.first].of<BeachTide>() else null
  val quality = if (bathing) reads[bathAsk.first].of<String>() else null
  val offsetS = point?.utcOffsetS ?: 0
  val beach =
    remember(b, point, tide, quality, waves, wavesSpot, now, Lang.en, Units.temp, Units.wind, Units.height) {
      point?.let { ListedBeach.of(b, it, tide, quality, waves, wavesSpot?.let { s -> ListedBeach.wavesOf(s, b, waves, now, offsetS) }, now) }
    }
  val note =
    ReadNotes.of(
        listOfNotNull(
          ReadNotes.Source(ReadNotes.weather(), reads[ask.first], missed = false),
          if (hasTide) ReadNotes.Source(ReadNotes.tide(), reads[tideAsk.first], dated = false) else null,
          if (bathing) ReadNotes.Source(ReadNotes.bathing(), reads[bathAsk.first], dated = false) else null,
        ),
        now,
        offsetS,
      )
      .joinToString("\n")
      .ifEmpty { null }
  return ListedRead(beach, reads[ask.first], note, offsetS)
}

/**
 * « Mer » where the place follows no surf spot: the page of the followed ones ([SeaCoverPage]) for a beach of the catalogue, its chips (the
 * kept beaches, else the nearest ones) and « + n autour » for the list of all those around.
 */
@Composable
internal fun BeachesPage(
  beaches: List<NearBeach>,
  place: Place,
  kept: List<String>,
  nearby: NearbyReads,
  placeReadUtc: Long,
  now: Long,
  status: (String) -> String,
  cover: CoverFrame,
  framed: @Composable (@Composable () -> Unit) -> Unit,
) {
  val base = nearby.baseUrl
  var selected by rememberSaveable(place.pointKey) { mutableStateOf<String?>(null) }
  var listOpen by rememberSaveable(place.pointKey) { mutableStateOf(false) }
  // The beach « J'y vais ou pas ? » answered for, once.
  val askedBeach by nearby.askedBeach.collectAsStateWithLifecycle()
  val pageShown = LocalPageShown.current
  LaunchedEffect(askedBeach, beaches, pageShown) {
    if (pageShown && beaches.any { it.id == askedBeach }) {
      selected = askedBeach
      listOpen = false
      nearby.beachShown()
    }
  }
  val opened = beaches.firstOrNull { it.id == selected }
  val chipped = ListedBeach.chips(beaches, kept, opened)
  val b = opened ?: ListedBeach.first(chipped) ?: return framed {}
  val rest = beaches.size - chipped.size
  val chips = ListedBeach.labels(chipped).mapIndexed { i, l -> NearbyChip(l, kept = chipped[i].id in kept) } + if (rest > 0) listOf(NearbyChip(NearbyBoard.moreAround(rest), more = true)) else emptyList()
  val pick = { i: Int ->
    if (i >= chipped.size) listOpen = !listOpen
    else {
      selected = chipped[i].id
      listOpen = false
    }
  }
  if (listOpen) {
    framed {
      NearbyChips(chips, chipped.size, pick)
      BeachesListView(beaches, place.lat, place.lon, kept, onOpen = { selected = it.id; listOpen = false }, onStar = { nearby.toggle(it.id) })
    }
    return
  }
  val read = listedRead(b, nearby, placeReadUtc, now)
  val beach = read.beach
  val star = BeachStar(on = b.id in kept, label = NearbyBoard.starLabel(b.id in kept)) { nearby.toggle(b.id) }
  val where = NearbyBoard.beachWhere(b.distanceKm, NearbyBoard.at(place.lat, place.lon, b.lat, b.lon), b.sea, b.openSea == true)
  val size = rememberCoverSize(mountain = false)
  val (drawn, undraw) = rememberDrawn(DrawnScenes.beachListed(b.lat, b.lon) ?: BeachKinds.of(b))
  if (drawn != null && beach != null) {
    SeaCoverPage(
      size,
      drawn,
      undraw,
      beach = beach,
      name = b.name,
      where = where,
      tabs = chips.map { it.label },
      selected = chipped.indexOf(b),
      onSelect = pick,
      star = star,
      go = beachGo(cover.state, cover.place, beach, b.name, now, nearby, read.weather),
      note = read.note,
      now = now,
      offsetS = read.offsetS,
      bells = null,
      table = true,
      onHours = cover.onHours,
      head = cover.head,
    ) {}
  } else framed {
    SeaBoardView(
      tabs = chips.map { it.label },
      selected = chipped.indexOf(b),
      onSelect = pick,
      name = b.name,
      beach = beach,
      status = status(NearbyReader.beach(base, b).first),
      note = read.note,
      now = now,
      offsetS = read.offsetS,
      star = star,
      table = true,
      onHours = cover.onHours,
      scene = b.sea,
    )
  }
}
