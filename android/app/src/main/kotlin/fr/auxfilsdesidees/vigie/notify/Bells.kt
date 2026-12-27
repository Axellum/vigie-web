package fr.auxfilsdesidees.vigie.notify

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AlertTarget
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.Http
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.SlotAlert
import fr.auxfilsdesidees.vigie.data.SnowAlert
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The bells and the rain alerts of the places, without an account: the server of the site keeps this phone's places that
 * have a bell or a rain alert, sends it the official alerts that fall in the belled ones (`/account/app/device`,
 * `src/lib/server/appDevices.ts` of the site) and the rain about to start at the others (`/account/app/alerts`,
 * `rainAlerts.ts`), and the good slots of the spots and the fresh snow of the ski areas asked for (`spotAlerts.ts`). The
 * phone registers once with its Firebase token and keeps the secret it is given; each change sends every such place, then the
 * alerts, and nothing left makes the server forget the phone.
 */
object Bells {
  /**
   * What the server is sent: the token, the language, the time zone and [places]. A place without a bell, kept for its
   * rain alert, goes with `minLevel: "NONE"`: no official warning is told for it. [hereMoved]: « Ici » has gone to another
   * point since the server last took it ([BellSync]); it goes with `moved: true`, and the server tells what is already in
   * force there, once. An older server does not read it: it compares the new point without telling.
   */
  fun body(token: String, timeZone: String?, places: List<FollowedPlace>, hereMoved: Boolean = false): String =
    buildJsonObject {
        put("token", token)
        put("lang", if (Lang.en) "en" else "fr")
        timeZone?.let { put("timeZone", it) }
        put(
          "places",
          buildJsonArray {
            places.forEach { f ->
              add(
                buildJsonObject {
                  // The server keeps 60 characters of a name and two decimals of a point (about 1 km).
                  val (nLat, nLon) = Geo.gridNode2(f.place.lat, f.place.lon)
                  put("name", f.place.sentName.take(60))
                  put("lat", nLat)
                  put("lon", nLon)
                  put("radiusKm", RADIUS_KM)
                  put("minLevel", f.bell?.name ?: NO_BELL)
                  if (hereMoved && f.place.here && f.bell != null) put("moved", true)
                }
              )
            }
          },
        )
      }
      .toString()

  /**
   * The alerts switched on, for `PUT /account/app/alerts`: the rain, the gusts, the hail and the aurora on their place, named
   * by its point; a slot or the snow on its spot or area, named by its id. [withAurora] false: without the aurora (a server
   * from before it refuses it); [withGusts] false: without the gusts and the hail either; [withTargets] false: without the
   * slots and the snow either.
   */
  fun rules(choices: Choices, withTargets: Boolean = true, withGusts: Boolean = withTargets, withAurora: Boolean = withGusts): String =
    buildJsonObject {
        put(
          "rules",
          buildJsonArray {
            choices.rainy.forEach { f ->
              add(
                buildJsonObject {
                  val (nLat, nLon) = Geo.gridNode2(f.place.lat, f.place.lon)
                  put("kind", RAIN_SOON)
                  put("lat", nLat)
                  put("lon", nLon)
                  put("leadMinutes", f.rain!!.leadMinutes)
                }
              )
            }
            if (withGusts) {
              choices.gustsOn.forEach { f ->
                add(
                  buildJsonObject {
                    val (nLat, nLon) = Geo.gridNode2(f.place.lat, f.place.lon)
                    put("kind", GUSTS_SOON)
                    put("lat", nLat)
                    put("lon", nLon)
                    put("thresholdKmh", f.gusts!!.thresholdKmh)
                  }
                )
              }
              choices.hailOn.forEach { f ->
                add(
                  buildJsonObject {
                    val (nLat, nLon) = Geo.gridNode2(f.place.lat, f.place.lon)
                    put("kind", HAIL_SOON)
                    put("lat", nLat)
                    put("lon", nLon)
                  }
                )
              }
            }
            if (withAurora) {
              choices.aurorasOn.forEach { f ->
                add(
                  buildJsonObject {
                    val (nLat, nLon) = Geo.gridNode2(f.place.lat, f.place.lon)
                    put("kind", AURORA_VISIBLE)
                    put("lat", nLat)
                    put("lon", nLon)
                    put("auroraLevel", f.aurora!!.level)
                    put("night", f.aurora.night)
                  }
                )
              }
            }
            if (withTargets) {
              choices.slotsOn.forEach { a ->
                add(
                  buildJsonObject {
                    put("kind", ACTIVITY_SLOT)
                    put("target", target(a.target))
                    put("activity", a.activity)
                    put("evening", a.evening)
                    put("morning", a.morning)
                  }
                )
              }
              choices.snowsOn.forEach { a ->
                add(
                  buildJsonObject {
                    put("kind", FRESH_SNOW)
                    put("target", target(a.target))
                    put("thresholdCm", a.thresholdCm)
                  }
                )
              }
            }
          },
        )
      }
      .toString()

  /** The server keeps 80 characters of a name and four decimals of a point. */
  private fun target(t: AlertTarget) = buildJsonObject {
    put("id", t.id)
    put("name", t.name.trim().take(80))
    put("lat", t.lat)
    put("lon", t.lon)
  }

  /** The server's answer of `/account/app/alerts`; null when it does not read. */
  fun alerts(text: String): AlertList? {
    val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
    fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull

    fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull

    fun JsonObject.flag(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
    val rules =
      (root["rules"] as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val place = o["place"] as? JsonObject ?: return@mapNotNull null
        RuleSeen(
          kind = o.str("kind") ?: return@mapNotNull null,
          name = place.str("name").orEmpty(),
          lat = (place["lat"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null,
          lon = (place["lon"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null,
          leadMinutes = (o["leadMinutes"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null,
          state = o.str("state") ?: return@mapNotNull null,
          checkedUtc = o.long("checkedUtc"),
          readUtc = o.long("readUtc"),
          lastSentUtc = o.long("lastSentUtc"),
          target = o.str("target"),
          activity = o.str("activity"),
          evening = o.flag("evening"),
          morning = o.flag("morning"),
          thresholdCm = o.int("thresholdCm"),
          thresholdKmh = o.int("thresholdKmh"),
          auroraLevel = o.str("auroraLevel"),
          night = o.flag("night"),
        )
      }
    val history =
      (root["history"] as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        AlertTold(
          kind = o.str("kind") ?: return@mapNotNull null,
          place = o.str("place").orEmpty(),
          eventUtc = o.long("eventUtc") ?: return@mapNotNull null,
          toldUtc = o.long("toldUtc") ?: return@mapNotNull null,
          outcome = o.str("outcome") ?: return@mapNotNull null,
          source = o.str("source"),
          readUtc = o.long("readUtc"),
          activity = o.str("activity"),
          endUtc = o.long("endUtc"),
          amount = (o["amount"] as? JsonPrimitive)?.doubleOrNull,
        )
      }
    return AlertList(rules, history)
  }

  /**
   * The rule of [kind] (the rain by default, the gusts, the hail, the aurora) the server keeps for [f] (its point to two decimals, as the
   * server keeps it); null when it keeps none.
   */
  fun ruleOf(list: AlertList?, f: FollowedPlace, kind: String = RAIN_SOON): RuleSeen? {
    val rules = list?.rules?.filter { it.kind == kind } ?: return null
    return rules.firstOrNull { atNode(f.place, it.lat, it.lon) } ?: rules.firstOrNull { asSentBefore(f.place, it.lat, it.lon) }
  }

  /** Whether the point the server keeps ([lat], [lon]) is the node the app sends for [place] (its rules, its bell). */
  private fun atNode(place: Place, lat: Double, lon: Double): Boolean {
    val (nLat, nLon) = Geo.gridNode2(place.lat, place.lon)
    return abs(nLat - lat) < 1e-6 && abs(nLon - lon) < 1e-6
  }

  /**
   * Whether the point the server keeps is the one it worked out itself from the point an earlier version of the app sent whole:
   * two decimals with a half taken up, where the node takes it to the even one (Toulouse, 43.605: 43.61 then, 43.60 now). The
   * server keeps such a point until the app sends its places and its rules again.
   */
  private fun asSentBefore(place: Place, lat: Double, lon: Double) = abs(round2(place.lat) - lat) < 1e-6 && abs(round2(place.lon) - lon) < 1e-6

  /** The point the server keeps for the bell of « Ici », `lat,lon` to two decimals; empty when « Ici » has no bell. */
  internal fun hereNode(choices: Choices): String {
    val place = choices.herePlace?.takeIf { it.bell != null }?.place ?: return ""
    val (lat, lon) = Geo.gridNode2(place.lat, place.lon)
    return "$lat,$lon"
  }

  /** The followed places at a point the server keeps: those whose node it is, else those an earlier version sent there. */
  private fun placesAt(choices: Choices, lat: Double, lon: Double): List<FollowedPlace> =
    choices.places.filter { atNode(it.place, lat, lon) }.ifEmpty { choices.places.filter { asSentBefore(it.place, lat, lon) } }

  /** The rule the server keeps for the slot alert [a] (its spot and its activity); null when it keeps none. */
  fun ruleOf(list: AlertList?, a: SlotAlert): RuleSeen? =
    list?.rules?.firstOrNull { it.kind == ACTIVITY_SLOT && it.target == a.target.id && it.activity == a.activity }

  /** The rule the server keeps for the snow alert [a] (its area); null when it keeps none. */
  fun ruleOf(list: AlertList?, a: SnowAlert): RuleSeen? = list?.rules?.firstOrNull { it.kind == FRESH_SNOW && it.target == a.target.id }

  /**
   * The followed place a notification names (`place` of its data: the point the server keeps, `lat,lon` to two
   * decimals): the place with a bell at that point first, else any place there; null when none is.
   */
  fun placeOf(choices: Choices, point: String?): FollowedPlace? {
    val parts = point?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() } ?: return null
    if (parts.size != 2) return null
    val (lat, lon) = parts
    val here = placesAt(choices, lat, lon)
    return here.firstOrNull { it.bell != null } ?: here.firstOrNull()
  }

  /**
   * The place a notification of the rain, the gusts or the hail ([kind]) names: the one with that alert at that point first,
   * else any place there.
   */
  fun rainPlaceOf(choices: Choices, point: String?, kind: String = RAIN_SOON): FollowedPlace? {
    val parts = point?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() } ?: return null
    if (parts.size != 2) return null
    val (lat, lon) = parts
    val here = placesAt(choices, lat, lon)
    val has: (FollowedPlace) -> Boolean =
      when (kind) {
        GUSTS_SOON -> { f -> f.gusts != null || f.hail != null }
        HAIL_SOON -> { f -> f.hail != null || f.gusts != null }
        else -> { f -> f.rain != null }
      }
    return here.firstOrNull(has) ?: here.firstOrNull()
  }

  /** Whether a notification of [kind] opens the Détails of its place: the rain, the gusts and the hail. */
  fun onPlace(kind: String?): Boolean = kind == RAIN_SOON || kind == GUSTS_SOON || kind == HAIL_SOON

  /**
   * The server's [list] keeps none of the slots and snows switched on in [choices], none of the gusts and hail, or none of the
   * aurora: a server from before them, which refused them, or one that never got them. « Mes alertes » then sends them again,
   * so the sync says why they wait.
   */
  fun targetsMissing(choices: Choices, list: AlertList): Boolean =
    ((choices.slotsOn.isNotEmpty() || choices.snowsOn.isNotEmpty()) && list.rules.none { it.target != null }) ||
      ((choices.gustsOn.isNotEmpty() || choices.hailOn.isNotEmpty()) && list.rules.none { it.kind == GUSTS_SOON || it.kind == HAIL_SOON }) ||
      (choices.aurorasOn.isNotEmpty() && list.rules.none { it.kind == AURORA_VISIBLE })

  /** The place whose Mer tab shows the spot [id]: the place shown first, else the first that follows it; null when none does. */
  fun slotPlaceOf(choices: Choices, id: String): FollowedPlace? =
    choices.currentPlace?.takeIf { id in it.spots } ?: choices.places.firstOrNull { id in it.spots }

  /**
   * The place whose Pistes tab shows the ski area [id] of a snow alert: the nearest followed place that follows no spot, within
   * [withinKm] of the area (`NearbyBoard.SKI_KM`, what makes its fourth tab « Pistes »); null when none is, or the area has no
   * alert.
   */
  fun snowPlaceOf(choices: Choices, id: String, withinKm: Double): FollowedPlace? {
    val area = choices.snows.firstOrNull { it.target.id == id }?.target ?: return null
    return choices.places
      .filter { it.spots.isEmpty() }
      .map { it to Geo.km(it.place.lat, it.place.lon, area.lat, area.lon) }
      .filter { it.second <= withinKm }
      .minByOrNull { it.second }
      ?.first
  }

  private fun round2(v: Double): Double = (v * 100).roundToLong() / 100.0

  /** The radius of a place's circle: the place and its surroundings (sketch B). */
  const val RADIUS_KM = 10

  /** The `minLevel` of a place kept for its rain alert alone. */
  const val NO_BELL = "NONE"

  /** The kind of a rain alert, in the rules and in the notifications' data (`kind`). */
  const val RAIN_SOON = "rain_soon"

  /** The kinds of the alerts of strong gusts and of hail possible at a place; their notifications name it as the rain's. */
  const val GUSTS_SOON = "gusts_soon"
  const val HAIL_SOON = "hail_soon"

  /**
   * The kind of the alert of the aurora visible at a place; its notification names the place as the rain's, and opens « Mes
   * alertes » (the app has no page of the aurora yet).
   */
  const val AURORA_VISIBLE = "aurora_visible"

  /** The kinds of the alerts on a spot and on a ski area; their notifications name it in `target` (and `activity`). */
  const val ACTIVITY_SLOT = "activity_slot"
  const val FRESH_SNOW = "fresh_snow"

  /** Pre-departure route alert notification (`data.kind`). */
  const val ROUTE_ALERT = "route_alert"
}

/**
 * A rule as the server sees it: [state] `waiting`, `on`, `paused` or `outside`; the times in seconds since 1970. A rule on a
 * spot or an area names it by [target] (and [activity], [evening], [morning] for a slot, [thresholdCm] for the snow); the
 * gusts have their [thresholdKmh], the aurora its [auroraLevel] and whether it may ring at [night].
 */
data class RuleSeen(
  val kind: String,
  val name: String,
  val lat: Double,
  val lon: Double,
  val leadMinutes: Int,
  val state: String,
  val checkedUtc: Long?,
  val readUtc: Long?,
  val lastSentUtc: Long?,
  val target: String? = null,
  val activity: String? = null,
  val evening: Boolean? = null,
  val morning: Boolean? = null,
  val thresholdCm: Int? = null,
  val thresholdKmh: Int? = null,
  val auroraLevel: String? = null,
  val night: Boolean? = null,
)

/**
 * What a rule told: [outcome] `sent`, `quiet`, `capped`, `none` or `failed`; [eventUtc] the time of the rain, the start of a
 * slot, of the snow, of the gusts or the hail, of the best hours of the aurora. A slot has its [activity] and its end
 * ([endUtc]); the snow its [amount] in cm over 48 hours; the gusts their strongest gust in km/h ([amount]), the hail the
 * model's highest diagnostic in kg/m²; the aurora the chance at its best hour in % ([amount]) and their end ([endUtc]).
 */
data class AlertTold(
  val kind: String,
  val place: String,
  val eventUtc: Long,
  val toldUtc: Long,
  val outcome: String,
  val source: String?,
  val readUtc: Long?,
  val activity: String? = null,
  val endUtc: Long? = null,
  val amount: Double? = null,
)

/** The server's rules of this phone and what they told in 30 days, the latest first. */
data class AlertList(val rules: List<RuleSeen>, val history: List<AlertTold>)

/** One request to the server: its status and its body. */
data class Answer(val status: Int, val body: String)

/** The site's server for the bells; [send] is the network, replaced in the tests. */
class BellServer(
  private val siteUrl: String,
  private val send: suspend (method: String, url: String, secret: String?, body: String?) -> Answer = ::http,
) {
  private val url = "${siteUrl.trimEnd('/')}/account/app/device"
  private val alertsUrl = "${siteUrl.trimEnd('/')}/account/app/alerts"

  /** A new device: the secret, shown once. */
  suspend fun register(body: String): String {
    val answer = check(send("POST", url, null, body))
    return (Json.parseToJsonElement(answer.body) as? JsonObject)?.get("secret")?.jsonPrimitive?.contentOrNull
      ?: throw ApiException(answer.status)
  }

  /** The places now; false when the server no longer knows the secret (it forgot the phone: register again). */
  suspend fun update(secret: String, body: String): Boolean {
    val answer = send("PUT", url, secret, body)
    if (answer.status == 401) return false
    check(answer)
    return true
  }

  /** Forget the phone; a secret the server no longer knows is already forgotten. */
  suspend fun remove(secret: String) {
    val answer = send("DELETE", url, secret, null)
    if (answer.status != 401) check(answer)
  }

  /** A test notification: how many were sent (0 or 1); null when the server no longer knows the phone. */
  suspend fun test(secret: String): Int? {
    val answer = send("POST", "$url/test", secret, "{}")
    if (answer.status == 401) return null
    check(answer)
    return (Json.parseToJsonElement(answer.body) as? JsonObject)?.get("sent")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
  }

  /** The rain alerts now ([body] of [Bells.rules]): the server's rules after; null when it no longer knows the secret. */
  suspend fun rules(secret: String, body: String): AlertList? {
    val answer = send("PUT", alertsUrl, secret, body)
    if (answer.status == 401) return null
    return Bells.alerts(check(answer).body) ?: throw ApiException(answer.status)
  }

  /** The rules and what they told; null when the server no longer knows the secret. */
  suspend fun alerts(secret: String): AlertList? {
    val answer = send("GET", alertsUrl, secret, null)
    if (answer.status == 401) return null
    return Bells.alerts(check(answer).body) ?: throw ApiException(answer.status)
  }

  private fun check(answer: Answer): Answer = if (answer.status in 200..299) answer else throw ApiException(answer.status)

  companion object {
    /** Every request says it sends JSON, even without a body: the site refuses a write without a type. */
    suspend fun http(method: String, url: String, secret: String?, body: String?): Answer =
      Http.send(method, url, secret, body)
  }
}

/** What the last sync did, for the page of the places and « Mes alertes ». */
sealed interface BellState {
  /** No bell and no rain alert: the server knows nothing of this phone. */
  data object Off : BellState

  /** The server has [count] places of this phone with a bell; [rain] says what became of the rain alerts. */
  data class On(val count: Int, val rain: RainSync = RainSync.None) : BellState

  /** It could not be told; the app tries again later. [full]: the server asks to be left alone for a while (429, 503). */
  data class Failed(val message: String, val full: Boolean = false) : BellState
}

/** The rain alerts after a sync: the bells never wait for them, nor fail with them. */
sealed interface RainSync {
  /** None to tell. */
  data object None : RainSync

  /** The server took them: its rules and what they told; [note] when it took the rain only (a server from before the slots). */
  data class Told(val list: AlertList, val note: String? = null) : RainSync

  /** They could not be told: [message] says why; [later] when trying again soon may help. */
  data class Failed(val message: String, val later: Boolean) : RainSync
}

/**
 * Tells the server what the bells and the rain alerts are now. The secret stays in [prefs] (the app's private
 * preferences); [token] gives the Firebase token, asked only when a bell or an alert is on.
 */
class BellSync(
  private val prefs: KeyValue,
  private val server: BellServer,
  private val hasSavedRoutes: () -> Boolean = { false },
  private val token: suspend () -> String,
) {
  val secret: String?
    get() = prefs.read(KEY_SECRET)?.takeIf { it.isNotEmpty() }

  /**
   * Ensures an anonymous `device_secret` exists for signed-out saved routes by provisioning
   * `POST /account/app/device` with `places = []` when absent.
   */
  suspend fun ensureSecret(timeZone: String?): String {
    secret?.let { return it }
    val tok = token()
    tell(null, Bells.body(tok, timeZone, emptyList()))
    return requireNotNull(secret) { "Missing device secret after registration" }
  }

  /**
   * The secret after the server refused the one kept here (it forgot the phone): the phone registers again, with its places
   * and their bells. A server that still knows it keeps it, its places told again.
   */
  suspend fun renewSecret(choices: Choices, timeZone: String?): String {
    val tok = token()
    tell(secret, Bells.body(tok, timeZone, choices.sent))
    return requireNotNull(secret) { "Missing device secret after registration" }
  }

  suspend fun sync(choices: Choices, timeZone: String?): BellState {
    val known = secret
    // The alerts on the spots and the areas need the phone on the server, with no place: nothing at all, it forgets the phone,
    // UNLESS saved regular routes exist on the device (otherwise DELETE /account/app/device would ON DELETE CASCADE them).
    if (!choices.needsServer) {
      if (!hasSavedRoutes()) {
        forget(known)
      } else if (known != null) {
        // Keep the device alive on the server with empty places so seen_at refreshes without wiping routes.
        runCatching {
          val tok = token()
          tell(known, Bells.body(tok, timeZone, emptyList()))
        }
        prefs.write(KEY_HERE, "")
      }
      return BellState.Off
    }
    // « Ici » has moved when the server took it elsewhere last: known only once it took it, so a failed call says it again.
    val here = Bells.hereNode(choices)
    val moved = here.isNotEmpty() && prefs.read(KEY_HERE).let { !it.isNullOrEmpty() && it != here }
    val token = token()
    try {
      tell(known, Bells.body(token, timeZone, choices.sent, moved))
    } catch (err: ApiException) {
      // A server from before the rain alerts refuses a place without a bell: the bells go without those places.
      if (err.status != 400 || choices.sent.size == choices.belled.size) throw err
      if (choices.belled.isEmpty()) forget(secret) else tell(secret, Bells.body(token, timeZone, choices.belled, moved))
      prefs.write(KEY_HERE, here)
      prefs.write(KEY_RULES, "")
      return BellState.On(choices.belled.size, RainSync.Failed(NOT_YET, later = false))
    }
    prefs.write(KEY_HERE, here)
    return BellState.On(choices.belled.size, rules(choices))
  }

  /**
   * Once, at the first start of the version that says when « Ici » moved: the point it has is the one the server keeps, as
   * every move was told at once. Called before « Ici » follows the phone: its first move is then said too.
   */
  fun noteHere(choices: Choices) {
    if (prefs.read(KEY_HERE) == null) prefs.write(KEY_HERE, if (secret == null) "" else Bells.hereNode(choices))
  }

  /**
   * The alerts on the server. Nothing is asked of a server that never had one from this phone, as long as there is none: a
   * server from before them would answer 404 to every sync of the bells. A server from before the aurora refuses it (400):
   * the others go without it; one from before the gusts and the hail refuses them too; one from before the slots refuses
   * those too: the rain goes alone. The note says why the others wait.
   */
  private suspend fun rules(choices: Choices): RainSync {
    val s = secret ?: return RainSync.None
    if (!choices.ruled && prefs.read(KEY_RULES).isNullOrEmpty()) return RainSync.None
    return try {
      val aurora = choices.aurorasOn.isNotEmpty()
      val gusts = choices.gustsOn.isNotEmpty() || choices.hailOn.isNotEmpty()
      val targets = choices.slotsOn.isNotEmpty() || choices.snowsOn.isNotEmpty()
      // The newest rules first, then without what an older server refuses: the aurora, then the gusts and the hail, then the
      // slots and snows.
      val tries =
        listOfNotNull(
          Try(withTargets = true, withGusts = true, withAurora = true, note = null),
          Try(withTargets = true, withGusts = true, withAurora = false, note = AURORA_NOT_YET).takeIf { aurora },
          Try(true, false, false, if (aurora) GUSTS_AURORA_NOT_YET else GUSTS_NOT_YET).takeIf { gusts },
          Try(false, false, false, if (gusts || aurora) ONLY_RAIN else TARGETS_NOT_YET).takeIf { targets },
        )
      var note: String? = null
      var list: AlertList? = null
      for ((k, attempt) in tries.withIndex()) {
        try {
          list = server.rules(s, Bells.rules(choices, attempt.withTargets, attempt.withGusts, attempt.withAurora))
          note = attempt.note
          break
        } catch (err: ApiException) {
          if (err.status != 400 || k == tries.lastIndex) throw err
        }
      }
      list ?: return RainSync.Failed(FAILED, later = true)
      prefs.write(KEY_RULES, if (list.rules.isEmpty()) "" else "1")
      if (!choices.ruled && list.history.isEmpty()) RainSync.None else RainSync.Told(list, note)
    } catch (err: ApiException) {
      when (err.status) {
        404 -> RainSync.Failed(NOT_YET, later = false)
        400 -> RainSync.Failed(REFUSED, later = false)
        else -> RainSync.Failed(FAILED, later = true)
      }
    }
  }

  /** The rain alerts and what they told; null when the phone has none on the server (or the server forgot it). */
  suspend fun alerts(): AlertList? = secret?.let { server.alerts(it) }

  /** A test notification; null when the phone has no bell (or the server forgot it). */
  suspend fun test(): Int? = secret?.let { server.test(it) }

  private suspend fun tell(known: String?, body: String) {
    if (known == null || !server.update(known, body)) prefs.write(KEY_SECRET, server.register(body))
  }

  private suspend fun forget(known: String?) {
    if (known == null) return
    server.remove(known)
    prefs.write(KEY_SECRET, "")
    prefs.write(KEY_RULES, "")
    prefs.write(KEY_HERE, "")
  }

  companion object {
    const val KEY_SECRET = "bell_secret"

    /** "1" while the server keeps rain alerts of this phone. */
    const val KEY_RULES = "rain_rules"

    /** The point of « Ici » the server last took for its bell ([Bells.hereNode]); empty when it has none there. */
    const val KEY_HERE = "here_told"

    val NOT_YET: String
      get() = Lang.pick(
        "Le serveur de Vigie ne calcule pas encore les alertes de pluie.",
        "The Vigie server does not compute rain alerts yet.",
      )
    val REFUSED: String
      get() = Lang.pick(
        "Le serveur de Vigie a refusé ces alertes de pluie.",
        "The Vigie server refused these rain alerts.",
      )
    val FAILED: String
      get() = Lang.pick(
        "Les alertes n'ont pas pu être transmises. Nouvel essai plus tard.",
        "The alerts could not be sent. Will try again later.",
      )
    val TARGETS_NOT_YET: String
      get() = Lang.pick(
        "Le serveur de Vigie ne calcule pas encore les créneaux ni la neige fraîche : seules les alertes de pluie sont actives.",
        "The Vigie server does not compute activity slots or fresh snow yet: only rain alerts are active.",
      )
    val GUSTS_NOT_YET: String
      get() = Lang.pick(
        "Le serveur de Vigie ne calcule pas encore les rafales ni la grêle : ces alertes attendent.",
        "The Vigie server does not compute gusts or hail yet: these alerts are waiting.",
      )
    val AURORA_NOT_YET: String
      get() = Lang.pick(
        "Le serveur de Vigie ne calcule pas encore les aurores : ces alertes attendent.",
        "The Vigie server does not compute aurora alerts yet: these alerts are waiting.",
      )
    val GUSTS_AURORA_NOT_YET: String
      get() = Lang.pick(
        "Le serveur de Vigie ne calcule pas encore les rafales, la grêle ni les aurores : ces alertes attendent.",
        "The Vigie server does not compute gusts, hail or aurora yet: these alerts are waiting.",
      )
    val ONLY_RAIN: String
      get() = Lang.pick(
        "Le serveur de Vigie ne calcule pas encore les rafales, la grêle, les aurores, les créneaux ni la neige fraîche : seules les " +
          "alertes de pluie sont actives.",
        "The Vigie server does not compute gusts, hail, aurora, activity slots or fresh snow yet: only rain alerts are active.",
      )
  }

  /** One way of sending the rules: what goes, and what the note says when the server takes it. */
  private data class Try(val withTargets: Boolean, val withGusts: Boolean, val withAurora: Boolean, val note: String?)
}
