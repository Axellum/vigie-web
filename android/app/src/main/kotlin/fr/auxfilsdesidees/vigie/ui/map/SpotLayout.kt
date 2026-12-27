package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.TownKind
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/** The room of a pill around its point, dp: half its width on each side, [up] over the point and [down] under it, its name included. */
internal data class PillRoom(val w: Float, val up: Float, val down: Float)

/**
 * A pill of the sea: a beach, or the beaches of a [place] under one pill. [pin]: the beach whose figures it shows, the first of [pins];
 * [starred]: a followed beach is that one. Drawn from the zoom [from] up to the zoom [until].
 */
internal class SpotPill(val id: String, val name: String, val pins: List<MapPin>, val place: Boolean, val starred: Boolean, room: PillRoom) {
  val pin: MapPin = pins.first()
  val lat: Double get() = pin.lat
  val lon: Double get() = pin.lon
  val x = TownPool.worldX(pin.lon)
  val y = TownPool.worldY(pin.lat)
  var room: PillRoom = room
    internal set
  var from = Double.POSITIVE_INFINITY
    internal set
  var until = Double.POSITIVE_INFINITY
    internal set

  /** How many beaches it stands for, when it says so. */
  val count: Int? get() = pins.size.takeIf { place && it > 1 }

  internal var then: List<SpotPill> = emptyList()
}

/**
 * A pill on the map: with the followed place it is the pill of too ([kept]), whose name and star it takes, and whether it is drawn
 * whatever it covers ([own]: it has a star, or its beach is the one whose sheet is open). [over]: the followed places that one covers,
 * which leave it their room.
 */
internal data class SpotShown(val pill: SpotPill, val kept: FollowedPlace? = null, val own: Boolean = false, val over: Set<String> = emptySet()) {
  val star: Boolean get() = pill.starred || kept != null
  val name: String get() = kept?.let { KeptPills.pillName(it.place.label) } ?: pill.name
}

/**
 * Which beaches of the sea have a pill on the map at each zoom, by the rule of the site (`spotLayout.ts`): a few, well apart, each with
 * its name, and more as the map comes closer. From afar the beaches of one place are one pill, with the name of the place and how many
 * they are; they part where they have the room. A beach without room is not drawn at all: no dot is left without a name. Worked out once
 * for the whole coast, not for what is on screen: a pill is there or not by the zoom alone, so that none comes and goes while the map is
 * dragged. Pure functions, for the tests.
 */
internal object SpotLayout {
  /** Two beaches of one place name farther apart than this are of two places. */
  private const val PLACE_KM = 8.0
  /** A followed place of the name of a place of the coast this near is that one; a followed point this near a beach is that beach. */
  private const val SAME_NAME_KM = 5.0
  private const val SAME_SPOT_KM = 0.3
  /** A beach of the weather's list this near a beach of the sea is the same one, or beside it: one pill for both. */
  private const val BESIDE_KM = 0.5

  /** The zooms the layout is worked out at, by [STEP]. */
  private const val FROM = 3.0
  private const val TILL = 16.0
  private const val STEP = 0.1
  /** The beaches of a place part between these zooms, where they have the room; a place with one beach takes its name at the first. */
  const val PART_FROM = 10.0
  const val PART_TILL = 13.0
  /** How much closer the map comes before a greater place is given up for a smaller one that has room now. */
  private const val SOON = 0.5
  /** The room kept free around a pill, dp: wide from afar, where a coast has beaches all along, narrow once they are few. */
  private const val FAR_ZOOM = 8.0
  private const val NEAR_ZOOM = 12.0
  private const val EPS = 1e-6

  private fun gap(far: Float, near: Float, zoom: Double): Double {
    val t = ((zoom - FAR_ZOOM) / (NEAR_ZOOM - FAR_ZOOM)).coerceIn(0.0, 1.0)
    return far + (near - far) * t
  }

  fun gapX(zoom: Double) = gap(14f, 4f, zoom)

  fun gapY(zoom: Double) = gap(20f, 4f, zoom)

  /** Whether the rooms of two points, dp from [dx], [dy] to one another, touch, [gx] and [gy] counted. */
  private fun meet(a: PillRoom, b: PillRoom, dx: Double, dy: Double, gx: Double = 0.0, gy: Double = 0.0) =
    abs(dx) < (a.w + b.w) / 2 + gx && (if (dy >= 0) dy < a.down + b.up + gy else -dy < b.down + a.up + gy)

  private fun touch(a: SpotPill, b: SpotPill, zoom: Double): Boolean {
    val s = 2.0.pow(zoom)
    return meet(a.room, b.room, (b.x - a.x) * s, (b.y - a.y) * s, gapX(zoom), gapY(zoom))
  }

  /** The beaches by place, the best first in each, a followed one before: those of one name near each other; one whose place is not known is alone. */
  fun byPlace(pins: List<MapPin>, followed: Set<String> = emptySet()): List<List<MapPin>> {
    val groups = ArrayList<Pair<String, MutableList<MapPin>>>()
    for (p in pins.sortedWith(compareBy<MapPin> { it.id !in followed }.thenBy { it.rank }.thenBy { it.id })) {
      val key = p.place?.let(KeptPills::fold).orEmpty()
      val known = if (key.isEmpty()) null else groups.firstOrNull { (k, list) -> k == key && Geo.km(list[0].lat, list[0].lon, p.lat, p.lon) <= PLACE_KM }
      if (known != null) known.second += p else groups += key to mutableListOf(p)
    }
    return groups.map { it.second }
  }

  /**
   * The pills of the coast, each with the zooms it is drawn at. [roomOf] gives the room of a pill with its name. The [followed] beaches
   * and those of the followed [places] come first, then the best verdict, then the place with the most beaches; one that would touch
   * another already there waits for a closer zoom.
   */
  fun of(pins: List<MapPin>, followed: Set<String> = emptySet(), places: List<FollowedPlace> = emptyList(), roomOf: (SpotPill) -> PillRoom): List<SpotPill> {
    fun make(list: List<MapPin>, place: Boolean): SpotPill {
      val pin = list[0]
      val name = if (place) pin.place ?: pin.name else pin.name
      return SpotPill(if (place) "place:${pin.id}" else pin.id, name, list, place, pin.id in followed, PillRoom(0f, 0f, 0f)).apply { room = roomOf(this) }
    }
    val first =
      byPlace(pins, followed).map { list ->
        if (list[0].place.isNullOrBlank()) return@map make(list, false)
        make(list, true).apply {
          then = list.map { make(listOf(it), false) }
          // Where its beaches have room beside one another; the first of them takes its stead at once.
          var z = PART_FROM
          while (z < PART_TILL && then.withIndex().any { (i, a) -> then.drop(i + 1).any { b -> touch(a, b, z) } }) z += STEP
          until = z
          // The room of the first of its beaches, which has a name of its own.
          room = room.copy(w = max(room.w, then[0].room.w))
        }
      }
    val own = (first + first.flatMap { it.then }).filter { it.starred || keptAt(it, places) != null }.toSet()
    val order = compareBy<SpotPill> { it !in own }.thenBy { it.pin.rank }.thenByDescending { it.pins.size }.thenBy { it.id }
    val there = ArrayList<SpotPill>()
    var waiting = first.sortedWith(order)
    val steps = Math.round((TILL - FROM) / STEP).toInt()
    for (i in 0..steps) {
      val zoom = FROM + i * STEP
      val parted = (there + waiting).filter { it.until <= zoom + EPS }.toSet()
      if (parted.isNotEmpty()) {
        // Where the place was drawn, the first of its beaches takes its stead at once, in its room: a neighbour that has waited, with a
        // better verdict, does not take it. The others wait for theirs, as do all those of a place that was not drawn.
        val heirs = there.filter { it in parted }.map { it.then[0] }
        heirs.forEach { it.from = zoom }
        there.removeAll(parted)
        there += heirs
        waiting = (waiting.filter { it !in parted } + parted.flatMap { it.then }.filter { it !in heirs }).sortedWith(order)
      }
      // A pill never leaves once there: a small place that has room now does not take that of a greater one, still too near another,
      // that would come in a little closer.
      val soon = ArrayList<Pair<SpotPill, Double>>()
      waiting =
        waiting.filter { p ->
          if (i < steps) {
            if (there.any { touch(p, it, zoom) }) {
              var free = zoom + STEP
              while (free <= zoom + SOON && there.any { touch(p, it, free) }) free += STEP
              if (free <= zoom + SOON && free < p.until) soon += p to free
              return@filter true
            }
            if (soon.any { (q, at) -> touch(p, q, at) }) return@filter true
          }
          p.from = zoom
          there += p
          false
        }
    }
    return (first + first.flatMap { it.then }).filter { it.from < it.until }
  }

  /** The pills drawn at a [zoom]. */
  fun at(pills: List<SpotPill>, zoom: Double): List<SpotPill> = pills.filter { zoom >= it.from - EPS && zoom < it.until - EPS }

  /** The followed place a pill of the sea stands for: followed at the place of its name, or at the beach itself. */
  fun keptAt(pill: SpotPill, followed: List<FollowedPlace>): FollowedPlace? =
    followed.firstOrNull { f ->
      val km = Geo.km(f.place.lat, f.place.lon, pill.lat, pill.lon)
      if (pill.place) km <= SAME_NAME_KM && KeptPills.sameName(KeptPills.pillName(f.place.name), pill.name) else km <= SAME_SPOT_KM
    }

  /** Something that has its room before the beaches: a followed place, a city. */
  class Taken(val lat: Double, val lon: Double, val room: PillRoom)

  /**
   * The pills of a [zoom] on the map, but for one that would cover a followed place it does not stand for ([followed], their room by
   * [roomOf]) or a city ([cities]): those with a star come before the cities. [chosen]: the beach whose sheet is open is always there,
   * and nothing it would touch.
   */
  fun shown(pills: List<SpotPill>, zoom: Double, followed: List<FollowedPlace>, roomOf: (FollowedPlace) -> PillRoom, cities: List<Taken>, chosen: String? = null): List<SpotShown> {
    val s = 2.0.pow(zoom)
    fun covers(p: SpotPill, t: Taken) = meet(p.room, t.room, (TownPool.worldX(t.lon) - p.x) * s, (TownPool.worldY(t.lat) - p.y) * s)
    val keptBy = HashMap<SpotPill, FollowedPlace>()
    val here = at(pills, zoom)
    for (p in here) keptAt(p, followed)?.let { if (it !in keptBy.values) keptBy[p] = it }
    val out = ArrayList<SpotShown>()
    val own = chosen?.let { id -> pills.firstOrNull { !it.place && it.pin.id == id } }
    val others = followed.map { it to Taken(it.place.lat, it.place.lon, roomOf(it)) }
    if (own != null) out += SpotShown(own, keptBy[own], own = true, over = others.filter { (f, t) -> f != keptBy[own] && covers(own, t) }.map { it.first.key }.toSet())
    for (p in here) {
      if (p === own) continue
      if (own != null && meet(p.room, own.room, (own.x - p.x) * s, (own.y - p.y) * s)) continue
      val kept = keptBy[p]
      if (others.any { (f, t) -> f !in keptBy.values && covers(p, t) }) continue
      val star = kept != null || p.starred
      if (!star && cities.any { covers(p, it) }) continue
      out += SpotShown(p, kept, own = star)
    }
    return out
  }

  /** Whether a followed place has no pill nor label of its own: one of the sea is that place too, or the beach whose sheet is open is over it. */
  fun hides(kept: String, shown: List<SpotShown>): Boolean = shown.any { it.kept?.key == kept || kept in it.over }

  /**
   * Whether the pill of the weather of [t] is left out: another one, of the sea, is that place. [pins]: every beach the map may draw;
   * [shown]: those it draws now.
   */
  fun hides(t: TownInView, pins: List<MapPin>, shown: List<SpotShown>): Boolean {
    if (pins.isEmpty()) return false
    if (t.kept != null) return hides(t.kept, shown)
    if (t.kind == TownKind.Beach) return pins.any { Geo.km(it.lat, it.lon, t.lat, t.lon) <= BESIDE_KM }
    // A city keeps its weather beside the pill of its beaches, which leaves it its room.
    if (t.kind != TownKind.Town || t.city) return false
    return shown.any { it.pill.place && KeptPills.sameName(it.pill.name, t.name) && Geo.km(it.pill.lat, it.pill.lon, t.lat, t.lon) <= SAME_NAME_KM }
  }
}
