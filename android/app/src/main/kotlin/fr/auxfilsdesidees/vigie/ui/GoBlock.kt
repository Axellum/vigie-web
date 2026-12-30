package fr.auxfilsdesidees.vigie.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.FollowedArea
import fr.auxfilsdesidees.vigie.data.FollowedBeach
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.data.GoBeach
import fr.auxfilsdesidees.vigie.data.GoDangers
import fr.auxfilsdesidees.vigie.data.GoMountain
import fr.auxfilsdesidees.vigie.data.GoOrNot
import fr.auxfilsdesidees.vigie.data.GoWarning
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.map.KeptPills
import fr.auxfilsdesidees.vigie.ui.scene.DrawnBeach
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.Still
import fr.auxfilsdesidees.vigie.ui.scene.StillPicture

/**
 * « J'y vais ou pas ? » on the Accueil, as on the site: the answer of the beach of the place, that of a ski area in the season of the snow, and that of a saved trip. The rules are
 * those of [GoOrNot]; here is what each answer is made of, and above all when what was read no longer counts as read.
 */
internal object GoBlock {
  /**
   * One answer to draw: of the [trip], of a ski [area], else of a beach, that of the place or one [followed] from afar. [beach]: the day of
   * a beach or of an area; null, nothing of it was read. [still]: the beach or the mountain as it is drawn, at the hour of the answer; null, it is not. [offsetS]: the hours of a followed beach
   * and of a schedule are their own. [night]: it is dark at the place, for the picture of the road. [leavesUtc]: the departure to come
   * the trip is answered for; null, it leaves now.
   */
  data class Card(
    val name: String,
    val answer: GoAnswer,
    val beach: GoBeach? = null,
    val trip: SavedRoute? = null,
    val night: Boolean = false,
    val followed: FollowedBeach? = null,
    val offsetS: Int? = null,
    val still: Still? = null,
    val leavesUtc: Long? = null,
    val area: FollowedArea? = null,
  ) {
    val subject: GoSubject
      get() = if (trip != null) GoSubject.Trip else if (area != null) GoSubject.Mountain else GoSubject.Beach

    val tomorrow: Boolean
      get() = beach?.tomorrow == true

    @get:DrawableRes
    val picture: Int
      get() {
        val clear = answer is GoAnswer.Yes || answer == GoAnswer.Dry
        return when {
          area != null -> if (clear) R.drawable.go_mountain_clear else R.drawable.go_mountain_grey
          trip == null -> if (clear) R.drawable.go_beach_clear else R.drawable.go_beach_rain
          night -> if (clear) R.drawable.go_road_night else R.drawable.go_road_night_rain
          else -> if (clear) R.drawable.go_road_clear else R.drawable.go_road_rain
        }
      }
  }

  /**
   * How far (s) the clock of the page may stand behind a read: it is set at each full minute, and a read comes in between. Further
   * behind, the phone's clock was put back, and nothing tells the age of what was read any more.
   */
  private const val CLOCK_STEP_S = 60L

  /** The time at the server, from the phone's [wallNowUtc]: a phone that is not on time does not make a copy younger. */
  fun nowUtc(snap: Snapshot, wallNowUtc: Long): Long = Vigil.nowUtc(snap, wallNowUtc)

  /**
   * The answer of the beach [place] is at among [beaches]; null when it is at none, and while [snap] is still that of another point:
   * « Ici » that moved a few kilometres keeps its page until the new one is read, and the answer of a point is not told under the name
   * of the next. [failed]: the last read of the place did not bring its warnings.
   * The warnings count as read only where the head of the page would say that there is none: all of them read, placed and recent.
   * The forecast counts from the hour the server gave it, on a copy kept on the phone too.
   */
  fun beach(snap: Snapshot, place: Place, beaches: List<NearBeach>, failed: Boolean, wallNowUtc: Long): Card? {
    if (snap.place.lat != place.lat || snap.place.lon != place.lon || !GoOrNot.atBeach(place, beaches)) return null
    return answered(snap, place.name.ifBlank { place.label }, DrawnScenes.beachSeen(place.lat, place.lon), failed, wallNowUtc)
  }

  /** Whether the clock of the phone was put back since [snap] was read: nothing tells its age any more. */
  private fun putBack(snap: Snapshot, wallNowUtc: Long): Boolean = maxOf(snap.fetchedAtUtc ?: 0L, snap.vigilances?.fetchedAtUtc ?: 0L) - wallNowUtc > CLOCK_STEP_S

  /** The answer of the beach [snap] is the read of, over its [drawing] where it has one, in the middle of the hour that shows it. */
  private fun answered(snap: Snapshot, name: String, drawing: DrawnBeach?, failed: Boolean, wallNowUtc: Long): Card {
    val p = snap.point
    val now = nowUtc(snap, wallNowUtc)
    val report = Vigil.report(snap.vigilances, now, Vigil.isStale(snap, now, failed))
    val old = putBack(snap, wallNowUtc) || snap.point.serverUtc <= 0 || now - snap.point.serverUtc > GoOrNot.BEACH_MAX_AGE_S
    val warnings = report.view.live.map(::GoWarning)
    val b = GoOrNot.beach(snap.point, warnings, Vigil.rest(report) == Vigil.Status.None, now, old)
    val at = GoOrNot.shownAt(b, p, now)
    val weather = DrawnScenes.weatherShown(b.answer, p.hours.firstOrNull { it.timeUtc == at }, GoOrNot.darkAt(warnings, at))
    return Card(name, b.answer, beach = b, still = drawing?.let { Still(it, SceneAsk(at + 1800, p.utcOffsetS, weather)) })
  }

  /** The weather of a beach it could not be read of: no hour, and the clock of its longitude. Its warnings are answered for all the same. */
  private fun unread(at: Place) =
    PointNow(
      serverUtc = 0,
      utcOffsetS = GoOrNot.roughOffsetS(at.lon),
      provider = null,
      alertLevel = null,
      tempC = null,
      feelsLikeC = null,
      windKmh = null,
      gustKmh = null,
      windDeg = null,
      rain1hMm = null,
      weatherCode = null,
      days = emptyList(),
    )

  /**
   * The answer of the beach [followed] while the page shows a place that is at none, from the reads of that beach alone: its weather
   * ([point]) and its official warnings ([warnings]). Null while the first ones are awaited; « On ne sait pas » when they brought nothing,
   * but a warning that was read is said without the weather.
   */
  fun followed(followed: FollowedBeach, point: NearbyRead?, warnings: NearbyRead?, wallNowUtc: Long): Card? {
    if (point.waiting || warnings.waiting) return null
    val read = point.of<PointNow>()
    val p = read?.takeIf { it.zoneKnown } ?: read?.copy(utcOffsetS = GoOrNot.roughOffsetS(followed.at.lon)) ?: unread(followed.at)
    val told = warnings.of<Vigilances>()
    val snap = Snapshot(followed.at, p, emptyList(), false, vigilances = told, fetchedAtUtc = (if (told != null && told.serverUtc > 0) warnings else point)?.readUtc)
    val failed = (read != null && point?.failed == true) || warnings?.failed == true
    return answered(snap, nameOf(followed), DrawnScenes.beachOf(followed), failed, wallNowUtc).copy(followed = followed, offsetS = p.utcOffsetS)
  }

  /**
   * The answer of the ski area [followed], from its own reads: its weather at its [top] and at its [foot] (null: it does not say both its
   * altitudes, and its weather is not read), its avalanche [bulletin] and its official [warnings]. [snowFromM]: where the snow starts on its
   * drawing. Null while a first read is awaited; what brought nothing is said not to be read, but a warning or a danger that was read is
   * said all the same.
   */
  fun mountain(followed: FollowedArea, top: NearbyRead?, foot: NearbyRead?, bulletin: NearbyRead?, warnings: NearbyRead?, snowFromM: Double?, wallNowUtc: Long): Card? {
    val area = followed.area
    val ends = if (tellsHeights(area)) listOf(top, foot) else emptyList()
    if (ends.any { it.waiting } || bulletin.waiting || warnings.waiting) return null
    val points = ends.mapNotNull { it.of<PointNow>() }.takeIf { it.size == 2 }
    val told = warnings.of<Vigilances>()
    // The age counts from the older of the two ends, which are read together.
    val oldest = points?.minBy { it.serverUtc }
    val read = if (told != null && told.serverUtc > 0) warnings else ends.maxByOrNull { it?.readUtc ?: 0L }
    val snap = Snapshot(followed.at, oldest ?: unread(followed.at), emptyList(), false, vigilances = told, fetchedAtUtc = read?.readUtc)
    val now = nowUtc(snap, wallNowUtc)
    val report = Vigil.report(told, now, Vigil.isStale(snap, now, warnings?.failed == true))
    val old = putBack(snap, wallNowUtc) || oldest == null || oldest.serverUtc <= 0 || now - oldest.serverUtc > GoMountain.MAX_AGE_S
    val live = report.view.live.map(::GoWarning)
    val dangers = if (bulletin?.known != true) GoDangers.Unread else bulletin.of<AvalancheBulletin>()?.let { GoDangers.Read(it.dangers) } ?: GoDangers.None
    val (high, low) = points ?: listOf(null, null)
    val offsetS = GoMountain.offsetS(now)
    val b = GoMountain.answer(high?.hours.orEmpty(), low?.hours.orEmpty(), offsetS, dangers, live, Vigil.rest(report) == Vigil.Status.None, now, old)
    val at = GoMountain.shownAt(b, high?.hours.orEmpty(), low?.hours.orEmpty(), now)
    val still =
      DrawnScenes.mountainOf(area.id)?.let { m ->
        val weather = DrawnScenes.mountainShown(b.answer, high, low, area.footM, area.topM, m.village.altitudeM, at, now, GoOrNot.darkAt(live, at))
        Still(m, SceneAsk(at + 1800, offsetS, weather, snowFromM = snowFromM))
      }
    return Card(area.name, b.answer, beach = b, still = still, offsetS = offsetS, area = followed)
  }

  /** Whether an area says both its altitudes: without them its weather is that of no known height, and is not read. */
  fun tellsHeights(area: SkiArea): Boolean = area.topM != null && area.footM != null && area.footM < area.topM

  /**
   * The name of a followed beach, which tells it from the place on show: with its commune, left out where the name says it already
   * (« Hossegor » in « Soorts-Hossegor »), as on the site; without one, with the followed place it is near.
   */
  fun nameOf(b: FollowedBeach): String {
    val name = b.at.name
    val where = (b.commune ?: b.near)?.takeIf { it.isNotBlank() } ?: return name
    val (a, w) = KeptPills.fold(name) to KeptPills.fold(where)
    return if (a in w || w in a) name else "$name, ${if (b.commune != null) where else Words.near(where)}"
  }

  /**
   * The answer of a trip from its last read; null while nothing came nor failed. It is that of the departure the read was made for, and
   * tells its hour; once that hour is gone by, or without one, that of a trip that leaves now. An answer that could not be read again no
   * longer vouches for the warnings: a danger it held is still said, a « Plutôt oui » is not.
   */
  fun trip(read: GoTripRead?, snap: Snapshot, wallNowUtc: Long): Card? {
    if (read == null || (read.weather == null && !read.failed)) return null
    val trip = read.trip
    // A read that came since the clock of the page was last set is one of now: the trip leaves then, not before the rain it was told.
    val wall = if (read.askedUtc - wallNowUtc in 0..CLOCK_STEP_S) read.askedUtc else wallNowUtc
    val now = nowUtc(snap, wall)
    val leaves = read.leaves?.takeIf { it.utc >= now }
    val at = leaves?.utc ?: now
    val w = read.weather
    val window = w?.let { GoOrNot.window(trip.samples, trip.profile, it, at) }
    val old = wall - read.askedUtc !in 0..GoOrNot.TRIP_MAX_AGE_S
    val answer = GoOrNot.trip(window, w?.warnings.orEmpty().map(::GoWarning), w?.warningsRead == true && !read.failed, trip.profile, trip.nominalDurationS, old)
    val dark = snap.point.hours.lastOrNull { it.timeUtc <= at }?.isDay == false
    return Card(trip.name.ifBlank { trip.waypoints.mapNotNull { it.label }.joinToString(" → ") }, answer, trip = trip, night = dark, offsetS = leaves?.offsetS, leavesUtc = leaves?.utc)
  }

  /** The way a trip is answered for, as on the site: the one it was saved in. A touch opens it that way too. */
  val WAY = RouteDirection.OUTBOUND

  /**
   * The trip the block tells of: the one of its answer ([road]), « On ne sait pas » included, and [trip] already while its first answer
   * is being read ([signedIn]). Such a read always ends with an answer to draw, be it « On ne sait pas ».
   */
  fun told(trip: SavedRoute?, road: Card?, signedIn: Boolean): SavedRoute? = road?.trip ?: trip?.takeIf { signedIn }

  /**
   * The trip of the small card « Trajet à venir » among those [coming], each with its schedule when it leaves soon: the first one the
   * block does not tell of already ([told]). The same trip the same way is told there, its hour of departure too: the card then leaves
   * its room, from the opening on, rather than come up only to go when the answer does. It stays for the way back and for another trip.
   */
  fun small(told: SavedRoute?, coming: List<Pair<SavedRoute, RouteSchedule?>>): Pair<SavedRoute, RouteSchedule?>? =
    coming.firstOrNull { (saved, schedule) -> told?.id != saved.id || (schedule?.direction ?: WAY) != WAY }
}

/** The [cards] of « J'y vais ou pas ? », one under the other, side by side where the page is wide; a touch opens what one tells of ([open]). */
@Composable
internal fun GoBlockView(cards: List<GoBlock.Card>, offsetS: Int, modifier: Modifier = Modifier, open: ((GoBlock.Card) -> Unit)? = null) {
  BoxWithConstraints(modifier) {
    val wide = maxWidth
    val each = (wide - 8.dp * (cards.size - 1)) / cards.size
    if (cards.size > 1 && each >= 320.dp)
      Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cards.forEach { GoCardView(it, offsetS, each, Modifier.weight(1f).fillMaxHeight(), open) }
      }
    else Column(verticalArrangement = Arrangement.spacedBy(gapDp(8))) { cards.forEach { GoCardView(it, offsetS, wide, Modifier.fillMaxWidth(), open) } }
  }
}

/** One answer: its picture beside its words, over them where a large text would be left too little room. A screen reader hears one sentence. */
@Composable
private fun GoCardView(card: GoBlock.Card, offsetS: Int, width: Dp, modifier: Modifier, open: ((GoBlock.Card) -> Unit)?) {
  val pal = BoardPalette.current
  val shape = RoundedCornerShape(12.dp)
  val words = GoWords.of(card.answer, card.offsetS ?: offsetS, card.leavesUtc)
  val spoken = words.spoken(card.subject, card.name, card.tomorrow)
  val beside = maxOf(96.dp, width / 3)
  val stacked = width - beside - 28.dp < 110.dp * LocalDensity.current.fontScale
  val frame =
    modifier.clip(shape)
      .then(if (open != null) Modifier.clickable(role = Role.Button) { open(card) } else Modifier)
      .semantics(mergeDescendants = true) { contentDescription = spoken }
      .border(1.5.dp, pal.rule, shape)
  val picture: @Composable (Modifier) -> Unit = { m ->
    // The picture takes the room the words leave it, it never sets it.
    val plain: @Composable () -> Unit = { Image(painterResource(card.picture), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    Box(m) { if (card.still != null) StillPicture(card.still, Modifier.matchParentSize(), plain) else Box(Modifier.matchParentSize()) { plain() } }
  }
  val text: @Composable (Modifier) -> Unit = { m ->
    Column(m.padding(horizontal = 14.dp, vertical = 10.dp).clearAndSetSemantics {}) {
      Text(if (card.tomorrow) "${card.name} · ${GoWords.TOMORROW()}" else card.name, color = pal.t3, fontSize = 13.sp, lineHeight = 1.25.em, fontWeight = FontWeight.SemiBold)
      Text(words.head, color = pal.text, fontSize = 25.sp, lineHeight = 1.15.em, letterSpacing = (-0.02).em, fontWeight = FontWeight.Bold)
      words.line?.let { Text(it, color = pal.text, fontSize = 15.sp, lineHeight = 1.3.em, fontWeight = FontWeight.SemiBold) }
      words.more?.let { Text(it, color = pal.t3, fontSize = 13.sp, lineHeight = 1.3.em) }
    }
  }
  if (stacked)
    Column(frame) {
      picture(Modifier.fillMaxWidth().height(84.dp))
      text(Modifier.fillMaxWidth())
    }
  else
    Row(frame.heightIn(min = 108.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
      picture(Modifier.width(beside).fillMaxHeight())
      text(Modifier.weight(1f))
    }
}
