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
import kotlinx.serialization.json.put

/**
 * One place the phone and the account agreed on at the last sync: the account's [id], the phone's point ([key]) and the
 * name on each side then. [hidden]: the account's home, removed on this phone only (the home is removed on the site).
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
)

/** What the phone has to change after a sync; the keys are [Place.pointKey]s. */
data class PlaceChanges(
  val remove: Set<String> = emptySet(),
  val rename: Map<String, String> = emptyMap(),
  val add: List<AccountPlace> = emptyList(),
) {
  val isEmpty: Boolean
    get() = remove.isEmpty() && rename.isEmpty() && add.isEmpty()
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

  fun nameOf(place: Place): String = place.sentName.take(60)

  fun plan(local: List<FollowedPlace>, remote: List<AccountPlace>, base: List<SyncedPlace>): PlacesPlan {
    val mine = local.filterNot { it.place.here }
    // A phone without any place and an account agreed on several: the phone's list was lost, not emptied by hand.
    val known = if (mine.isEmpty() && base.count { !it.hidden } > 1) emptyList() else base
    val byKey = mine.associateBy { it.place.pointKey }.toMutableMap()
    val byId = remote.associateBy { it.id }.toMutableMap()

    val remove = mutableSetOf<String>()
    val rename = mutableMapOf<String, String>()
    val removeRemote = mutableListOf<SyncedPlace>()
    val renameRemote = mutableListOf<SyncedPlace>()
    val agreed = mutableListOf<SyncedPlace>()

    for (b in known) {
      val f = byKey.remove(b.key)
      val r = byId.remove(b.id)
      when {
        r == null -> if (f != null) remove += b.key
        f == null -> {
          if (r.kind == HOME) agreed += b.copy(hidden = true) else removeRemote += b
        }
        else -> {
          val name = nameOf(f.place)
          when {
            name != b.localName && name != r.name -> {
              // The old agreement stays until the server took the new name.
              renameRemote += b.copy(localName = name)
              agreed += b
            }
            r.name != b.remoteName && r.name != name -> {
              rename[b.key] = r.name
              agreed += b.copy(localName = r.name, remoteName = r.name, hidden = false)
            }
            else -> agreed += b.copy(localName = name, remoteName = r.name, hidden = false)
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
        agreed += SyncedPlace(twin.id, f.place.pointKey, nameOf(f.place), twin.name)
      }
    }
    val add = byId.values.toList()
    add.forEach { agreed += SyncedPlace(it.id, Place(it.name, it.lat, it.lon).pointKey, it.name.take(60), it.name) }

    // The app keeps at least one place: the last one stays, and stays agreed so that it is not sent back to the account.
    if (remove.isNotEmpty() && remove.size == local.size && add.isEmpty()) {
      val kept = remove.first()
      remove -= kept
      agreed += known.first { it.key == kept }
    }
    return PlacesPlan(PlaceChanges(remove, rename, add), removeRemote, renameRemote, addRemote, agreed)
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
      )
    }
  }
}
