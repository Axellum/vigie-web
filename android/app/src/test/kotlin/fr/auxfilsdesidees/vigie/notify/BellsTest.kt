package fr.auxfilsdesidees.vigie.notify

import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.RainAlert
import kotlin.math.roundToLong
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The bells and the rain alerts of the places: what the server is told, when, and the place a notification names. */
class BellsTest {
  private val lorient = FollowedPlace(Place("Lorient", 47.7486, -3.3704, "Bretagne"), emptyList())
  private val port = FollowedPlace(Place("Lorient, le port", 47.7451, -3.3652), emptyList())
  private val corte = FollowedPlace(Place("Corte", 42.3061, 9.1503), emptyList())
  private val here = FollowedPlace(Place("Vannes", 47.6559, -2.7603, here = true), emptyList())

  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  /**
   * The site's server for one phone: it keeps the last secret it gave, the last places and rules it was sent. [old]: a
   * server from before the rain alerts (400 to a place without a bell, 404 to `/account/app/alerts`).
   */
  private class Site {
    val calls = mutableListOf<String>()
    var secret: String? = null
    var body: String? = null
    var rules: String? = null
    var full = false
    var old = false
    private var made = 0

    suspend fun send(method: String, url: String, secret: String?, body: String?): Answer {
      val path = url.removePrefix(SITE)
      calls += "$method $path"
      val noBell = body?.contains("\"NONE\"") == true
      return when {
        method == "POST" && path == "/account/app/device" -> {
          if (full) return Answer(503, """{"message":"full"}""")
          if (old && noBell) return Answer(400, """{"message":"Bad request (places)"}""")
          made++
          this.secret = "secret-$made"
          this.body = body
          Answer(201, """{"secret":"secret-$made"}""")
        }
        path == "/account/app/alerts" && old -> Answer(404, "")
        secret == null || secret != this.secret -> Answer(401, """{"message":"Unknown device"}""")
        path == "/account/app/alerts" -> {
          if (method == "PUT") rules = body
          Answer(200, listing(rules))
        }
        method == "PUT" && old && noBell -> Answer(400, """{"message":"Bad request (places)"}""")
        method == "PUT" -> {
          this.body = body
          Answer(200, """{"ok":true}""")
        }
        method == "DELETE" -> {
          this.secret = null
          Answer(200, """{"ok":true}""")
        }
        method == "POST" && path == "/account/app/device/test" -> Answer(200, """{"sent":1,"failed":0}""")
        else -> Answer(404, "")
      }
    }

    /** The answer of `/account/app/alerts`: the rules as the server keeps them (two decimals), each waiting. */
    private fun listing(rules: String?): String {
      val list = (rules?.let { Json.parseToJsonElement(it) as JsonObject }?.get("rules") as? JsonArray).orEmpty()
      return buildJsonObject {
          put(
            "rules",
            buildJsonArray {
              list.forEach { r ->
                r as JsonObject
                add(
                  buildJsonObject {
                    put("kind", r["kind"]!!.jsonPrimitive.content)
                    put(
                      "place",
                      buildJsonObject {
                        put("name", "?")
                        put("lat", round2(r["lat"]!!.jsonPrimitive.double))
                        put("lon", round2(r["lon"]!!.jsonPrimitive.double))
                      },
                    )
                    put("leadMinutes", r["leadMinutes"]!!.jsonPrimitive.int)
                    put("state", "waiting")
                  }
                )
              }
            },
          )
          put("history", JsonArray(emptyList()))
        }
        .toString()
    }

    private fun round2(v: Double) = (v * 100).roundToLong() / 100.0
  }

  private fun sync(prefs: KeyValue, site: Site, tokens: MutableList<String> = mutableListOf()) =
    BellSync(prefs, BellServer("$SITE/", site::send)) { "token-1".also { tokens += it } }

  @Test
  fun `the server is told the places with a bell, their level and a circle of 10 km`() {
    val long = FollowedPlace(Place("L".repeat(80), 42.3, 9.15), emptyList())
    val c = Choices(listOf(lorient, corte, long), 0).bell(1, Bell.RED).bell(2, Bell.YELLOW)
    val body = Json.parseToJsonElement(Bells.body("token-1", "Europe/Paris", c.sent)) as JsonObject
    assertEquals("token-1", body["token"]!!.jsonPrimitive.content)
    assertEquals("fr", body["lang"]!!.jsonPrimitive.content)
    assertEquals("Europe/Paris", body["timeZone"]!!.jsonPrimitive.content)
    val places = body["places"] as JsonArray
    assertEquals(2, places.size)
    val first = places[0] as JsonObject
    assertEquals("Corte", first["name"]!!.jsonPrimitive.content)
    assertEquals("42.3061", first["lat"]!!.jsonPrimitive.content)
    assertEquals("10", first["radiusKm"]!!.jsonPrimitive.content)
    assertEquals("RED", first["minLevel"]!!.jsonPrimitive.content)
    assertEquals(60, (places[1] as JsonObject)["name"]!!.jsonPrimitive.content.length)
  }

  @Test
  fun `a notification's point names the place with a bell there first`() {
    val c = Choices(listOf(port, lorient, corte), 0).bell(1, Bell.ORANGE)
    assertSame(lorient.place, Bells.placeOf(c, "47.75,-3.37")!!.place)
    assertSame(port.place, Bells.placeOf(c.bell(1, null), "47.75,-3.37")!!.place)
    assertSame(corte.place, Bells.placeOf(c, "42.31, 9.15")!!.place)
    assertNull(Bells.placeOf(c, "48.85,2.35"))
    assertNull(Bells.placeOf(c, "47.75"))
    assertNull(Bells.placeOf(c, "nord,ouest"))
    assertNull(Bells.placeOf(c, null))
  }

  @Test
  fun `no bell asks nothing, a first bell registers, a change updates`() = runTest {
    val prefs = Memory()
    val site = Site()
    val tokens = mutableListOf<String>()
    val none = Choices(listOf(lorient, corte), 0)
    assertEquals(BellState.Off, sync(prefs, site, tokens).sync(none, "Europe/Paris"))
    assertTrue(site.calls.isEmpty())
    assertTrue(tokens.isEmpty())

    val one = none.bell(1, Bell.ORANGE)
    assertEquals(BellState.On(1), sync(prefs, site, tokens).sync(one, "Europe/Paris"))
    assertEquals(listOf("POST /account/app/device"), site.calls)
    assertEquals("secret-1", prefs.map[BellSync.KEY_SECRET])

    val two = one.bell(0, Bell.RED)
    assertEquals(BellState.On(2), sync(prefs, site).sync(two, "Europe/Paris"))
    assertEquals("PUT /account/app/device", site.calls.last())
    assertEquals(2, ((Json.parseToJsonElement(site.body!!) as JsonObject)["places"] as JsonArray).size)
  }

  @Test
  fun `a phone the server forgot registers again, and no bell left forgets it`() = runTest {
    val prefs = Memory()
    val site = Site()
    val c = Choices(listOf(lorient), 0).bell(0, Bell.YELLOW)
    sync(prefs, site).sync(c, null)
    site.secret = null // forgotten after 60 days without news
    assertEquals(BellState.On(1), sync(prefs, site).sync(c, null))
    assertEquals(listOf("POST /account/app/device", "PUT /account/app/device", "POST /account/app/device"), site.calls)
    assertEquals("secret-2", prefs.map[BellSync.KEY_SECRET])

    assertEquals(BellState.Off, sync(prefs, site).sync(c.bell(0, null), null))
    assertEquals("DELETE /account/app/device", site.calls.last())
    assertNull(sync(prefs, site).secret)
    assertNull(site.secret)
  }

  @Test
  fun `a test goes to the phone the server knows, none without a secret`() = runTest {
    val prefs = Memory()
    val site = Site()
    assertNull(sync(prefs, site).test())
    assertTrue(site.calls.isEmpty())
    sync(prefs, site).sync(Choices(listOf(corte), 0).bell(0, Bell.RED), null)
    assertEquals(1, sync(prefs, site).test())
    assertEquals("POST /account/app/device/test", site.calls.last())
    site.secret = null
    assertNull(sync(prefs, site).test())
  }

  @Test
  fun `a full server keeps no secret and says why`() = runTest {
    val prefs = Memory()
    val site = Site().apply { full = true }
    try {
      sync(prefs, site).sync(Choices(listOf(corte), 0).bell(0, Bell.ORANGE), null)
      fail("A full server must not register the phone")
    } catch (err: ApiException) {
      assertEquals(503, err.status)
    }
    assertNull(sync(prefs, site).secret)
  }

  @Test
  fun `a place with a rain alert and no bell goes without official warnings, its rule after, and « Ici » takes none`() {
    val c = Choices(listOf(lorient, corte, here), 0).rain(0, RainAlert(10)).bell(1, Bell.RED)
    assertSame(c, c.rain(2, RainAlert()))
    assertEquals(listOf(lorient.place, corte.place), c.sent.map { it.place })
    val places = (Json.parseToJsonElement(Bells.body("token-1", null, c.sent)) as JsonObject)["places"] as JsonArray
    assertEquals(listOf("NONE", "RED"), places.map { (it as JsonObject)["minLevel"]!!.jsonPrimitive.content })
    val rules = (Json.parseToJsonElement(Bells.rules(c)) as JsonObject)["rules"] as JsonArray
    assertEquals(1, rules.size)
    val rule = rules[0] as JsonObject
    assertEquals("rain_soon", rule["kind"]!!.jsonPrimitive.content)
    assertEquals("47.7486", rule["lat"]!!.jsonPrimitive.content)
    assertEquals(10, rule["leadMinutes"]!!.jsonPrimitive.int)
    // Switched off: kept in the list, no longer told; a lead time the server does not take becomes the default.
    val off = c.rain(0, RainAlert(10, on = false))
    assertEquals(listOf(lorient.place), off.alerted.map { it.place })
    assertEquals(listOf(corte.place), off.sent.map { it.place })
    assertEquals(15, c.rain(0, RainAlert(7)).places[0].rain!!.leadMinutes)
  }

  @Test
  fun `the rain alerts go after the places, and the server's rules come back with their state`() = runTest {
    val prefs = Memory()
    val site = Site()
    val c = Choices(listOf(lorient, corte), 0).rain(0, RainAlert(20))
    val state = sync(prefs, site).sync(c, "Europe/Paris") as BellState.On
    assertEquals(listOf("POST /account/app/device", "PUT /account/app/alerts"), site.calls)
    assertEquals(0, state.count)
    val list = (state.rain as RainSync.Told).list
    assertEquals("waiting", Bells.ruleOf(list, c.places[0])!!.state)
    assertEquals(20, Bells.ruleOf(list, c.places[0])!!.leadMinutes)
    assertNull(Bells.ruleOf(list, c.places[1]))
    assertEquals(list, sync(prefs, site).alerts())
    assertEquals("GET /account/app/alerts", site.calls.last())

    // A bell on the other place, the rain alert switched off: the rules are emptied once, then no longer asked.
    val belled = c.bell(1, Bell.ORANGE).rain(0, RainAlert(20, on = false))
    assertEquals(BellState.On(1, RainSync.None), sync(prefs, site).sync(belled, null))
    assertEquals(listOf("PUT /account/app/device", "PUT /account/app/alerts"), site.calls.takeLast(2))
    assertEquals(0, ((Json.parseToJsonElement(site.rules!!) as JsonObject)["rules"] as JsonArray).size)
    sync(prefs, site).sync(belled, null)
    assertEquals("PUT /account/app/device", site.calls.last())

    // Nothing left: the server forgets the phone.
    assertEquals(BellState.Off, sync(prefs, site).sync(belled.bell(1, null), null))
    assertEquals("DELETE /account/app/device", site.calls.last())
  }

  @Test
  fun `a server from before the rain alerts keeps the bells and says the rain is not there yet`() = runTest {
    val prefs = Memory()
    val site = Site().apply { old = true }
    // A bell alone: the alerts are never asked, so the bells work as before.
    val bell = Choices(listOf(lorient, corte), 0).bell(1, Bell.ORANGE)
    assertEquals(BellState.On(1), sync(prefs, site).sync(bell, null))
    assertEquals(listOf("POST /account/app/device"), site.calls)

    // A rain alert on a place without a bell: refused, the bell goes without it.
    val both = bell.rain(0, RainAlert())
    assertEquals(BellState.On(1, RainSync.Failed(BellSync.NOT_YET, later = false)), sync(prefs, site).sync(both, null))
    assertEquals(listOf("PUT /account/app/device", "PUT /account/app/device"), site.calls.takeLast(2))
    assertEquals(1, ((Json.parseToJsonElement(site.body!!) as JsonObject)["places"] as JsonArray).size)

    // A rain alert on the belled place: the place goes, the rule is not taken (404).
    val sameRain = bell.rain(1, RainAlert())
    assertEquals(BellState.On(1, RainSync.Failed(BellSync.NOT_YET, later = false)), sync(prefs, site).sync(sameRain, null))
    assertEquals("PUT /account/app/alerts", site.calls.last())

    // The rain alone: nothing registered.
    val prefs2 = Memory()
    val site2 = Site().apply { old = true }
    val rainOnly = Choices(listOf(lorient), 0).rain(0, RainAlert())
    assertEquals(BellState.On(0, RainSync.Failed(BellSync.NOT_YET, later = false)), sync(prefs2, site2).sync(rainOnly, null))
    assertNull(sync(prefs2, site2).secret)
  }

  @Test
  fun `a rain notification names the place with a rain alert there first`() {
    val c = Choices(listOf(port, lorient), 0).rain(1, RainAlert())
    assertSame(lorient.place, Bells.rainPlaceOf(c, "47.75,-3.37")!!.place)
    assertSame(port.place, Bells.rainPlaceOf(c.rain(1, null), "47.75,-3.37")!!.place)
    assertNull(Bells.rainPlaceOf(c, "48.85,2.35"))
  }

  @Test
  fun `the server's listing reads, and a part that does not read is dropped`() {
    val list =
      Bells.alerts(
        """{"rules":[{"kind":"rain_soon","place":{"name":"Lorient","lat":47.75,"lon":-3.37},"leadMinutes":15,"state":"paused",""" +
          """"checkedUtc":1796026500,"readUtc":1796025300,"lastSentUtc":null},{"kind":"rain_soon"}],""" +
          """"history":[{"kind":"rain_soon","place":"Lorient","eventUtc":1796027100,"toldUtc":1796026500,"outcome":"quiet",""" +
          """"source":"meteofrance_piaf","readUtc":1796026200}]}"""
      )!!
    assertEquals(1, list.rules.size)
    assertEquals(1796025300L, list.rules[0].readUtc)
    assertNull(list.rules[0].lastSentUtc)
    assertEquals("quiet", list.history.single().outcome)
    assertNull(Bells.alerts("not json"))
  }

  private companion object {
    const val SITE = "https://vigie.example"
  }
}
