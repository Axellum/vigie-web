package fr.auxfilsdesidees.vigie.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.ClimateRecent
import fr.auxfilsdesidees.vigie.data.Eclipse
import fr.auxfilsdesidees.vigie.data.PlaceAsks
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.PlaceRisks
import fr.auxfilsdesidees.vigie.data.SargassumGases
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.WaterLevels
import fr.auxfilsdesidees.vigie.ui.board.PlaceBoard
import fr.auxfilsdesidees.vigie.ui.board.PlaceBoardView
import fr.auxfilsdesidees.vigie.ui.board.ReadNotes

/*
 * The « Lieu » tab (sketch A chosen by the author on 01/12/2026). Its reads go through [NearbyViewModel] as those of the fourth
 * tab, each asked only when the tab is shown, its copy on the phone first: the normals and the risks once a day, what the station
 * measured once a day after it is published (from noon UTC), the water every 15 minutes, the next eclipse every 3 hours, the
 * gases of the sargassum (Martinique only) every hour. None of them is `/v1/point`: the forecast of the day is the Accueil's.
 */

private const val MIN = 60L
private const val DAY = 24 * 60 * MIN

/** Seconds since the last noon UTC: a copy read before it is read again (yesterday is published from 11:30 UTC). */
internal fun sinceNoonUtc(now: Long): Long = Math.floorMod(now - 43_200L, 86_400L).coerceAtLeast(MIN)

/** The page of the « Lieu » tab under the head of the card. */
@Composable
internal fun PlacePage(state: HomeState.Ready, nearby: NearbyViewModel) {
  val snap = state.snapshot
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val base = nearby.baseUrl
  val place = snap.place
  val uri = LocalUriHandler.current
  val now = System.currentTimeMillis() / 1000
  val normals = PlaceAsks.normals(base, place.lat, place.lon, snap.point.forecastElevationM)
  val recent = PlaceAsks.recent(base, place.lat, place.lon)
  val water = PlaceAsks.water(base, place.lat, place.lon)
  val risks = PlaceAsks.risks(base, place.lat, place.lon)
  val eclipses = PlaceAsks.eclipses(base, place.lat, place.lon)
  val sargassum = PlaceAsks.sargassum(base, place.lat, place.lon).takeIf { PlaceAsks.inMartinique(place.lat, place.lon) }
  // A pull to refresh reads again what changes in the day: the water and the gases.
  AskAgain(place.pointKey to normals.first, snap.point.serverUtc, nearby) { pulled ->
    nearby.ask(normals, DAY, PlaceParser::normals)
    nearby.ask(recent, sinceNoonUtc(System.currentTimeMillis() / 1000), PlaceParser::recent)
    nearby.ask(water, ageAsked(15 * MIN, pulled), PlaceParser::water)
    nearby.ask(risks, DAY, PlaceParser::risks)
    nearby.ask(eclipses, 3 * 60 * MIN) { PlaceParser.nextEclipse(it, System.currentTimeMillis() / 1000) }
    sargassum?.let { nearby.ask(it, ageAsked(60 * MIN, pulled), PlaceParser::sargassum) }
  }
  val eclipseId = reads[eclipses.first].of<String>()
  val eclipse = eclipseId?.let { PlaceAsks.eclipse(base, it, place.lat, place.lon) }
  AskAgain(eclipse?.first, snap.point.serverUtc, nearby) { eclipse?.let { nearby.ask(it, 3 * 60 * MIN, PlaceParser::eclipse) } }
  var chosen by rememberSaveable(place.pointKey) { mutableStateOf<String?>(null) }
  val wait = ReadNotes.wait(listOfNotNull(normals.first, water.first, risks.first, sargassum?.first).map { reads[it] })
  // Each of these has its view, which is not there without its read: the page says which ones did not answer.
  val notes =
    ReadNotes.of(
      listOfNotNull(
        ReadNotes.Source(ReadNotes.normals(), reads[normals.first], dated = false),
        ReadNotes.Source(PlaceBoard.View.Water.label, reads[water.first], dated = false),
        ReadNotes.Source(PlaceBoard.View.Risks.label, reads[risks.first], dated = false),
        sargassum?.let { ReadNotes.Source(PlaceBoard.View.Sargassum.label, reads[it.first], dated = false) },
      ),
      now,
      snap.point.utcOffsetS,
    )
  PlaceBoardView(
    normals = reads[normals.first].of<ClimateNormals>(),
    recent = reads[recent.first].of<ClimateRecent>(),
    recentFailed = reads[recent.first]?.failed == true,
    water = reads[water.first].of<WaterLevels>(),
    risks = reads[risks.first].of<PlaceRisks>(),
    sargassum = sargassum?.let { reads[it.first].of<SargassumGases>() },
    eclipse = eclipse?.let { reads[it.first].of<Eclipse>() },
    point = snap.point,
    announced = snap.announced,
    here = snap.place.here,
    // Not read now, a warning is the last known, and there is no word that there is none.
    vigilances = snap.vigilances?.let { if (Vigil.isStale(snap, Vigil.nowUtc(snap, now), state.warningsFailed)) it.lastKnown() else it },
    now = now,
    status =
      stringResource(
        when (wait) {
          ReadNotes.Wait.Reading -> R.string.sea_loading
          ReadNotes.Wait.Unread -> R.string.sea_unread
          ReadNotes.Wait.Nothing -> R.string.place_no_data
        }
      ),
    waiting = wait == ReadNotes.Wait.Reading,
    notes = notes,
    chosen = chosen,
    onChoose = { chosen = it },
    onLink = { url -> openHttpsUri(uri, url) },
  )
}
