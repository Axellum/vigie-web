package fr.auxfilsdesidees.vigie.notify

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
 * `rainAlerts.ts`). The phone registers once with its Firebase token and keeps the secret it is given; each change sends
 * every such place, then the rain alerts, and nothing left makes the server forget the phone.
 */
object Bells {
  /**
   * What the server is sent: the token, the language, the time zone and [places]. A place without a bell, kept for its
   * rain alert, goes with `minLevel: "NONE"`: no official warning is told for it.
   */
  fun body(token: String, timeZone: String?, places: List<FollowedPlace>): String =
    buildJsonObject {
        put("token", token)
        put("lang", "fr")
        timeZone?.let { put("timeZone", it) }
        put(
          "places",
          buildJsonArray {
            places.forEach { f ->
              add(
                buildJsonObject {
                  // The server keeps 60 characters of a name and two decimals of a point (about 1 km).
                  put("name", f.place.name.ifBlank { f.place.label }.take(60))
                  put("lat", f.place.lat)
                  put("lon", f.place.lon)
                  put("radiusKm", RADIUS_KM)
                  put("minLevel", f.bell?.name ?: NO_BELL)
                }
              )
            }
          },
        )
      }
      .toString()

  /** The rain alerts switched on, for `PUT /account/app/alerts`: each on its place, named by its point. */
  fun rules(choices: Choices): String =
    buildJsonObject {
        put(
          "rules",
          buildJsonArray {
            choices.rainy.forEach { f ->
              add(
                buildJsonObject {
                  put("kind", RAIN_SOON)
                  put("lat", f.place.lat)
                  put("lon", f.place.lon)
                  put("leadMinutes", f.rain!!.leadMinutes)
                }
              )
            }
          },
        )
      }
      .toString()

  /** The server's answer of `/account/app/alerts`; null when it does not read. */
  fun alerts(text: String): AlertList? {
    val root = runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject ?: return null
    fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.longOrNull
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
        )
      }
    return AlertList(rules, history)
  }

  /** The rule the server keeps for [f] (its point to two decimals, as the server keeps it); null when it keeps none. */
  fun ruleOf(list: AlertList?, f: FollowedPlace): RuleSeen? =
    list?.rules?.firstOrNull { it.kind == RAIN_SOON && same(it.lat, f.place.lat) && same(it.lon, f.place.lon) }

  private fun same(server: Double, phone: Double) = abs(server - round2(phone)) < 1e-6

  /**
   * The followed place a notification names (`place` of its data: the point the server keeps, `lat,lon` to two
   * decimals): the place with a bell at that point first, else any place there; null when none is.
   */
  fun placeOf(choices: Choices, point: String?): FollowedPlace? {
    val parts = point?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() } ?: return null
    if (parts.size != 2) return null
    val (lat, lon) = parts
    val here = choices.places.filter { abs(round2(it.place.lat) - lat) < 1e-6 && abs(round2(it.place.lon) - lon) < 1e-6 }
    return here.firstOrNull { it.bell != null } ?: here.firstOrNull()
  }

  /** The place a rain notification names: the one with a rain alert at that point first, else any place there. */
  fun rainPlaceOf(choices: Choices, point: String?): FollowedPlace? {
    val parts = point?.split(',')?.mapNotNull { it.trim().toDoubleOrNull() } ?: return null
    if (parts.size != 2) return null
    val (lat, lon) = parts
    val here = choices.places.filter { abs(round2(it.place.lat) - lat) < 1e-6 && abs(round2(it.place.lon) - lon) < 1e-6 }
    return here.firstOrNull { it.rain != null } ?: here.firstOrNull()
  }

  private fun round2(v: Double): Double = (v * 100).roundToLong() / 100.0

  /** The radius of a place's circle: the place and its surroundings (sketch B). */
  const val RADIUS_KM = 10

  /** The `minLevel` of a place kept for its rain alert alone. */
  const val NO_BELL = "NONE"

  /** The kind of a rain alert, in the rules and in the notifications' data (`kind`). */
  const val RAIN_SOON = "rain_soon"
}

/** A rule as the server sees it: [state] `waiting`, `on`, `paused` or `outside`; the times in seconds since 1970. */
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
)

/** What a rule told: [outcome] `sent`, `quiet`, `capped`, `none` or `failed`; [eventUtc] the time of the rain. */
data class AlertTold(
  val kind: String,
  val place: String,
  val eventUtc: Long,
  val toldUtc: Long,
  val outcome: String,
  val source: String?,
  val readUtc: Long?,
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
    private const val USER_AGENT = "vigie-android (+https://github.com/Axellum/vigie-web)"

    /** Every request says it sends JSON, even without a body: the site refuses a write without a type. */
    suspend fun http(method: String, url: String, secret: String?, body: String?): Answer =
      withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
          c.requestMethod = method
          c.connectTimeout = 15_000
          c.readTimeout = 30_000
          c.setRequestProperty("User-Agent", USER_AGENT)
          c.setRequestProperty("Accept", "application/json")
          c.setRequestProperty("Content-Type", "application/json")
          secret?.let { c.setRequestProperty("Authorization", "Bearer $it") }
          if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
          }
          val status = c.responseCode
          val stream = if (status in 200..299) c.inputStream else c.errorStream
          Answer(status, stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
        } finally {
          c.disconnect()
        }
      }
  }
}

/** What the last sync did, for the page of the places and « Mes alertes ». */
sealed interface BellState {
  /** No bell and no rain alert: the server knows nothing of this phone. */
  data object Off : BellState

  /** The server has [count] places of this phone with a bell; [rain] says what became of the rain alerts. */
  data class On(val count: Int, val rain: RainSync = RainSync.None) : BellState

  /** It could not be told; the app tries again later. */
  data class Failed(val message: String) : BellState
}

/** The rain alerts after a sync: the bells never wait for them, nor fail with them. */
sealed interface RainSync {
  /** None to tell. */
  data object None : RainSync

  /** The server took them: its rules and what they told. */
  data class Told(val list: AlertList) : RainSync

  /** They could not be told: [message] says why; [later] when trying again soon may help. */
  data class Failed(val message: String, val later: Boolean) : RainSync
}

/**
 * Tells the server what the bells and the rain alerts are now. The secret stays in [prefs] (the app's private
 * preferences); [token] gives the Firebase token, asked only when a bell or an alert is on.
 */
class BellSync(private val prefs: KeyValue, private val server: BellServer, private val token: suspend () -> String) {
  val secret: String?
    get() = prefs.read(KEY_SECRET)?.takeIf { it.isNotEmpty() }

  suspend fun sync(choices: Choices, timeZone: String?): BellState {
    val known = secret
    if (choices.sent.isEmpty()) {
      forget(known)
      return BellState.Off
    }
    val token = token()
    try {
      tell(known, Bells.body(token, timeZone, choices.sent))
    } catch (err: ApiException) {
      // A server from before the rain alerts refuses a place without a bell: the bells go without those places.
      if (err.status != 400 || choices.sent.size == choices.belled.size) throw err
      if (choices.belled.isEmpty()) forget(secret) else tell(secret, Bells.body(token, timeZone, choices.belled))
      prefs.write(KEY_RULES, "")
      return BellState.On(choices.belled.size, RainSync.Failed(NOT_YET, later = false))
    }
    return BellState.On(choices.belled.size, rules(choices))
  }

  /**
   * The rain alerts on the server. Nothing is asked of a server that never had one from this phone, as long as there is
   * none: a server from before them would answer 404 to every sync of the bells.
   */
  private suspend fun rules(choices: Choices): RainSync {
    val s = secret ?: return RainSync.None
    if (choices.rainy.isEmpty() && prefs.read(KEY_RULES).isNullOrEmpty()) return RainSync.None
    return try {
      val list = server.rules(s, Bells.rules(choices)) ?: return RainSync.Failed(FAILED, later = true)
      prefs.write(KEY_RULES, if (list.rules.isEmpty()) "" else "1")
      if (choices.rainy.isEmpty() && list.history.isEmpty()) RainSync.None else RainSync.Told(list)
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
  }

  companion object {
    const val KEY_SECRET = "bell_secret"

    /** "1" while the server keeps rain alerts of this phone. */
    const val KEY_RULES = "rain_rules"

    const val NOT_YET = "Le serveur de Vigie ne calcule pas encore les alertes de pluie."
    const val REFUSED = "Le serveur de Vigie a refusé ces alertes de pluie."
    const val FAILED = "Les alertes de pluie n'ont pas pu être transmises. Nouvel essai plus tard."
  }
}
