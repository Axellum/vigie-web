package fr.auxfilsdesidees.vigie.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Where the choices are kept: the app's private preferences on the phone, an in-memory map in the tests. */
interface KeyValue {
  fun read(key: String): String?

  fun write(key: String, value: String)
}

/**
 * What the user chose: the followed places in their order, and the one shown last ([current]). Every change returns a new
 * value; the spot lists never hold the same spot twice, and the first spot of a place is the one drawn in the frise.
 * [travel] = the journeys of the place « Ici » ([Travel]). [slots] and [snows] = the alerts on a spot (a good slot of an
 * activity) and on a ski area (fresh snow), in the order they were made; they belong to no place.
 */
data class Choices(
  val places: List<FollowedPlace>,
  val current: Int,
  val travel: Travel = Travel.NONE,
  val slots: List<SlotAlert> = emptyList(),
  val snows: List<SnowAlert> = emptyList(),
) {
  val currentPlace: FollowedPlace?
    get() = places.getOrNull(current)

  fun select(index: Int): Choices = copy(current = index.coerceIn(0, (places.size - 1).coerceAtLeast(0)))

  /** The place at [from] moved to [to]; the place shown stays the one shown. */
  fun move(from: Int, to: Int): Choices {
    val next = moved(places, from, to)
    return if (next === places) this else copy(places = next, current = next.indexOfFirst { it.key == currentPlace?.key }.coerceAtLeast(0))
  }

  /** The spot at [from] of the place at [index] moved to [to]: the first is the one the strip of the hours draws. */
  fun moveSpot(index: Int, from: Int, to: Int): Choices = spots(index) { moved(it, from, to) }

  /** The place added at the end and shown; null when a place at the same point is already followed. */
  fun add(place: FollowedPlace): Choices? =
    if (places.any { it.key == place.key }) null else copy(places = places + place.copy(spots = place.spots.distinct()), current = places.size)

  /**
   * A point of the map kept under a name with its [icon] (« Garder ce lieu »), at [atUtc]: followed alone, without spots,
   * and shown. Null when a place at the same point is followed already. The house makes it « ma maison » ([mark]). Kept where the
   * phone is, it was on no map ([atUtc] null) and has the [spots] near it, as a place found by its name.
   */
  fun keep(place: Place, icon: PlaceIcon, atUtc: Long?, spots: List<String> = emptyList()): Choices? {
    val kept = FollowedPlace(place.copy(name = place.name.trim().take(NAME_MAX), here = false), spots, icon = icon, keptUtc = atUtc)
    return add(kept)?.let { if (kept.home) it.homed(kept.key, kept.key) else it }
  }

  /**
   * The name and the picture of the place [key] (« Nom et icône »); a blank name keeps the name it had. The place « Ici »
   * takes neither: its name is the phone's town and its picture the phone's. The house makes the place « ma maison »: the
   * one of before goes back to the pin, and the new one goes first; the place shown stays shown.
   */
  fun mark(key: String, name: String, icon: PlaceIcon): Choices {
    val index = places.indexOfFirst { it.key == key }
    if (index < 0 || places[index].place.here) return this
    val clean = name.trim().take(NAME_MAX)
    val marked = places.mapIndexed { k, f -> if (k != index) f else f.copy(place = if (clean.isEmpty()) f.place else f.place.copy(name = clean), icon = icon) }
    val next = copy(places = marked)
    // First of the list when it becomes the house, not at each new name: the order is the user's.
    return if (marked[index].home && !places[index].home) next.homed(key, currentPlace?.key) else next
  }

  /** What is over the Accueil of the place [key]: [picture], or the landscape the app finds for it (null). « Ici » may have one too: it stays as the phone moves. */
  fun picture(key: String, picture: PlacePicture?): Choices = copy(places = places.map { if (it.key == key) it.copy(picture = picture) else it })

  /** The photos the places have, by their names. */
  val photos: Set<String>
    get() = places.mapNotNull { (it.picture as? PlacePicture.Photo)?.file }.toSet()

  /**
   * « Ma maison » first of the list, and only one: when [chosen] has the house, any other goes back to the pin. The place
   * [shown] stays the one shown.
   */
  private fun homed(chosen: String, shown: String?): Choices {
    var list = places
    if (list.any { it.key == chosen && it.home }) list = list.map { if (it.key != chosen && it.home) it.copy(icon = PlaceIcon.Pin) else it }
    val home = list.indexOfFirst { it.home }
    if (home > 0) list = listOf(list[home]) + list.filterIndexed { k, _ -> k != home }
    val at = shown?.let { key -> list.indexOfFirst { it.key == key } }?.takeIf { it >= 0 } ?: current
    return copy(places = list, current = at.coerceIn(0, (list.size - 1).coerceAtLeast(0)))
  }

  /**
   * Without the place at [index]; the shown place stays the same one when it can, else its neighbour. Without « Ici », its
   * journey is forgotten.
   */
  fun remove(index: Int): Choices {
    if (index !in places.indices) return this
    val rest = places.filterIndexed { k, _ -> k != index }
    val shown = if (current > index) current - 1 else current
    return copy(places = rest, current = shown.coerceIn(0, (rest.size - 1).coerceAtLeast(0)), travel = if (index == hereIndex) Travel.NONE else travel)
  }

  fun follow(index: Int, spot: String): Choices = spots(index) { if (spot in it) it else it + spot }

  fun unfollow(index: Int, spot: String): Choices = spots(index) { it - spot }

  /** [spot] first: the one the frise draws. */
  fun star(index: Int, spot: String): Choices = spots(index) { listOf(spot) + (it - spot) }

  /** The bell of the place at [index]: the lowest level it rings for, null for none. */
  fun bell(index: Int, bell: Bell?): Choices = copy(places = places.mapIndexed { k, f -> if (k == index) f.copy(bell = bell) else f })

  /** The places with a bell. */
  val belled: List<FollowedPlace>
    get() = places.filter { it.bell != null }

  /**
   * The rain alert of the place at [index] (null: none). The place « Ici » takes none: it follows the phone, which Vigie
   * does not follow for the rain; the place must be saved first.
   */
  fun rain(index: Int, alert: RainAlert?): Choices {
    val f = places.getOrNull(index) ?: return this
    if (f.place.here && alert != null) return this
    val next = alert?.copy(leadMinutes = RainAlert.lead(alert.leadMinutes))
    return copy(places = places.mapIndexed { k, p -> if (k == index) p.copy(rain = next) else p })
  }

  /** The places with a rain alert, switched on or not: the list of « Mes alertes ». */
  val alerted: List<FollowedPlace>
    get() = places.filter { it.rain != null }

  /** The places whose rain alert is on: the server watches their rain. */
  val rainy: List<FollowedPlace>
    get() = places.filter { it.rain?.on == true && !it.place.here }

  /**
   * The alerts of strong gusts and of hail possible of the place at [index] (null: none), its threshold one the server takes.
   * The place « Ici » takes none, as for the rain.
   */
  fun gusts(index: Int, alert: GustAlert?): Choices {
    val f = places.getOrNull(index) ?: return this
    if (f.place.here && alert != null) return this
    val next = alert?.copy(thresholdKmh = GustAlert.kmh(alert.thresholdKmh))
    return copy(places = places.mapIndexed { k, p -> if (k == index) p.copy(gusts = next) else p })
  }

  fun hail(index: Int, alert: HailAlert?): Choices {
    val f = places.getOrNull(index) ?: return this
    if (f.place.here && alert != null) return this
    return copy(places = places.mapIndexed { k, p -> if (k == index) p.copy(hail = alert) else p })
  }

  /** The places with an alert of gusts, or of hail, switched on or not: lines of « Mes alertes ». */
  val gusted: List<FollowedPlace>
    get() = places.filter { it.gusts != null }

  val hailed: List<FollowedPlace>
    get() = places.filter { it.hail != null }

  /** The places whose alert of gusts, or of hail, is on: the server watches them. */
  val gustsOn: List<FollowedPlace>
    get() = places.filter { it.gusts?.on == true && !it.place.here }

  val hailOn: List<FollowedPlace>
    get() = places.filter { it.hail?.on == true && !it.place.here }

  /** The alert of the aurora visible of the place at [index] (null: none), its level one the server takes. Not on « Ici ». */
  fun aurora(index: Int, alert: AuroraAlert?): Choices {
    val f = places.getOrNull(index) ?: return this
    if (f.place.here && alert != null) return this
    val next = alert?.copy(level = AuroraAlert.level(alert.level))
    return copy(places = places.mapIndexed { k, p -> if (k == index) p.copy(aurora = next) else p })
  }

  /** The places with an alert of the aurora, switched on or not: lines of « Mes alertes ». */
  val auroras: List<FollowedPlace>
    get() = places.filter { it.aurora != null }

  /** The places whose alert of the aurora is on: the server watches them. */
  val aurorasOn: List<FollowedPlace>
    get() = places.filter { it.aurora?.on == true && !it.place.here }

  /**
   * The slot alert [key] ([SlotAlert.key]) becomes [alert] (null: removed); a new one goes at the end. At least one of the two
   * rounds: an alert with neither is kept as it was.
   */
  fun slot(key: String, alert: SlotAlert?): Choices {
    if (alert != null && !(alert.evening || alert.morning)) return this
    val at = slots.indexOfFirst { it.key == key }
    val next =
      when {
        alert == null -> slots.filter { it.key != key }
        at < 0 -> slots.filter { it.key != alert.key } + alert
        else -> slots.mapIndexed { k, s -> if (k == at) alert else s }.distinctBy { it.key }
      }
    return copy(slots = next)
  }

  /** The snow alert [key] ([SnowAlert.key]) becomes [alert] (null: removed), its threshold one the server takes. */
  fun snow(key: String, alert: SnowAlert?): Choices {
    val fixed = alert?.copy(thresholdCm = SnowAlert.cm(alert.thresholdCm))
    val at = snows.indexOfFirst { it.key == key }
    val next =
      when {
        fixed == null -> snows.filter { it.key != key }
        at < 0 -> snows.filter { it.key != fixed.key } + fixed
        else -> snows.mapIndexed { k, s -> if (k == at) fixed else s }.distinctBy { it.key }
      }
    return copy(snows = next)
  }

  /** The alerts on a spot or an area switched on: the server watches them. */
  val slotsOn: List<SlotAlert>
    get() = slots.filter { it.on }

  val snowsOn: List<SnowAlert>
    get() = snows.filter { it.on }

  /** Every alert of « Mes alertes », switched on or not. */
  val anyAlert: Boolean
    get() =
      alerted.isNotEmpty() || gusted.isNotEmpty() || hailed.isNotEmpty() || auroras.isNotEmpty() || slots.isNotEmpty() ||
        snows.isNotEmpty()

  /** The alerts switched on, of every kind: the number on the bell of the card. */
  val alertsOn: Int
    get() = rainy.size + gustsOn.size + hailOn.size + aurorasOn.size + slotsOn.size + snowsOn.size

  /** The rules the server is sent (`PUT /account/app/alerts`): none, nothing to send. */
  val ruled: Boolean
    get() = alertsOn > 0

  /** The server must know this phone: a place to tell (a bell, an alert on) or an alert on a spot or an area. */
  val needsServer: Boolean
    get() = sent.isNotEmpty() || slotsOn.isNotEmpty() || snowsOn.isNotEmpty()

  /** The places the server is told about: those with a bell or an alert on (rain, gusts, hail, aurora), in their order. */
  val sent: List<FollowedPlace>
    get() = places.filter { it.told }

  /** Where the place « Ici » is in the list; -1 without one. */
  val hereIndex: Int
    get() = places.indexOfFirst { it.place.here }

  val herePlace: FollowedPlace?
    get() = places.getOrNull(hereIndex)

  /**
   * « Utiliser ma position »: the place « Ici » goes to [place] and is shown. The first time it is added at the end with
   * [spots]; after that it keeps its spots, its bell and its rank (the spots follow it as in [moveHere]).
   */
  fun useHere(place: Place, spots: List<String>, catalogue: List<CatalogueSpot>? = null): Choices {
    val at = place.copy(here = true)
    val index = hereIndex
    return if (index < 0) copy(places = places + FollowedPlace(at, spots.distinct()), current = places.size) else moveHere(at, catalogue).copy(current = index)
  }

  /**
   * The place « Ici » at its new point. With the [catalogue], its spots follow the phone: those within
   * [Geo.SUGGEST_KM] of the new point stay, in their order; the others are parked and come back when the phone comes back
   * near them; none near, the nearest spots of the catalogue are followed. Without the catalogue the spots stay as they
   * were. Nothing changes without a place « Ici ».
   */
  fun moveHere(place: Place, catalogue: List<CatalogueSpot>?): Choices {
    val index = hereIndex
    if (index < 0) return this
    val before = places[index]
    val at = place.copy(here = true)
    val moved =
      if (catalogue == null) {
        before.copy(place = at)
      } else {
        val where = catalogue.associateBy { it.id }
        val all = (before.spots + before.parked).distinct()
        val near = all.filter { id -> where[id]?.let { Geo.km(at.lat, at.lon, it.lat, it.lon) <= Geo.SUGGEST_KM } == true }
        val spots = near.ifEmpty { Geo.suggested(catalogue, at.lat, at.lon) }
        before.copy(place = at, spots = spots, parked = all.filter { it !in spots })
      }
    return copy(places = places.mapIndexed { k, f -> if (k == index) moved else f })
  }

  /**
   * The « Ma position » of before (a point taken once, named [names]) becomes the place « Ici », which then follows the
   * phone: its spots, its bell and its rank stay; it has no town until the next position is read. Only the first one,
   * and only when there is no place « Ici » yet. A place without a name is taken too: it is a place « Ici » whose mark
   * a version of the app from before « Ici » dropped when it saved the places (the place search never gives one).
   */
  fun adoptHere(names: Set<String>): Choices {
    if (hereIndex >= 0) return this
    val index = places.indexOfFirst { it.place.name in names || it.place.name.isBlank() }
    if (index < 0) return this
    // A place that follows the phone has no alert of its own (rain, gusts, hail, aurora).
    return copy(
      places =
        places.mapIndexed { k, f ->
          if (k == index) f.copy(place = f.place.copy(name = "", region = null, here = true), rain = null, gusts = null, hail = null, aurora = null, icon = null, keptUtc = null)
          else f
        }
    )
  }

  /** A spot followed again is no longer parked. */
  private fun spots(index: Int, change: (List<String>) -> List<String>): Choices =
    copy(
      places =
        places.mapIndexed { k, f ->
          if (k != index) {
            f
          } else {
            val next = change(f.spots).distinct()
            f.copy(spots = next, parked = f.parked.filter { it !in next })
          }
        }
    )

  companion object {
    val EMPTY = Choices(emptyList(), 0)

    /** The longest name of a place kept from the map, as the card's (`SAVED_NAME_MAX`). */
    const val NAME_MAX = 40
  }
}

/**
 * The followed places and their spots, kept on the phone only (nothing is sent anywhere but the coordinates asked to the
 * API). Stored as one small JSON text; an unreadable text reads as no choice (the first-launch steps then come back).
 */
class PlacesStore(private val kv: KeyValue) {
  fun load(): Choices = kv.read(KEY)?.let(::decode) ?: Choices.EMPTY

  /** The photos of the places as last saved; null when what is saved cannot be read: nothing is known of them then. */
  fun photos(): Set<String>? = kv.read(KEY).let { if (it == null) emptySet() else decode(it)?.photos }

  fun save(choices: Choices) = kv.write(KEY, encode(choices))

  /**
   * When the position the place « Ici » has was read (UTC s); null when unknown (kept by an earlier version of the app). Apart from
   * the [Choices]: it changes every 5 minutes while the app is open, and is not a choice (« Annuler » compares them).
   */
  fun hereReadUtc(): Long? = kv.read(KEY_HERE_READ)?.toLongOrNull()

  fun saveHereRead(utc: Long?) = kv.write(KEY_HERE_READ, utc?.toString().orEmpty())

  companion object {
    private const val KEY = "followed_places"
    private const val KEY_HERE_READ = "here_read_utc"

    fun encode(c: Choices): String =
      buildJsonObject {
          put("current", c.current)
          put(
            "places",
            buildJsonArray {
              c.places.forEach { f ->
                add(
                  buildJsonObject {
                    put("name", f.place.name)
                    put("lat", f.place.lat)
                    put("lon", f.place.lon)
                    f.place.region?.let { put("region", it) }
                    put("spots", JsonArray(f.spots.map(::JsonPrimitive)))
                    f.bell?.let { put("bell", it.name) }
                    if (f.place.here) put("here", true)
                    if (f.parked.isNotEmpty()) put("parked", JsonArray(f.parked.map(::JsonPrimitive)))
                    f.icon?.let { put("icon", it.key) }
                    f.keptUtc?.let { put("kept", it) }
                    f.picture?.let { put("picture", it.wire) }
                    f.rain?.let { r ->
                      put(
                        "rain",
                        buildJsonObject {
                          put("lead", r.leadMinutes)
                          if (!r.on) put("on", false)
                        },
                      )
                    }
                    f.gusts?.let { g ->
                      put(
                        "gusts",
                        buildJsonObject {
                          put("kmh", g.thresholdKmh)
                          if (!g.on) put("on", false)
                        },
                      )
                    }
                    f.hail?.let { h -> put("hail", buildJsonObject { if (!h.on) put("on", false) }) }
                    f.aurora?.let { a ->
                      put(
                        "aurora",
                        buildJsonObject {
                          put("level", a.level)
                          if (a.night) put("night", true)
                          if (!a.on) put("on", false)
                        },
                      )
                    }
                  }
                )
              }
            },
          )
          if (c.travel != Travel.NONE) put("travel", travel(c.travel))
          if (c.slots.isNotEmpty()) {
            put(
              "slots",
              buildJsonArray {
                c.slots.forEach { a ->
                  add(
                    buildJsonObject {
                      put("target", target(a.target))
                      put("activity", a.activity)
                      if (!a.evening) put("evening", false)
                      if (!a.morning) put("morning", false)
                      if (!a.on) put("on", false)
                    }
                  )
                }
              },
            )
          }
          if (c.snows.isNotEmpty()) {
            put(
              "snows",
              buildJsonArray {
                c.snows.forEach { a ->
                  add(
                    buildJsonObject {
                      put("target", target(a.target))
                      put("cm", a.thresholdCm)
                      a.topM?.let { put("top", it) }
                      if (!a.on) put("on", false)
                    }
                  )
                }
              },
            )
          }
        }
        .toString()

    private fun target(t: AlertTarget): JsonObject = buildJsonObject {
      put("id", t.id)
      put("name", t.name)
      put("lat", t.lat)
      put("lon", t.lon)
    }

    private fun target(o: JsonObject?): AlertTarget? {
      o ?: return null
      val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
      val lat = (o["lat"] as? JsonPrimitive)?.doubleOrNull ?: return null
      val lon = (o["lon"] as? JsonPrimitive)?.doubleOrNull ?: return null
      return AlertTarget(id, (o["name"] as? JsonPrimitive)?.contentOrNull ?: id, lat, lon)
    }

    private fun flag(o: JsonObject, k: String) = (o[k] as? JsonPrimitive)?.booleanOrNull != false

    /** The alerts on the spots read back; one that does not read is dropped, never the others. */
    private fun slots(a: JsonArray?): List<SlotAlert> =
      a.orEmpty()
        .mapNotNull { e ->
          val o = e as? JsonObject ?: return@mapNotNull null
          val target = target(o["target"] as? JsonObject) ?: return@mapNotNull null
          val activity = (o["activity"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
          val evening = flag(o, "evening")
          val morning = flag(o, "morning")
          SlotAlert(target, activity, evening || !morning, morning, flag(o, "on"))
        }
        .distinctBy { it.key }

    private fun snows(a: JsonArray?): List<SnowAlert> =
      a.orEmpty()
        .mapNotNull { e ->
          val o = e as? JsonObject ?: return@mapNotNull null
          val target = target(o["target"] as? JsonObject) ?: return@mapNotNull null
          SnowAlert(target, SnowAlert.cm((o["cm"] as? JsonPrimitive)?.intOrNull), (o["top"] as? JsonPrimitive)?.intOrNull, flag(o, "on"))
        }
        .distinctBy { it.key }

    private fun mark(m: Mark): JsonObject = buildJsonObject {
      put("territory", m.territory)
      put("name", m.name)
      put("lat", m.lat)
      put("lon", m.lon)
      m.offsetS?.let { put("offset", it) }
    }

    private fun travel(t: Travel): JsonObject = buildJsonObject {
      t.last?.let { put("last", mark(it)) }
      t.home?.let { put("home", mark(it)) }
      t.there?.let { put("there", it) }
      if (t.card != TravelCard.NONE) put("card", t.card.name)
      t.belled?.let { put("belled", it) }
    }

    private fun mark(o: JsonObject?): Mark? {
      o ?: return null
      val territory = (o["territory"] as? JsonPrimitive)?.contentOrNull ?: return null
      val lat = (o["lat"] as? JsonPrimitive)?.doubleOrNull ?: return null
      val lon = (o["lon"] as? JsonPrimitive)?.doubleOrNull ?: return null
      return Mark(territory, (o["name"] as? JsonPrimitive)?.contentOrNull.orEmpty(), lat, lon, (o["offset"] as? JsonPrimitive)?.intOrNull)
    }

    /** A journey read back; a part that does not read is dropped, never the places. */
    private fun travel(o: JsonObject?): Travel {
      o ?: return Travel.NONE
      val home = mark(o["home"] as? JsonObject)
      val card = TravelCard.entries.firstOrNull { it.name == (o["card"] as? JsonPrimitive)?.contentOrNull } ?: TravelCard.NONE
      return Travel(
        last = mark(o["last"] as? JsonObject),
        home = home,
        there = (o["there"] as? JsonPrimitive)?.contentOrNull?.takeIf { home != null },
        card = if (home != null) card else TravelCard.NONE,
        belled = (o["belled"] as? JsonPrimitive)?.contentOrNull?.takeIf { home != null },
      )
    }

    fun decode(text: String): Choices? =
      try {
        val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
        // One place « Ici » at most: a second one would read as a fixed place at its last point.
        var hereSeen = false
        val places =
          (root["places"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val lat = o["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lon = o["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val region = (o["region"] as? JsonPrimitive)?.contentOrNull
            val spots = (o["spots"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val bell = Bell.of((o["bell"] as? JsonPrimitive)?.contentOrNull)
            val here = !hereSeen && (o["here"] as? JsonPrimitive)?.booleanOrNull == true
            if (here) hereSeen = true
            val parked = (o["parked"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            val rain =
              (o["rain"] as? JsonObject)
                ?.takeIf { !here }
                ?.let { r -> RainAlert(RainAlert.lead((r["lead"] as? JsonPrimitive)?.intOrNull), (r["on"] as? JsonPrimitive)?.booleanOrNull != false) }
            val gusts =
              (o["gusts"] as? JsonObject)
                ?.takeIf { !here }
                ?.let { g -> GustAlert(GustAlert.kmh((g["kmh"] as? JsonPrimitive)?.intOrNull), (g["on"] as? JsonPrimitive)?.booleanOrNull != false) }
            val hail = (o["hail"] as? JsonObject)?.takeIf { !here }?.let { h -> HailAlert((h["on"] as? JsonPrimitive)?.booleanOrNull != false) }
            val aurora =
              (o["aurora"] as? JsonObject)
                ?.takeIf { !here }
                ?.let { a ->
                  AuroraAlert(
                    AuroraAlert.level((a["level"] as? JsonPrimitive)?.contentOrNull),
                    night = (a["night"] as? JsonPrimitive)?.booleanOrNull == true,
                    on = (a["on"] as? JsonPrimitive)?.booleanOrNull != false,
                  )
                }
            // A place that follows the phone has the phone's picture.
            val icon = PlaceIcon.of((o["icon"] as? JsonPrimitive)?.contentOrNull)?.takeIf { !here }
            val kept = (o["kept"] as? JsonPrimitive)?.longOrNull?.takeIf { !here }
            FollowedPlace(Place(name, lat, lon, region, here), spots, bell, parked, rain, gusts, hail, aurora, icon, kept, PlacePicture.of((o["picture"] as? JsonPrimitive)?.contentOrNull))
          }
        val current = root["current"]?.jsonPrimitive?.intOrNull ?: 0
        val travel = if (hereSeen) travel(root["travel"] as? JsonObject) else Travel.NONE
        Choices(
          places,
          current.coerceIn(0, (places.size - 1).coerceAtLeast(0)),
          travel,
          slots(root["slots"] as? JsonArray),
          snows(root["snows"] as? JsonArray),
        )
      } catch (err: IllegalArgumentException) {
        null
      }
  }
}
