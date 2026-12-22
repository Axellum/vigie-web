package fr.auxfilsdesidees.vigie.notify

import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Place
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * One place the phone and the account agreed on at the last sync: the account's [id], the phone's point ([key]) and the
 * name on each side then, and the account's point ([lat], [lon]; null until it was read once). [hidden]: a place of the
 * account this phone does not show, so never one it may remove: the home taken off the phone, or a second place at a point
 * already taken (the account rounds its points to about 1 km).
 *
 * A place of the account leaves it only when the person removed it in the app: that is written down as it happens, never
 * guessed from a place missing on the phone. A list lost, late or half saved then costs nothing: the places come back.
 */
data class SyncedPlace(
  val id: String,
  val key: String,
  val localName: String,
  val remoteName: String,
  val hidden: Boolean = false,
  val lat: Double? = null,
  val lon: Double? = null,
)

/** What the phone has to change after a sync; the keys are [Place.pointKey]s. */
data class PlaceChanges(
  val remove: Set<String> = emptySet(),
  val rename: Map<String, String> = emptyMap(),
  val add: List<AccountPlace> = emptyList(),
  val move: Map<String, AccountPlace> = emptyMap(),
) {
  val isEmpty: Boolean
    get() = remove.isEmpty() && rename.isEmpty() && add.isEmpty() && move.isEmpty()
}

/** What one sync has to do on both sides; [base] is what is already agreed, before any call to the server. */
data class PlacesPlan(
  val changes: PlaceChanges,
  val removeRemote: List<SyncedPlace>,
  val renameRemote: List<SyncedPlace>,
  val addRemote: List<FollowedPlace>,
  val base: List<SyncedPlace>,
)

/**
 * What to do on both sides, from the phone's places, the account's, the last agreement and the points the person removed.
 * « Ici » is never part of it.
 */
object PlacesSync {
  /** The account keeps a home at about 1 km: half of that, plus the rounding of a double. */
  private const val SAME_POINT_DEG = 0.0051
  private const val HOME = "home"
  private const val MOVED_DEG = 1e-6

  fun nameOf(place: Place): String = place.sentName.take(60)

  fun plan(
    local: List<FollowedPlace>,
    remote: List<AccountPlace>,
    base: List<SyncedPlace>,
    removed: Set<String> = emptySet(),
  ): PlacesPlan {
    val byKey = local.filterNot { it.place.here }.associateBy { it.place.pointKey }.toMutableMap()
    val byId = remote.associateBy { it.id }.toMutableMap()
    // A place removed then put back is no removal any more.
    val gone = removed - byKey.keys

    val removeRemote = mutableListOf<SyncedPlace>()
    val renameRemote = mutableListOf<SyncedPlace>()
    val rename = mutableMapOf<String, String>()
    val agreed = mutableListOf<SyncedPlace>()
    val movers = mutableListOf<Pair<String, SyncedPlace>>()
    // Places of the phone whose account record went away: removed, unless the account holds another one there.
    val orphans = mutableSetOf<String>()
    // Records the phone does not show: they pair with a place of the phone when one is there.
    val shelved = mutableMapOf<String, SyncedPlace>()

    for (b in base.filterNot { it.hidden }) {
      val r = byId.remove(b.id)
      val f = byKey[b.key]
      if (r == null) {
        if (f != null) orphans += b.key
        continue
      }
      val seen = b.copy(lat = r.lat, lon = r.lon)
      if (f == null) {
        when {
          // Missing without having been removed: it comes back.
          b.key !in gone -> byId[r.id] = r
          r.kind == HOME -> agreed += seen.copy(hidden = true)
          else -> removeRemote += b
        }
        continue
      }
      byKey.remove(b.key)
      val name = nameOf(f.place)
      val renamedHere = name != b.localName && name != r.name
      val moved = b.lat != null && b.lon != null && (abs(r.lat - b.lat) > MOVED_DEG || abs(r.lon - b.lon) > MOVED_DEG)
      val next =
        when {
          renamedHere -> seen.copy(localName = name).also { renameRemote += it }
          r.name != b.remoteName && r.name != name -> {
            rename[b.key] = r.name
            seen.copy(localName = r.name.take(60), remoteName = r.name)
          }
          else -> seen.copy(localName = name, remoteName = r.name)
        }
      if (moved) movers += b.key to next else agreed += next
    }

    for (b in base.filter { it.hidden }) {
      val r = byId.remove(b.id) ?: continue
      shelved[r.id] = b.copy(lat = r.lat, lon = r.lon, remoteName = r.name)
    }

    // What neither side had agreed on: the same point is the same place, the nearest first, one for one.
    val addRemote = mutableListOf<FollowedPlace>()
    val remove = mutableSetOf<String>()
    val shown = remote.associateBy { it.id }
    for (f in byKey.values) {
      val twin =
        (byId.values + shelved.keys.mapNotNull { shown[it] })
          .filter { abs(it.lat - f.place.lat) <= SAME_POINT_DEG && abs(it.lon - f.place.lon) <= SAME_POINT_DEG }
          .minByOrNull { abs(it.lat - f.place.lat) + abs(it.lon - f.place.lon) }
      when {
        twin != null -> {
          byId.remove(twin.id)
          shelved.remove(twin.id)
          agreed += SyncedPlace(twin.id, f.place.pointKey, nameOf(f.place), twin.name, lat = twin.lat, lon = twin.lon)
        }
        f.place.pointKey in orphans -> remove += f.place.pointKey
        else -> addRemote += f
      }
    }
    agreed += shelved.values

    // The points the phone holds once the removals are done, the places that move not counted.
    val movingFrom = movers.map { it.first }.toSet()
    // « Ici » has its own key: it is in the way of no place.
    val taken = local.filterNot { it.place.here }.map { it.place.pointKey }.filterNot { it in remove || it in movingFrom }.toMutableSet()
    val move = mutableMapOf<String, AccountPlace>()
    for ((key, b) in movers) {
      val r = shown.getValue(b.id)
      val to = Place(r.name, r.lat, r.lon).pointKey
      if (taken.add(to)) {
        val name = if (b.localName != r.name && renameRemote.any { it.id == b.id }) b.localName else r.name
        move[key] = r.copy(name = name)
        agreed += b.copy(key = to)
      } else {
        // The phone already shows a place there: this one leaves the phone and stays in the account.
        remove += key
        agreed += b.copy(key = to, hidden = true)
      }
    }

    val add = mutableListOf<AccountPlace>()
    for (r in byId.values) {
      val key = Place(r.name, r.lat, r.lon).pointKey
      val free = taken.add(key)
      if (free) add += r
      agreed += SyncedPlace(r.id, key, r.name.take(60), r.name, hidden = !free, lat = r.lat, lon = r.lon)
    }

    // The app keeps at least one place: the last one stays.
    if (remove.isNotEmpty() && remove.size == local.size && add.isEmpty()) remove -= remove.first()
    return PlacesPlan(PlaceChanges(remove, rename, add, move), removeRemote, renameRemote, addRemote, agreed)
  }

  fun encode(base: List<SyncedPlace>): String =
    buildJsonArray {
        base.forEach { b ->
          add(
            buildJsonObject {
              put("id", b.id)
              put("key", b.key)
              put("local", b.localName)
              put("remote", b.remoteName)
              if (b.hidden) put("hidden", true)
              b.lat?.let { put("lat", it) }
              b.lon?.let { put("lon", it) }
            }
          )
        }
      }
      .toString()

  fun decode(text: String?): List<SyncedPlace> {
    val array = text?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() } ?: return emptyList()
    return array.mapNotNull { item ->
      val o = item as? JsonObject ?: return@mapNotNull null
      fun text(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
      SyncedPlace(
        id = text("id") ?: return@mapNotNull null,
        key = text("key") ?: return@mapNotNull null,
        localName = text("local") ?: return@mapNotNull null,
        remoteName = text("remote") ?: return@mapNotNull null,
        hidden = (o["hidden"] as? JsonPrimitive)?.booleanOrNull ?: false,
        lat = (o["lat"] as? JsonPrimitive)?.doubleOrNull,
        lon = (o["lon"] as? JsonPrimitive)?.doubleOrNull,
      )
    }
  }
}
