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

  private fun followed(name: String, lat: Double, lon: Double, here: Boolean = false) =
    FollowedPlace(Place(name, lat, lon, here = here), emptyList())

  private fun remote(id: String, name: String, lat: Double, lon: Double, kind: String = "place") =
    AccountPlace(id, name, kind, lat, lon, 25, null)

  @Test
  fun `a first sync adds each side to the other, without « Ici » or twins`() {
    val plan =
      PlacesSync.plan(
        listOf(followed("Brest", 48.39, -4.49, here = true), followed("Paris", 48.8566, 2.3522), followed("Rennes", 48.1173, -1.6778)),
        listOf(remote("p1", "Paris Centre", 48.857, 2.352), remote("p3", "Lyon", 45.764, 4.8357)),
        emptyList(),
      )
    assertEquals(listOf("Rennes"), plan.addRemote.map { it.place.name })
    assertEquals(listOf("Lyon"), plan.changes.add.map { it.name })
    assertTrue(plan.changes.remove.isEmpty() && plan.changes.rename.isEmpty())
    assertEquals(listOf("p1", "p3"), plan.base.map { it.id })
  }

  @Test
  fun `a removal and a new name travel both ways instead of coming back`() {
    val a = followed("A", 48.0, -4.0)
    val b = followed("B", 47.0, -3.0)
    val c = followed("C", 46.0, -1.0)
    val d = followed("D", 45.0, 0.0)
    val base = listOf(a, b, c, d).mapIndexed { i, f -> SyncedPlace("p$i", f.place.pointKey, f.place.name, f.place.name) }
    // On the phone: A removed, B renamed. In the account: C removed, D renamed.
    val plan =
      PlacesSync.plan(
        listOf(followed("B phone", 47.0, -3.0), c, d),
        listOf(remote("p0", "A", 48.0, -4.0), remote("p1", "B", 47.0, -3.0), remote("p3", "D site", 45.0, 0.0)),
        base,
        removed = setOf(a.place.pointKey),
      )
    assertEquals(listOf("p0"), plan.removeRemote.map { it.id })
    assertEquals(listOf("B phone"), plan.renameRemote.map { it.localName })
    assertEquals(setOf(c.place.pointKey), plan.changes.remove)
    assertEquals(mapOf(d.place.pointKey to "D site"), plan.changes.rename)
    assertTrue(plan.addRemote.isEmpty() && plan.changes.add.isEmpty())
  }

  @Test
  fun `the account's home removed on the phone stays on the account and does not come back`() {
    val house = followed("Maison", 45.76, 4.84)
    val other = followed("Autre", 48.0, 2.0)
    val account = listOf(remote("h", "Maison", 45.76, 4.84, "home"), remote("o", "Autre", 48.0, 2.0))
    val base = listOf(SyncedPlace("h", house.place.pointKey, "Maison", "Maison"), SyncedPlace("o", other.place.pointKey, "Autre", "Autre"))
    val plan = PlacesSync.plan(listOf(other), account, base, removed = setOf(house.place.pointKey))
    assertTrue(plan.removeRemote.isEmpty() && plan.changes.add.isEmpty())
    val again = PlacesSync.plan(listOf(other), account, plan.base)
    assertTrue(again.removeRemote.isEmpty() && again.changes.add.isEmpty() && again.addRemote.isEmpty())
  }

  @Test
  fun `a place missing without having been removed comes back, and nothing leaves the account`() {
    val base = listOf(SyncedPlace("a", "48.0000,2.0000", "A", "A"), SyncedPlace("b", "47.0000,2.0000", "B", "B"))
    val account = listOf(remote("a", "A", 48.0, 2.0), remote("b", "B", 47.0, 2.0))
    for (local in listOf(emptyList(), listOf(followed("Ici", 45.0, 1.0, here = true)))) {
      val plan = PlacesSync.plan(local, account, base)
      assertTrue(plan.removeRemote.isEmpty())
      assertEquals(listOf("A", "B"), plan.changes.add.map { it.name })
    }
  }

  @Test
  fun `a place kept at a shared point is not lost when its neighbour leaves the account`() {
    val town = followed("Ville", 45.76, 4.84)
    val base =
      listOf(
        SyncedPlace("v", town.place.pointKey, "Ville", "Ville", lat = 45.76, lon = 4.84),
        SyncedPlace("p", town.place.pointKey, "Plage", "Plage", hidden = true, lat = 45.76, lon = 4.84),
      )
    val plan = PlacesSync.plan(listOf(town), listOf(remote("p", "Plage", 45.76, 4.84)), base)
    assertTrue(plan.changes.remove.isEmpty() && plan.removeRemote.isEmpty() && plan.addRemote.isEmpty())
    assertEquals(listOf("p"), plan.base.filterNot { it.hidden }.map { it.id })
  }

  @Test
  fun `two places that swapped their points both move, and a taken point never renames or re-adds`() {
    val x = followed("X", 48.0, 2.0)
    val y = followed("Y", 47.0, 2.0)
    val base =
      listOf(SyncedPlace("x", x.place.pointKey, "X", "X", lat = 48.0, lon = 2.0), SyncedPlace("y", y.place.pointKey, "Y", "Y", lat = 47.0, lon = 2.0))
    val swapped = PlacesSync.plan(listOf(x, y), listOf(remote("x", "X", 47.0, 2.0), remote("y", "Y", 48.0, 2.0)), base)
    assertEquals(setOf(x.place.pointKey, y.place.pointKey), swapped.changes.move.keys)
    assertTrue(swapped.removeRemote.isEmpty() && swapped.renameRemote.isEmpty() && swapped.addRemote.isEmpty())

    val onto = PlacesSync.plan(listOf(x, y), listOf(remote("x", "X", 47.0, 2.0), remote("y", "Y", 47.0, 2.0)), base)
    assertEquals(setOf(x.place.pointKey), onto.changes.remove)
    assertTrue(onto.removeRemote.isEmpty() && onto.renameRemote.isEmpty() && onto.addRemote.isEmpty())
  }

  @Test
  fun `two places of the account at one point stay both, however often it syncs`() {
    val account = listOf(remote("a", "Maison", 45.76, 4.84, "home"), remote("b", "Bureau", 45.76, 4.84))
    val ici = followed("Ici", 48.0, 2.0, here = true)
    val first = PlacesSync.plan(listOf(ici), account, emptyList())
    val shown = first.changes.add.map { followed(it.name, it.lat, it.lon) }
    assertEquals(1, shown.size)
    val second = PlacesSync.plan(listOf(ici) + shown, account, first.base)
    assertTrue(second.removeRemote.isEmpty() && second.changes.isEmpty)
  }

  @Test
  fun `a place moved on the site moves on the phone`() {
    val lyon = followed("Lyon", 45.76, 4.84)
    val base = listOf(SyncedPlace("a", lyon.place.pointKey, "Lyon", "Lyon", lat = 45.76, lon = 4.84))
    val plan = PlacesSync.plan(listOf(lyon), listOf(remote("a", "Nice", 43.71, 7.26)), base)
    assertEquals(setOf(lyon.place.pointKey), plan.changes.move.keys)
    val again = PlacesSync.plan(listOf(followed("Nice", 43.71, 7.26)), listOf(remote("a", "Nice", 43.71, 7.26)), plan.base)
    assertTrue(again.removeRemote.isEmpty() && again.changes.isEmpty && again.addRemote.isEmpty())
  }

  @Test
  fun `the last place removed on the site does not come back beside a new one`() {
    val a = followed("A", 48.0, 2.0)
    val plan = PlacesSync.plan(listOf(a), listOf(remote("b", "B", 47.0, 2.0)), listOf(SyncedPlace("a", a.place.pointKey, "A", "A")))
    assertEquals(setOf(a.place.pointKey), plan.changes.remove)
    assertEquals(listOf("B"), plan.changes.add.map { it.name })
  }

  @Test
  fun `« Ici » at the point a place moves to is not in its way`() {
    val house = followed("Maison", 45.76, 4.84)
    val base = listOf(SyncedPlace("h", house.place.pointKey, "Maison", "Maison", lat = 45.76, lon = 4.84))
    val plan = PlacesSync.plan(listOf(followed("Ici", 45.77, 4.85, here = true), house), listOf(remote("h", "Maison", 45.77, 4.85, "home")), base)
    assertEquals(setOf(house.place.pointKey), plan.changes.move.keys)
    assertTrue(plan.changes.remove.isEmpty())
  }

  @Test
  fun `a sync sends removals by id, keeps what failed for later and remembers the rest`() = runTest {
    val prefs = MemoryPrefs()
    val requests = mutableListOf<Triple<String, String, String?>>()
    var places = """[{"id":"p1","name":"Rennes","kind":"place","lat":48.1173,"lon":-1.6778},{"id":"p2","name":"Nice","kind":"place","lat":43.71,"lon":7.262}]"""
    var offline = false
    val server =
      AccountServer("https://vigie.example.test") { method, url, _, body ->
        requests += Triple(method, url, body)
        when {
          method == "POST" && url.endsWith("/auth/google") ->
            Answer(200, """{"token":"tok-places","created":false,"account":$sampleFreeAccount}""")
          method == "PUT" -> Answer(200, """{"ok":true}""")
          method == "GET" && url.endsWith("/account") -> Answer(200, sampleFreeAccount.dropLast(1) + ",\"places\":$places}")
          method == "DELETE" && url.endsWith("/places") -> if (offline) Answer(503, "{}") else Answer(200, """{"places":[]}""")
          method == "POST" && url.endsWith("/places") -> Answer(400, """{"error":"full"}""")
          else -> Answer(404, "{}")
        }
      }
    val session = AccountSession(prefs, server)
    session.signInWithGoogle("id-tok", "nonce")

    var local = listOf(followed("Ici", 48.39, -4.49, here = true), followed("Rennes", 48.1173, -1.6778))
    val applied = mutableListOf<PlaceChanges>()
    session.syncPlaces({ local }) { changes, _ -> applied += changes }
    assertEquals(listOf("Nice"), applied.single().add.map { it.name })

    local = local + followed("Nice", 43.71, 7.262)
    session.syncPlaces({ local }) { changes, _ -> applied += changes }
    // Nice removed on the phone while the server is down: asked again next time, and not brought back.
    local = local.dropLast(1)
    session.noteRemoved(Place("Nice", 43.71, 7.262).pointKey)
    offline = true
    session.syncPlaces({ local }) { changes, _ -> applied += changes }
    offline = false
    requests.clear()
    session.syncPlaces({ local }) { changes, _ -> applied += changes }
    assertTrue(requests.any { it.first == "DELETE" && it.third?.contains("\"p2\"") == true })
    assertEquals(1, applied.size)

    // The account is full: counted, and tried again later.
    places = """[{"id":"p1","name":"Rennes","kind":"place","lat":48.1173,"lon":-1.6778}]"""
    local = local + followed("Bordeaux", 44.8378, -0.5792)
    assertEquals(1, session.syncPlaces({ local }) { changes, _ -> applied += changes }?.skippedFull)
  }

  /** The site, where [during] happens on the phone while the request [on] is on its way. */
  private fun interrupted(on: String, answer: Answer, account: Answer = answer, during: suspend () -> Unit) =
    AccountServer("https://vigie.example.test") { method, url, _, body ->
      val asked = "$method ${url.substringAfter("/account/app")}"
      if (asked == on) during()
      when {
        asked == on -> answer
        asked == "GET /account" -> account
        asked == "POST /auth/google" -> signedInAs(body)
        else -> Answer(200, """{"ok":true}""")
      }
    }

  /** Signs in the account « second » when the identity token of the request says so, « first » otherwise. */
  private fun signedInAs(body: String?): Answer {
    val who = if (body.orEmpty().contains("second")) "second" else "first"
    return Answer(200, """{"token":"tok-$who","created":false,"account":${sampleFreeAccount.replace("Axel", who)}}""")
  }

  @Test
  fun `an answer that arrives after the sign-out is not kept`() = runTest {
    val withPlaces =
      Answer(200, sampleFreeAccount.dropLast(1) + ""","places":[{"id":"p1","name":"Rennes","kind":"place","lat":48.1173,"lon":-1.6778}]}""")
    val applied = mutableListOf<PlaceChanges>()
    lateinit var session: AccountSession

    var prefs = MemoryPrefs()
    session = AccountSession(prefs, interrupted("GET /account", withPlaces) { session.signOut() })
    session.signInWithGoogle("first", "nonce")
    assertEquals(AccountState.SignedOut, session.refresh())
    assertEquals("", prefs.read(AccountSession.KEY_ACCOUNT))
    session.signInWithGoogle("first", "nonce")
    assertNull(session.syncPlaces({ emptyList() }) { changes, _ -> applied += changes })
    assertEquals("", prefs.read(AccountSession.KEY_ACCOUNT))

    // Later in the same sync: the account's places do not come to the phone.
    prefs = MemoryPrefs()
    session = AccountSession(prefs, interrupted("POST /places", Answer(401, "{}"), withPlaces) { session.signOut() })
    session.signInWithGoogle("first", "nonce")
    session.syncPlaces({ listOf(followed("Nice", 43.71, 7.262)) }) { changes, _ -> applied += changes }
    assertTrue(applied.isEmpty())
    assertEquals("", prefs.read(AccountSession.KEY_PLACES))

    // And while the phone applies them: told so, it can stop, and no agreement is kept.
    session = AccountSession(prefs, interrupted("GET /none", Answer(404, "{}"), withPlaces) {})
    session.signInWithGoogle("first", "nonce")
    val told = mutableListOf<Boolean>()
    session.syncPlaces({ emptyList() }) { _, stillSignedIn ->
      told += stillSignedIn()
      session.signOut()
      told += stillSignedIn()
    }
    assertEquals(listOf(true, false), told)
    assertEquals("", prefs.read(AccountSession.KEY_PLACES))
  }

  @Test
  fun `a late answer to the former session changes nothing in the new account`() = runTest {
    lateinit var session: AccountSession
    val next: suspend () -> Unit = {
      session.signOut()
      session.signInWithGoogle("second", "nonce")
    }
    session = AccountSession(MemoryPrefs(), interrupted("GET /account", Answer(401, "{}"), during = next))
    session.signInWithGoogle("first", "nonce")
    assertEquals("second", (session.refresh() as AccountState.SignedIn).account?.name)
    assertEquals("tok-second", session.token)
    session.signInWithGoogle("first", "nonce")
    assertNull(session.syncPlaces({ emptyList() }) { _, _ -> })
    assertEquals("tok-second", session.token)

    // The routes of the former account are not handed over either, and its refusal closes nothing.
    for (answer in listOf(Answer(200, """{"routes":[]}"""), Answer(401, "{}"))) {
      session = AccountSession(MemoryPrefs(), interrupted("POST /routes", answer, during = next))
      session.signInWithGoogle("first", "nonce")
      assertNull(session.mergeDeviceRoutes("device-secret"))
      assertEquals("tok-second", session.token)
    }

    val former = Answer(200, """{"account":$sampleMemberAccount}""")
    session = AccountSession(MemoryPrefs(), interrupted("POST /account/code", former, during = next))
    session.signInWithGoogle("first", "nonce")
    assertEquals("second", (session.redeemCode("ABCD-EFGH-JKLM") as AccountState.SignedIn).account?.name)
    assertEquals("second", (session.state() as AccountState.SignedIn).account?.name)
  }

  @Test
  fun `a notification token taken by the former session is registered again for the new one`() = runTest {
    val prefs = MemoryPrefs()
    val registered = mutableListOf<String?>()
    var fcm = "fcm-1"
    var down = false
    lateinit var session: AccountSession
    val server =
      AccountServer("https://vigie.example.test") { method, url, secret, body ->
        when {
          method == "POST" && url.endsWith("/auth/google") -> signedInAs(body)
          method == "PUT" -> {
            registered += secret
            if (secret == "tok-first" && fcm == "fcm-2") {
              // The person changes account meanwhile, and the new session does not get through.
              down = true
              session.signOut()
              session.signInWithGoogle("second", "nonce")
              down = false
              Answer(200, """{"ok":true}""")
            } else if (down) Answer(503, "{}") else Answer(200, """{"ok":true}""")
          }
          method == "GET" -> Answer(200, sampleFreeAccount)
          else -> Answer(200, """{"ok":true}""")
        }
      }
    session = AccountSession(prefs, server, fcmToken = { fcm })
    session.signInWithGoogle("first", "nonce")
    fcm = "fcm-2"
    session.refresh()
    assertEquals("", prefs.read(AccountSession.KEY_FCM))
    session.refresh()
    assertEquals(listOf<String?>("tok-first", "tok-first", "tok-second", "tok-second"), registered)
    assertEquals("fcm-2", prefs.read(AccountSession.KEY_FCM))
  }
}
