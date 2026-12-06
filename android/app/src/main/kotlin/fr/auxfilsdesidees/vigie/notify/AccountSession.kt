package fr.auxfilsdesidees.vigie.notify

import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.SavedRoute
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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

// Vigie account sign-in and session on Android (`/account/app/auth/...` and `/account/app/account`):
// - Sign in with Google (ID token verified server-side), passkey (Credential Manager, API 28+), or 6-digit e-mail code.
// - Keeps a per-device bearer session token (only its SHA-256 is stored on the server; visible and revocable from the
//   site's "Connected devices" list).
// - Reads the account's name, e-mail, zones, quiet hours, and subscription entitlement (with gift code redemption).
// - Syncs the phone's Firebase Cloud Messaging token when notifications are available so account zone alerts arrive here.

/** What sign-in methods the Vigie server offers to the Android app. */
data class AuthConfig(
  val googleClientId: String?,
  val passkey: Boolean,
  val email: Boolean,
  val signup: String,
)

/** A zone followed in the Vigie account. */
data class AccountZone(val name: String, val minLevel: String)

/** A saved place shared between the website and the Android app. */
data class AccountPlace(
  val id: String,
  val name: String,
  val kind: String,
  val lat: Double,
  val lon: Double,
  val radiusKm: Int,
  val profile: String?,
)

/** Outcome of syncing local places with `/account/app/places`. */
data class PlacesSyncResult(
  val added: Int,
  val skippedFull: Int,
  val places: List<AccountPlace>,
  val maxPlaces: Int,
  val enforced: Boolean,
)

/** Subscription entitlement as reported by the server (`entitlement()`). */
data class AccountSubscription(
  val plan: String,
  val enforced: Boolean,
  val status: String?,
  val source: String?,
  val untilEpochSeconds: Long?,
  val daysLeft: Int?,
  val autoRenew: Boolean,
  val cancelAtPeriodEnd: Boolean,
  val placesLimit: Int?,
  val beachesLimit: Int?,
  val skiAreasLimit: Int?,
  val routesLimit: Int? = null,
  val modules: List<String> = emptyList(),
)

/** Snapshot of the signed-in account, cached locally for offline display. */
data class AccountProfile(
  val name: String,
  val email: String?,
  val quietHours: Boolean,
  val zones: List<AccountZone>,
  val subscription: AccountSubscription,
  val passkeysCount: Int,
  val places: List<AccountPlace> = emptyList(),
  val maxPlaces: Int = 20,
)

/** Returned after requesting a 6-digit e-mail code. */
data class EmailCodeStart(val id: String, val email: String)

/** Returned by `/account/app/auth/passkey/options` or `register-options`. */
data class PasskeyChallenge(val id: String, val optionsJson: String)

/** Result of completing any sign-in flow. */
data class SignInResult(val token: String, val created: Boolean, val account: AccountProfile, val rawAccountJson: String)

/** Server error with an optional machine-readable `code` from `{ "error": "..." }` and remaining tries (`left`). */
class AccountServerException(val status: Int, val code: String? = null, val left: Int? = null) :
  Exception(code ?: "HTTP $status")

/** HTTP client for Vigie's Android account endpoints; [send] defaults to [BellServer.http] and is replaced in tests. */
class AccountServer(
  siteUrl: String,
  private val send: suspend (method: String, url: String, secret: String?, body: String?) -> Answer = BellServer::http,
) {
  private val base = "${siteUrl.trimEnd('/')}/account/app"

  suspend fun authConfig(): AuthConfig {
    val answer = check(send("GET", "$base/auth/config", null, null))
    val o = parse(answer.body) ?: throw AccountServerException(answer.status)
    return AuthConfig(
      googleClientId = o.text("googleClientId"),
      passkey = o.bool("passkey") ?: false,
      email = o.bool("email") ?: false,
      signup = o.text("signup") ?: "invitation",
    )
  }

  suspend fun signInWithGoogle(idToken: String, nonce: String, label: String?, lang: String): SignInResult {
    val body = buildJsonObject {
        put("idToken", idToken)
        put("nonce", nonce)
        label?.let { put("label", it) }
        put("lang", lang)
      }
      .toString()
    val answer = check(send("POST", "$base/auth/google", null, body))
    return parseSignIn(answer)
  }

  suspend fun startEmailCode(email: String, lang: String): EmailCodeStart {
    val body = buildJsonObject {
        put("email", email)
        put("lang", lang)
      }
      .toString()
    val answer = check(send("POST", "$base/auth/email/start", null, body))
    val o = parse(answer.body) ?: throw AccountServerException(answer.status)
    val id = o.text("id") ?: throw AccountServerException(answer.status)
    val normalized = o.text("email") ?: email
    return EmailCodeStart(id, normalized)
  }

  suspend fun verifyEmailCode(id: String, code: String, label: String?, lang: String): SignInResult {
    val body = buildJsonObject {
        put("id", id)
        put("code", code)
        label?.let { put("label", it) }
        put("lang", lang)
      }
      .toString()
    val answer = check(send("POST", "$base/auth/email/verify", null, body))
    return parseSignIn(answer)
  }

  suspend fun passkeyLoginOptions(): PasskeyChallenge {
    val answer = check(send("POST", "$base/auth/passkey/options", null, "{}"))
    return parseChallenge(answer)
  }

  suspend fun verifyPasskeyLogin(id: String, responseJson: String, label: String?): SignInResult {
    val responseObj = parse(responseJson) ?: throw AccountServerException(400, "refused")
    val body = buildJsonObject {
        put("id", id)
        put("response", responseObj)
        label?.let { put("label", it) }
      }
      .toString()
    val answer = check(send("POST", "$base/auth/passkey/verify", null, body))
    return parseSignIn(answer)
  }

  suspend fun passkeyRegisterOptions(token: String): PasskeyChallenge? {
    val answer = send("POST", "$base/auth/passkey/register-options", token, "{}")
    if (answer.status == 401) return null
    return parseChallenge(check(answer))
  }

  suspend fun verifyPasskeyRegister(token: String, id: String, responseJson: String): Pair<AccountProfile, String>? {
    val responseObj = parse(responseJson) ?: throw AccountServerException(400, "refused")
    val body = buildJsonObject {
        put("id", id)
        put("response", responseObj)
      }
      .toString()
    val answer = send("POST", "$base/auth/passkey/register", token, body)
    if (answer.status == 401) return null
    val o = parse(check(answer).body) ?: throw AccountServerException(answer.status)
    val accObj = o["account"] as? JsonObject ?: throw AccountServerException(answer.status)
    val raw = accObj.toString()
    val parsed = parseAccount(raw) ?: throw AccountServerException(answer.status)
    return parsed to raw
  }

  /** Reads the account snapshot; returns null when the server no longer recognizes the session (401). */
  suspend fun account(token: String): Pair<AccountProfile, String>? {
    val answer = send("GET", "$base/account", token, null)
    if (answer.status == 401) return null
    check(answer)
    val parsed = parseAccount(answer.body) ?: throw AccountServerException(answer.status)
    return parsed to answer.body
  }

  /** Registers or refreshes the phone's Firebase token on the signed-in account; false on 401. */
  suspend fun setPushToken(token: String, fcmToken: String): Boolean {
    val answer = send("PUT", "$base/account", token, buildJsonObject { put("token", fcmToken) }.toString())
    if (answer.status == 401) return false
    check(answer)
    return true
  }

  /** Signs out this phone session (and removes its optional FCM push token). 401 counts as already signed out. */
  suspend fun signOut(token: String, fcmToken: String?) {
    val body = if (fcmToken != null) buildJsonObject { put("token", fcmToken) }.toString() else "{}"
    val answer = send("DELETE", "$base/account", token, body)
    if (answer.status != 401) check(answer)
  }

  /** Sends a test notification to this phone; null on 401. */
  suspend fun testPush(token: String, fcmToken: String?): Int? {
    val body = if (fcmToken != null) buildJsonObject { put("token", fcmToken) }.toString() else "{}"
    val answer = send("POST", "$base/account/test", token, body)
    if (answer.status == 401) return null
    return parse(check(answer).body)?.get("sent")?.jsonPrimitive?.intOrNull ?: 0
  }

  /** Redeems a gift subscription code; null on 401. */
  suspend fun redeemCode(token: String, code: String): Pair<AccountProfile, String>? {
    val answer = send("POST", "$base/account/code", token, buildJsonObject { put("code", code) }.toString())
    if (answer.status == 401) return null
    val o = parse(check(answer).body) ?: throw AccountServerException(answer.status)
    val accObj = o["account"] as? JsonObject ?: throw AccountServerException(answer.status)
    val raw = accObj.toString()
    val parsed = parseAccount(raw) ?: throw AccountServerException(answer.status)
    return parsed to raw
  }

  /** Merges local phone places into the account's shared places (`POST /account/app/places`); null on 401. */
  suspend fun mergePlaces(token: String, localPlaces: List<Place>): PlacesSyncResult? {
    val body = buildJsonObject {
        put(
          "places",
          buildJsonArray {
            localPlaces.filterNot { it.here }.forEach { p ->
              add(
                buildJsonObject {
                  put("name", p.name.ifBlank { p.label }.take(60))
                  put("lat", p.lat)
                  put("lon", p.lon)
                  put("radiusKm", 25)
                }
              )
            }
          },
        )
      }
      .toString()
    val answer = send("POST", "$base/places", token, body)
    if (answer.status == 401) return null
    val o = parse(check(answer).body) ?: throw AccountServerException(answer.status)
    return PlacesSyncResult(
      added = o["added"]?.jsonPrimitive?.intOrNull ?: 0,
      skippedFull = o["skippedFull"]?.jsonPrimitive?.intOrNull ?: 0,
      places = parsePlaces(o["places"] as? JsonArray),
      maxPlaces = o["maxPlaces"]?.jsonPrimitive?.intOrNull ?: 20,
      enforced = o.bool("enforced") ?: false,
    )
  }

  /** Adds a single place to the account (`POST /account/app/places`); null on 401. */
  suspend fun addAccountPlace(token: String, place: Place): List<AccountPlace>? {
    val body = buildJsonObject {
        put("name", place.name.ifBlank { place.label }.take(60))
        put("lat", place.lat)
        put("lon", place.lon)
        put("radiusKm", 25)
      }
      .toString()
    val answer = send("POST", "$base/places", token, body)
    if (answer.status == 401) return null
    val o = parse(check(answer).body) ?: throw AccountServerException(answer.status)
    return parsePlaces(o["places"] as? JsonArray)
  }

  /** Removes a place by coordinates from the account (`DELETE /account/app/places`); null on 401. */
  suspend fun removeAccountPlace(token: String, lat: Double, lon: Double): List<AccountPlace>? {
    val body = buildJsonObject {
        put("lat", lat)
        put("lon", lon)
      }
      .toString()
    val answer = send("DELETE", "$base/places", token, body)
    if (answer.status == 401) return null
    val o = parse(check(answer).body) ?: throw AccountServerException(answer.status)
    return parsePlaces(o["places"] as? JsonArray)
  }

  /** Merges anonymous device routes (`POST /account/app/routes` `{ mergeDeviceSecret }`) on sign-in; null on 401. */
  suspend fun mergeDeviceRoutes(token: String, deviceSecret: String): List<SavedRoute>? {
    val body = buildJsonObject { put("mergeDeviceSecret", deviceSecret) }.toString()
    val answer = send("POST", "$base/routes", token, body)
    if (answer.status == 401) return null
    val o = parse(check(answer).body) ?: throw AccountServerException(answer.status)
    return RouteRepository.parseSavedRoutes(o["routes"] as? JsonArray)
  }

  private fun parseChallenge(answer: Answer): PasskeyChallenge {
    val o = parse(answer.body) ?: throw AccountServerException(answer.status)
    val id = o.text("id") ?: throw AccountServerException(answer.status)
    val options = o["options"] as? JsonObject ?: throw AccountServerException(answer.status)
    return PasskeyChallenge(id, options.toString())
  }

  private fun parseSignIn(answer: Answer): SignInResult {
    val o = parse(answer.body) ?: throw AccountServerException(answer.status)
    val token = o.text("token") ?: throw AccountServerException(answer.status)
    val created = o.bool("created") ?: false
    val accObj = o["account"] as? JsonObject ?: throw AccountServerException(answer.status)
    val raw = accObj.toString()
    val parsed = parseAccount(raw) ?: throw AccountServerException(answer.status)
    return SignInResult(token, created, parsed, raw)
  }

  private fun check(answer: Answer): Answer {
    if (answer.status in 200..299) return answer
    val o = parse(answer.body)
    val code = o?.text("error")
    val left = o?.get("left")?.jsonPrimitive?.intOrNull
    throw AccountServerException(answer.status, code, left)
  }

  companion object {
    private fun parse(body: String): JsonObject? = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.bool(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull

    fun parseAccount(body: String): AccountProfile? {
      val o = parse(body) ?: return null
      val name = o.text("name") ?: return null
      val email = o.text("email")
      val quiet = o.bool("quietHours") ?: false
      val zones =
        (o["zones"] as? JsonArray).orEmpty().mapNotNull { z ->
          val zone = z as? JsonObject ?: return@mapNotNull null
          val zoneName = zone.text("name") ?: return@mapNotNull null
          AccountZone(zoneName, zone.text("minLevel") ?: "YELLOW")
        }
      val subObj = o["subscription"] as? JsonObject
      val limitsObj = subObj?.get("limits") as? JsonObject
      val sub =
        AccountSubscription(
          plan = subObj?.text("plan") ?: "free",
          enforced = subObj?.bool("enforced") ?: false,
          status = subObj?.text("status"),
          source = subObj?.text("source"),
          untilEpochSeconds = subObj?.get("until")?.jsonPrimitive?.longOrNull,
          daysLeft = subObj?.get("daysLeft")?.jsonPrimitive?.intOrNull,
          autoRenew = subObj?.bool("autoRenew") ?: false,
          cancelAtPeriodEnd = subObj?.bool("cancelAtPeriodEnd") ?: false,
          placesLimit = limitsObj?.get("places")?.jsonPrimitive?.intOrNull,
          beachesLimit = limitsObj?.get("beaches")?.jsonPrimitive?.intOrNull,
          skiAreasLimit = limitsObj?.get("ski_areas")?.jsonPrimitive?.intOrNull,
          routesLimit = limitsObj?.get("routes")?.jsonPrimitive?.intOrNull,
          modules = (subObj?.get("modules") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
        )
      val passkeysCount = o["passkeysCount"]?.jsonPrimitive?.intOrNull ?: 0
      val places = parsePlaces(o["places"] as? JsonArray)
      val maxPlaces = o["maxPlaces"]?.jsonPrimitive?.intOrNull ?: 20
      return AccountProfile(name, email, quiet, zones, sub, passkeysCount, places, maxPlaces)
    }

    internal fun parsePlaces(arr: JsonArray?): List<AccountPlace> =
      arr.orEmpty().mapNotNull { item ->
        val p = item as? JsonObject ?: return@mapNotNull null
        val id = p.text("id") ?: return@mapNotNull null
        val name = p.text("name") ?: return@mapNotNull null
        val lat = p["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
        val lon = p["lon"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
        AccountPlace(
          id = id,
          name = name,
          kind = p.text("kind") ?: "place",
          lat = lat,
          lon = lon,
          radiusKm = p["radiusKm"]?.jsonPrimitive?.intOrNull ?: 25,
          profile = p.text("profile"),
        )
      }
  }
}

/** Merges remote account places into local phone [Choices] without touching « Ici » or duplicating nearby points. */
object AccountPlacesMerger {
  private const val SAME_POINT_DEG = 0.005

  fun samePoint(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Boolean =
    abs(lat1 - lat2) <= SAME_POINT_DEG && abs(lon1 - lon2) <= SAME_POINT_DEG

  fun mergeIntoChoices(local: Choices, remote: List<AccountPlace>, catalogue: List<CatalogueSpot>?): Choices {
    var result = local
    for (rp in remote) {
      val exists = result.places.any { !it.place.here && samePoint(it.place.lat, it.place.lon, rp.lat, rp.lon) }
      if (exists) continue
      val place = Place(name = rp.name, lat = rp.lat, lon = rp.lon)
      val spots = catalogue?.let { Geo.suggested(it, rp.lat, rp.lon) }.orEmpty()
      val updated = result.copy(places = result.places + FollowedPlace(place, spots))
      result = updated
    }
    return result
  }
}

/** Local account state on the phone. */
sealed interface AccountState {
  data object SignedOut : AccountState

  data class SignedIn(val account: AccountProfile?) : AccountState
}

/**
 * Persisted Android account session over private SharedPreferences ([prefs]): stores only the session bearer token,
 * the last read account JSON (for offline display), and the last FCM token synced with the server.
 */
class AccountSession(
  private val prefs: KeyValue,
  private val server: AccountServer,
  private val fcmToken: suspend () -> String? = { null },
  private val deviceLabel: () -> String? = { null },
  private val lang: () -> String = { "fr" },
) {
  val token: String?
    get() = prefs.read(KEY_SESSION)?.takeIf { it.isNotEmpty() }

  fun state(): AccountState =
    if (token != null) AccountState.SignedIn(prefs.read(KEY_ACCOUNT)?.let(AccountServer::parseAccount))
    else AccountState.SignedOut

  suspend fun authConfig(): AuthConfig = server.authConfig()

  suspend fun passkeyLoginOptions(): PasskeyChallenge = server.passkeyLoginOptions()

  suspend fun signInWithGoogle(idToken: String, nonce: String): Pair<AccountState.SignedIn, Boolean> {
    val res = server.signInWithGoogle(idToken, nonce, deviceLabel(), lang())
    return saveSignIn(res) to res.created
  }

  suspend fun startEmailCode(email: String): EmailCodeStart = server.startEmailCode(email, lang())

  suspend fun verifyEmailCode(id: String, code: String): Pair<AccountState.SignedIn, Boolean> {
    val res = server.verifyEmailCode(id, code, deviceLabel(), lang())
    return saveSignIn(res) to res.created
  }

  suspend fun signInWithPasskey(id: String, responseJson: String): AccountState.SignedIn {
    val res = server.verifyPasskeyLogin(id, responseJson, deviceLabel())
    return saveSignIn(res)
  }

  suspend fun passkeyRegisterOptions(): PasskeyChallenge? {
    val known = token ?: return null
    return server.passkeyRegisterOptions(known).also { if (it == null) forget() }
  }

  suspend fun finishAddPasskey(id: String, responseJson: String): AccountState {
    val known = token ?: return AccountState.SignedOut
    val updated = server.verifyPasskeyRegister(known, id, responseJson) ?: return forget()
    prefs.write(KEY_ACCOUNT, updated.second)
    return AccountState.SignedIn(updated.first)
  }

  /** Refreshes the account snapshot and syncs the phone's FCM push token if available and changed. */
  suspend fun refresh(): AccountState {
    val known = token ?: return AccountState.SignedOut
    syncPushTokenIfAvailable(known)
    val loaded = server.account(known) ?: return forget()
    prefs.write(KEY_ACCOUNT, loaded.second)
    return AccountState.SignedIn(loaded.first)
  }

  /** Redeems a gift subscription code and updates the cached account snapshot. */
  suspend fun redeemCode(code: String): AccountState {
    val known = token ?: return AccountState.SignedOut
    val updated = server.redeemCode(known, code) ?: return forget()
    prefs.write(KEY_ACCOUNT, updated.second)
    return AccountState.SignedIn(updated.first)
  }

  /** Merges non-GPS local places onto the server and returns the unified account places list; null on 401. */
  suspend fun mergeLocalPlaces(localPlaces: List<FollowedPlace>): PlacesSyncResult? {
    val known = token ?: return null
    val merged = server.mergePlaces(known, localPlaces.map { it.place })
    if (merged == null) {
      forget()
      return null
    }
    return merged
  }

  /** Pushes a newly added non-GPS place to the signed-in account; returns false when plan limit is reached. */
  suspend fun pushAddPlace(place: Place): Boolean? {
    if (place.here) return true
    val known = token ?: return null
    return try {
      val updated = server.addAccountPlace(known, place)
      if (updated == null) {
        forget()
        null
      } else {
        true
      }
    } catch (err: AccountServerException) {
      if (err.code == "full") false else throw err
    }
  }

  /** Removes a non-GPS place from the signed-in account. */
  suspend fun pushRemovePlace(place: Place) {
    if (place.here) return
    val known = token ?: return
    val updated = server.removeAccountPlace(known, place.lat, place.lon)
    if (updated == null) forget()
  }

  /** Transfers anonymous device routes onto the signed-in account (`POST /account/app/routes` `{ mergeDeviceSecret }`); null on 401. */
  suspend fun mergeDeviceRoutes(deviceSecret: String): List<SavedRoute>? {
    val known = token ?: return null
    val merged = server.mergeDeviceRoutes(known, deviceSecret)
    if (merged == null) {
      forget()
      return null
    }
    return merged
  }

  /** Sends a test push notification; returns null when the session was revoked remotely (401). */
  suspend fun testPush(): Int? {
    val known = token ?: return null
    val currentFcm = syncPushTokenIfAvailable(known)
    return server.testPush(known, currentFcm).also { if (it == null) forget() }
  }

  /** Signs out on the server first, removing the phone's FCM push registration when known. */
  suspend fun signOut(): AccountState {
    val known = token
    val savedFcm = prefs.read(KEY_FCM)?.takeIf { it.isNotEmpty() }
    if (known != null) server.signOut(known, savedFcm)
    return forget()
  }

  private suspend fun saveSignIn(res: SignInResult): AccountState.SignedIn {
    clearLegacyKeys()
    prefs.write(KEY_SESSION, res.token)
    prefs.write(KEY_ACCOUNT, res.rawAccountJson)
    prefs.write(KEY_FCM, "")
    runCatching { syncPushTokenIfAvailable(res.token) }
    return AccountState.SignedIn(res.account)
  }

  private suspend fun syncPushTokenIfAvailable(sessionToken: String): String? {
    val current = runCatching { fcmToken() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
    if (current != prefs.read(KEY_FCM)) {
      val ok = server.setPushToken(sessionToken, current)
      if (!ok) return null
      prefs.write(KEY_FCM, current)
    }
    return current
  }

  private fun clearLegacyKeys() {
    prefs.write("account_secret", "")
    prefs.write("account_code", "")
    prefs.write("account_wait", "")
    prefs.write("account_expires", "")
  }

  private fun forget(): AccountState {
    clearLegacyKeys()
    prefs.write(KEY_SESSION, "")
    prefs.write(KEY_ACCOUNT, "")
    prefs.write(KEY_FCM, "")
    return AccountState.SignedOut
  }

  companion object {
    const val KEY_SESSION = "account_session"
    const val KEY_ACCOUNT = "account_last"
    const val KEY_FCM = "account_token"
  }
}
