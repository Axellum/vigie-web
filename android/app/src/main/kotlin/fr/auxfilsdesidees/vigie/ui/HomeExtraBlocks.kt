package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.BlockFamily
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.HomeLookStore
import fr.auxfilsdesidees.vigie.data.HourLine
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.ui.board.BeachScene
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.HomeExtras
import fr.auxfilsdesidees.vigie.ui.board.HomeTileView
import fr.auxfilsdesidees.vigie.ui.board.HomeThen
import fr.auxfilsdesidees.vigie.ui.board.HomeTiles
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.SectionHeader
import fr.auxfilsdesidees.vigie.ui.board.StaysNow
import fr.auxfilsdesidees.vigie.ui.board.hasScene
import fr.auxfilsdesidees.vigie.ui.board.SwellBlock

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
internal fun skiAreaOf(place: FollowedPlace, nearby: NearbyViewModel): SkiArea? {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val areas = reads[NearbyReader.areas(nearby.baseUrl, place.place.lat, place.place.lon).first].of<Catalogue<SkiArea>>()?.items.orEmpty()
  return kept.firstNotNullOfOrNull { id -> areas.firstOrNull { it.id == id } } ?: areas.minByOrNull { it.distanceKm }
}

/** The added blocks that go on saying now when another hour is chosen: a water measured or worked out for now, a bulletin in force, the days to come. */
private val STAY_NOW = setOf(HomeBlock.Water, HomeBlock.Avalanches, HomeBlock.FreshSnow)

/** What a page of the Accueil opens from its blocks; null: nothing (the small Accueil of the settings). */
internal class HomeOpens(val hours: () -> Unit, val fourth: () -> Unit, val places: () -> Unit)

/**
 * The blocks of the Accueil the weather of its place does not fill, for [look] at [place]: the day and its hours; the tide, the water,
 * the surf and the swell of its first beach followed; the 0 °C, the avalanches and the fresh snow of its ski area. The day and the hour
 * are those of [chosen], in every block: the tide, the surf, the swell and the 0 °C are those of the hour of [away] when it is not now; the
 * water, the avalanches and the snow of the days to come go on saying now. Only what a block or a line of the hours shown needs is read, as often as the Mer and Pistes pages read it: an Accueil without them asks for nothing more than before. A place
 * by the sea without a beach followed offers to choose one; far from the sea or from the mountain, their blocks leave their room.
 */
@Composable
internal fun homeExtras(state: HomeState.Ready, place: FollowedPlace, look: HomeLook, now: Long, chosen: HomeHour, sea: SeaViewModel, nearby: NearbyViewModel, opens: HomeOpens?, away: HomeThen? = null): Pair<HomeExtras, List<String>> {
  val snap = state.snapshot
  val then = away?.at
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
  val openSea = opens?.fourth?.takeIf { spot != null }
  // The Pistes page is the fourth one of a place near an area where no beach is followed.
  val openSki = opens?.fourth?.takeIf { fourthOf(place.place, place.spots.isNotEmpty(), nearby) == NearbyBoard.Fourth.Ski }

  val extras =
    HomeExtras(
      has = { block ->
        when {
          block == HomeBlock.DayHours -> true
          choose && block == seaBlocks.firstOrNull() -> true
          block == HomeBlock.Scene -> spot != null && beach?.hasScene(now) != false
          block == HomeBlock.Swell -> spot != null && (beach == null || SeaBoard.seaTiles(beach, now).isNotEmpty())
          else -> tile(block) != null
        }
      }
    ) { block, modifier ->
      when {
        block == HomeBlock.DayHours ->
          Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHeader(stringResource(R.string.look_block_day_hours), BoardPalette.current, opens?.hours) {}
            // A place without a beach followed has no line of the sea; one line stays whatever was picked.
            val lines = look.lines.filter { spot != null || (it.family != BlockFamily.Sea && it.family != BlockFamily.Surf) }.ifEmpty { HourLine.START }
            DayHoursBlock(state, chosen, lines, beach, short = opens == null, top = top, foot = foot)
            if (choose && seaBlocks.isEmpty()) AccentAction(R.drawable.ic_add, stringResource(R.string.home_choose_beach), opens?.places ?: {})
          }
        choose && block == seaBlocks.firstOrNull() -> Box(modifier) { AccentAction(R.drawable.ic_add, stringResource(R.string.home_choose_beach), opens?.places ?: {}) }
        block == HomeBlock.Scene -> BeachScene(beach, snap.point, (away?.point ?: snap.point).weatherCode, then ?: now, then != null, b?.failed == true, if (openSea != null) modifier.clickable(role = Role.Button, onClick = openSea) else modifier)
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
      area?.takeIf { top != null || foot != null || bulletin != null }?.let { NearbyBoard.skiCredit(bulletin?.attribution, null, (top ?: foot)?.provider) },
    )
  return extras to credits
}
