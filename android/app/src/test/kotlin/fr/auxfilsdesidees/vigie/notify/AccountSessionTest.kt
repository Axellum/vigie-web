package fr.auxfilsdesidees.vigie.notify

import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSessionTest {
  private class MemoryPrefs : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private val sampleFreeAccount =
    """{"name":"Axel","email":"axel@example.test","quietHours":false,"zones":[{"name":"Bretagne","minLevel":"ORANGE"}],"subscription":{"plan":"free","enforced":false,"status":null,"source":null,"until":null,"daysLeft":null,"autoRenew":false,"cancelAtPeriodEnd":false,"limits":{"places":1,"beaches":2,"ski_areas":2}},"passkeysCount":0}"""

  private val sampleMemberAccount =
    """{"name":"Axel","email":"axel@example.test","quietHours":true,"zones":[{"name":"Bretagne","minLevel":"ORANGE"}],"subscription":{"plan":"member","enforced":false,"status":"active","source":"code","until":1800000000,"daysLeft":30,"autoRenew":false,"cancelAtPeriodEnd":false,"limits":{}},"passkeysCount":1}"""

  @Test
  fun googleSignInSavesSessionSyncsFcmAndRedeemsGiftCode() = runTest {
    val prefs = MemoryPrefs()
    val calls = mutableListOf<Triple<String, String, String?>>()
    val server =
      AccountServer("https://vigie.example.test") { method, url, secret, _ ->
        calls += Triple(method, url, secret)
        when {
          method == "POST" && url.endsWith("/auth/google") ->
            Answer(200, """{"token":"tok-123","created":true,"account":$sampleFreeAccount}""")
          method == "PUT" && url.endsWith("/account") -> Answer(200, """{"ok":true}""")
          method == "POST" && url.endsWith("/account/code") -> Answer(200, """{"account":$sampleMemberAccount}""")
          method == "DELETE" && url.endsWith("/account") -> Answer(200, """{"ok":true}""")
          else -> Answer(404, """{"error":"not_found"}""")
        }
      }

    val session =
      AccountSession(
        prefs = prefs,
        server = server,
        fcmToken = { "fcm-token-1" },
        deviceLabel = { "Pixel 6 Pro" },
        lang = { "fr" },
      )
    assertEquals(AccountState.SignedOut, session.state())

    val (signedIn, created) = session.signInWithGoogle("id-tok", "nonce-1")
    assertTrue(created)
    assertEquals("tok-123", session.token)
    assertEquals("Axel", signedIn.account?.name)
    assertEquals("free", signedIn.account?.subscription?.plan)
    assertEquals(1, signedIn.account?.subscription?.placesLimit)
    // FCM token synced automatically on sign-in.
    assertTrue(calls.any { it.first == "PUT" && it.second.endsWith("/account") && it.third == "tok-123" })

    // Gift code updates cached subscription to Member.
    val afterCode = session.redeemCode("ABCD-EFGH-JKLM") as AccountState.SignedIn
    assertEquals("member", afterCode.account?.subscription?.plan)
    assertEquals(30, afterCode.account?.subscription?.daysLeft)
    assertNull(afterCode.account?.subscription?.placesLimit)

    // Sign out clears local session and notifies server.
    assertEquals(AccountState.SignedOut, session.signOut())
    assertNull(session.token)
    assertTrue(calls.any { it.first == "DELETE" && it.second.endsWith("/account") && it.third == "tok-123" })
  }

  @Test
  fun emailCodeSignInAndRemoteRevocationClearsSession() = runTest {
    val prefs = MemoryPrefs()
    var revoked = false
    val server =
      AccountServer("https://vigie.example.test") { method, url, _, _ ->
        when {
          method == "POST" && url.endsWith("/auth/email/start") ->
            Answer(200, """{"id":"code-id-1","email":"axel@example.test"}""")
          method == "POST" && url.endsWith("/auth/email/verify") ->
            Answer(200, """{"token":"tok-email","created":false,"account":$sampleFreeAccount}""")
          method == "GET" && url.endsWith("/account") ->
            if (revoked) Answer(401, """{"error":"revoked"}""") else Answer(200, sampleFreeAccount)
          else -> Answer(404, "{}")
        }
      }

    val session = AccountSession(prefs, server)
    val start = session.startEmailCode("axel@example.test")
    assertEquals("code-id-1", start.id)

    val (signedIn, created) = session.verifyEmailCode(start.id, "123456")
    assertFalse(created)
    assertEquals("Axel", signedIn.account?.name)

    // Refresh while active succeeds; once revoked remotely (401), local session is cleared.
    assertTrue(session.refresh() is AccountState.SignedIn)
    revoked = true
    assertEquals(AccountState.SignedOut, session.refresh())
    assertNull(session.token)
  }

  @Test
  fun authConfigParsesServerCapabilities() = runTest {
    val server =
      AccountServer("https://vigie.example.test") { _, _, _, _ ->
        Answer(200, """{"googleClientId":"cid.apps.googleusercontent.com","passkey":true,"email":true,"signup":"open"}""")
      }
    val cfg = server.authConfig()
    assertEquals("cid.apps.googleusercontent.com", cfg.googleClientId)
    assertTrue(cfg.passkey)
    assertTrue(cfg.email)
    assertEquals("open", cfg.signup)
  }

  @Test
  fun mergeIntoChoicesPreservesHereAndAlertsAndSkipsNearbyDuplicates() {
    val here = FollowedPlace(Place("Brest", 48.39, -4.49, here = true), emptyList(), bell = Bell.ORANGE)
    val paris = FollowedPlace(Place("Paris", 48.8566, 2.3522), emptyList(), bell = Bell.YELLOW)
    val local = Choices(listOf(here, paris), current = 0)
    val remote =
      listOf(
        // Within ~500 m of existing Paris: must not duplicate or drop Paris's bell.
        AccountPlace("p1", "Paris Centre", "place", 48.857, 2.352, 25, null),
        // Remote place matching « Ici » coordinates: still added as a saved place because « Ici » follows GPS.
        AccountPlace("p2", "Brest", "place", 48.39, -4.49, 25, null),
        // Brand-new remote place from the website.
        AccountPlace("p3", "Lyon", "place", 45.764, 4.8357, 25, null),
      )

    val merged = AccountPlacesMerger.mergeIntoChoices(local, remote, catalogue = null)
    assertEquals(4, merged.places.size)
    assertTrue(merged.places[0].place.here)
    assertEquals(Bell.ORANGE, merged.places[0].bell)
    assertEquals("Paris", merged.places[1].place.name)
    assertEquals(Bell.YELLOW, merged.places[1].bell)
    assertEquals("Brest", merged.places[2].place.name)
    assertFalse(merged.places[2].place.here)
    assertEquals("Lyon", merged.places[3].place.name)
  }

  @Test
  fun mergeLocalPlacesAndIncrementalPushRespectSessionAndLimits() = runTest {
    val prefs = MemoryPrefs()
    val requests = mutableListOf<Triple<String, String, String?>>()
    var full = false
    val server =
      AccountServer("https://vigie.example.test") { method, url, _, body ->
        requests += Triple(method, url, body)
        when {
          method == "POST" && url.endsWith("/auth/google") ->
            Answer(200, """{"token":"tok-places","created":false,"account":$sampleFreeAccount}""")
          method == "PUT" && url.endsWith("/account") -> Answer(200, """{"ok":true}""")
          method == "POST" && url.endsWith("/places") ->
            if (body?.contains("\"places\"") == true) {
              Answer(
                200,
                """{"added":1,"skippedFull":0,"maxPlaces":20,"enforced":false,"places":[{"id":"p1","name":"Rennes","kind":"place","lat":48.1173,"lon":-1.6778,"radiusKm":25,"profile":null},{"id":"p2","name":"Nice","kind":"place","lat":43.7102,"lon":7.262,"radiusKm":25,"profile":null}]}""",
              )
            } else if (full) {
              Answer(400, """{"error":"full"}""")
            } else {
              Answer(
                201,
                """{"id":"p3","maxPlaces":20,"enforced":false,"places":[{"id":"p3","name":"Bordeaux","kind":"place","lat":44.8378,"lon":-0.5792,"radiusKm":25,"profile":null}]}""",
              )
            }
          method == "DELETE" && url.endsWith("/places") ->
            Answer(200, """{"places":[],"maxPlaces":20,"enforced":false}""")
          else -> Answer(404, "{}")
        }
      }

    val session = AccountSession(prefs, server)
    session.signInWithGoogle("id-tok", "nonce")

    val localPlaces =
      listOf(
        FollowedPlace(Place("Ici", 48.39, -4.49, here = true), emptyList()),
        FollowedPlace(Place("Rennes", 48.1173, -1.6778), emptyList()),
      )
    val merged = session.mergeLocalPlaces(localPlaces)!!
    assertEquals(1, merged.added)
    assertEquals(0, merged.skippedFull)
    assertEquals(listOf("Rennes", "Nice"), merged.places.map { it.name })
    // « Ici » must never be pushed to the account places list.
    val mergeBody = requests.first { it.first == "POST" && it.second.endsWith("/places") }.third.orEmpty()
    assertTrue(mergeBody.contains("Rennes"))
    assertFalse(mergeBody.contains("Ici"))

    // Incremental add: succeeds when under limit, returns false on 400 limit.
    assertEquals(true, session.pushAddPlace(Place("Bordeaux", 44.8378, -0.5792)))
    full = true
    assertEquals(false, session.pushAddPlace(Place("Toulouse", 43.6047, 1.4442)))

    // Incremental remove sends DELETE /places with lat/lon.
    session.pushRemovePlace(Place("Bordeaux", 44.8378, -0.5792))
    assertTrue(requests.any { it.first == "DELETE" && it.second.endsWith("/places") && it.third?.contains("44.8378") == true })
  }
}
