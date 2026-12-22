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
 * Without this memory, a place missing on one side cannot be told apart from a place added on the other, and every
 * removal comes back.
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

/** A three-way comparison of the phone's places, the account's and the last agreement. « Ici » is never part of it. */
object PlacesSync {
  /** The account keeps a home at about 1 km: half of that, plus the rounding of a double. */
  private const val SAME_POINT_DEG = 0.0051
  private const val HOME = "home"
  private const val MOVED_DEG = 1e-6

  fun nameOf(place: Place): String = place.sentName.take(60)

  fun plan(local: List<FollowedPlace>, remote: List<AccountPlace>, base: List<SyncedPlace>): PlacesPlan {
    val mine = local.filterNot { it.place.here }
    // The app never empties its list, « Ici » included: a list with nothing at all was lost, and removes nothing.
    val known = if (local.isEmpty()) emptyList() else base
    val byKey = mine.associateBy { it.place.pointKey }.toMutableMap()
    val byId = remote.associateBy { it.id }.toMutableMap()
    // The points the phone holds: a second place of the account at one of them is not shown, and never removed.
    val taken = byKey.keys.toMutableSet()

    val remove = mutableSetOf<String>()
    val rename = mutableMapOf<String, String>()
    val move = mutableMapOf<String, AccountPlace>()
    val removeRemote = mutableListOf<SyncedPlace>()
    val renameRemote = mutableListOf<SyncedPlace>()
    val agreed = mutableListOf<SyncedPlace>()

    for (b in known.sortedBy { it.hidden }) {
      val r = byId.remove(b.id)
      val f = byKey.remove(b.key)
      if (r == null) {
        if (f != null && !b.hidden) {
          remove += b.key
        }
        continue
      }
      val seen = b.copy(lat = r.lat, lon = r.lon)
      val moved = b.lat != null && b.lon != null && (abs(r.lat - b.lat) > MOVED_DEG || abs(r.lon - b.lon) > MOVED_DEG)
      when {
        b.hidden ->
          if (f != null) {
            agreed += seen.copy(hidden = false, localName = nameOf(f.place), remoteName = r.name)
          } else if (moved && Place(r.name, r.lat, r.lon).pointKey !in taken) {
            byId[r.id] = r
          } else {
            agreed += seen
          }
        // Another entry holds this point: the phone shows one place there.
        f == null && b.key in taken -> agreed += seen.copy(hidden = true)
        f == null -> if (r.kind == HOME) agreed += seen.copy(hidden = true) else removeRemote += b
        moved -> {
          // Moved on the site: the phone's place goes there, with its alerts.
          val key = Place(r.name, r.lat, r.lon).pointKey
          move[b.key] = r
          taken += key
          agreed += seen.copy(key = key, localName = r.name.take(60), remoteName = r.name)
        }
        else -> {
          val name = nameOf(f.place)
          when {
            name != b.localName && name != r.name -> {
              // The old agreement stays until the server took the new name.
              renameRemote += seen.copy(localName = name)
              agreed += seen
            }
            r.name != b.remoteName && r.name != name -> {
              rename[b.key] = r.name
              agreed += seen.copy(localName = r.name.take(60), remoteName = r.name)
            }
            else -> agreed += seen.copy(localName = name, remoteName = r.name)
          }
        }
      }
    }

    // What neither side had agreed on: the same point is the same place, the nearest first, one for one.
    val addRemote = mutableListOf<FollowedPlace>()
    for (f in byKey.values) {
      val twin =
        byId.values
          .filter { abs(it.lat - f.place.lat) <= SAME_POINT_DEG && abs(it.lon - f.place.lon) <= SAME_POINT_DEG }
          .minByOrNull { abs(it.lat - f.place.lat) + abs(it.lon - f.place.lon) }
      if (twin == null) {
        addRemote += f
      } else {
        byId.remove(twin.id)
        agreed += SyncedPlace(twin.id, f.place.pointKey, nameOf(f.place), twin.name, lat = twin.lat, lon = twin.lon)
      }
    }
    val add = mutableListOf<AccountPlace>()
    for (r in byId.values) {
      val key = Place(r.name, r.lat, r.lon).pointKey
      val free = taken.add(key)
      if (free) add += r
      agreed += SyncedPlace(r.id, key, r.name.take(60), r.name, hidden = !free, lat = r.lat, lon = r.lon)
    }

    // The app keeps at least one place: the last one stays, and stays agreed so that it is not sent back to the account.
    if (remove.isNotEmpty() && remove.size == local.size && add.isEmpty()) {
      val kept = remove.first()
      remove -= kept
      agreed += known.first { it.key == kept }
    }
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
