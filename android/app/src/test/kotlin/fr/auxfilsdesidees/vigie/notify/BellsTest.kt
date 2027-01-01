package fr.auxfilsdesidees.vigie.notify

import fr.auxfilsdesidees.vigie.data.AlertTarget
import fr.auxfilsdesidees.vigie.data.AuroraAlert
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GustAlert
import fr.auxfilsdesidees.vigie.data.HailAlert
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.data.SlotAlert
import fr.auxfilsdesidees.vigie.data.SnowAlert
import kotlin.math.roundToLong
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
   * server from before the rain alerts (400 to a place without a bell, 404 to `/account/app/alerts`). [noTargets]: a server
   * from before the slots and the snow (400 to a rule on a spot or an area). [noGusts]: a server from before the gusts and
   * the hail (400 to a rule of either, and to the aurora). [noAurora]: a server from before the aurora (400 to its rule).
   */
  private class Site {
    val calls = mutableListOf<String>()
    var secret: String? = null
    var body: String? = null
    var rules: String? = null
    var full = false
    var old = false
    var noTargets = false
    var noGusts = false
    var noAurora = false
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
          if (method == "PUT" && noTargets && body?.contains("\"target\"") == true) return Answer(400, """{"message":"Bad request (rules)"}""")
          if (method == "PUT" && noGusts && (body?.contains("gusts_soon") == true || body?.contains("hail_soon") == true)) {
            return Answer(400, """{"message":"Bad request (rules)"}""")
          }
          if (method == "PUT" && (noAurora || noGusts) && body?.contains("aurora_visible") == true) {
            return Answer(400, """{"message":"Bad request (rules)"}""")
          }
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
                // A rule on a spot or an area: its point and name are the target's, its lead time the column's default.
                val target = r["target"] as? JsonObject
                add(
                  buildJsonObject {
                    put("kind", r["kind"]!!.jsonPrimitive.content)
                    put(
                      "place",
                      buildJsonObject {
                        put("name", target?.get("name")?.jsonPrimitive?.content ?: "?")
                        put("lat", if (target != null) target["lat"]!!.jsonPrimitive.double else round2(r["lat"]!!.jsonPrimitive.double))
                        put("lon", if (target != null) target["lon"]!!.jsonPrimitive.double else round2(r["lon"]!!.jsonPrimitive.double))
                      },
                    )
                    put("leadMinutes", r["leadMinutes"]?.jsonPrimitive?.int ?: 15)
                    put("state", "waiting")
                    target?.let { put("target", it["id"]!!.jsonPrimitive.content) }
                    r["activity"]?.let { put("activity", it) }
                    r["evening"]?.let { put("evening", it) }
                    r["morning"]?.let { put("morning", it) }
                    r["thresholdCm"]?.let { put("thresholdCm", it) }
                    r["thresholdKmh"]?.let { put("thresholdKmh", it) }
                    r["auroraLevel"]?.let { put("auroraLevel", it) }
                    r["night"]?.let { put("night", it) }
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
    assertEquals("42.31", first["lat"]!!.jsonPrimitive.content)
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
  fun `a secret the server refuses is renewed, with the bells of the phone`() = runTest {
    val prefs = Memory()
    val site = Site()
    val c = Choices(listOf(lorient), 0).bell(0, Bell.YELLOW)
    val phone = sync(prefs, site)
    phone.ensureSecret(null)
    site.secret = null // forgotten: the secret stays on the phone, and is given as if it were good
    assertEquals("secret-1", phone.ensureSecret(null))
    assertEquals("secret-2", phone.renewSecret(c, null))
    assertEquals("secret-2", prefs.map[BellSync.KEY_SECRET])
    assertEquals(1, ((Json.parseToJsonElement(site.body!!) as JsonObject)["places"] as JsonArray).size)
  }

  // -------------------------------------------------------------------------------- « Ici » has moved: said once taken

  private fun at(place: FollowedPlace, name: String, lat: Double, lon: Double) = place.copy(place = place.place.copy(name = name, lat = lat, lon = lon))

  /** The names of the places the server was last told have moved. */
  private fun Site.moved(): List<String> =
    ((Json.parseToJsonElement(body!!) as JsonObject)["places"] as JsonArray)
      .map { it as JsonObject }
      .filter { "moved" in it }
      .onEach { assertEquals("true", it["moved"]!!.jsonPrimitive.content) }
      .map { it["name"]!!.jsonPrimitive.content }

  @Test
  fun `the server is told that « Ici » moved, once, and never of another place`() = runTest {
    val prefs = Memory()
    val site = Site()
    val auray = at(here, "Auray", 47.67, -2.98)
    val c = Choices(listOf(lorient, here), 0).bell(0, Bell.YELLOW).bell(1, Bell.YELLOW)
    sync(prefs, site).sync(c, null)
    assertEquals(emptyList<String>(), site.moved())
    // The daily call, at the same point.
    sync(prefs, site).sync(c, null)
    assertEquals(emptyList<String>(), site.moved())

    val there = Choices(listOf(corte, auray), 0).bell(0, Bell.YELLOW).bell(1, Bell.YELLOW)
    sync(prefs, site).sync(there, null)
    assertEquals(listOf("Auray"), site.moved())
    sync(prefs, site).sync(there, null)
    assertEquals(emptyList<String>(), site.moved())
  }

  @Test
  fun `a move the server did not take is said again at the next call`() = runTest {
    val prefs = Memory()
    val site = Site()
    val c = Choices(listOf(here), 0).bell(0, Bell.YELLOW)
    sync(prefs, site).sync(c, null)
    val moved = Choices(listOf(at(here, "Auray", 47.67, -2.98)), 0).bell(0, Bell.YELLOW)
    val down = BellSync(prefs, BellServer("$SITE/") { _, _, _, _ -> Answer(502, "") }) { "token-1" }
    try {
      down.sync(moved, null)
      fail("A server that is down takes nothing")
    } catch (err: ApiException) {
      assertEquals(502, err.status)
    }
    sync(prefs, site).sync(moved, null)
    assertEquals(listOf("Auray"), site.moved())
  }

  @Test
  fun `the bell of « Ici » switched off, moved and on again starts anew`() = runTest {
    val prefs = Memory()
    val site = Site()
    val auray = at(here, "Auray", 47.67, -2.98)
    sync(prefs, site).sync(Choices(listOf(lorient, here), 0).bell(0, Bell.YELLOW).bell(1, Bell.YELLOW), null)
    sync(prefs, site).sync(Choices(listOf(lorient, here), 0).bell(0, Bell.YELLOW), null)
    sync(prefs, site).sync(Choices(listOf(lorient, auray), 0).bell(0, Bell.YELLOW).bell(1, Bell.YELLOW), null)
    assertEquals(emptyList<String>(), site.moved())
    // Every bell off: the server forgets the phone, and the phone where « Ici » was.
    sync(prefs, site).sync(Choices(listOf(lorient, auray), 0), null)
    sync(prefs, site).sync(Choices(listOf(here), 0).bell(0, Bell.YELLOW), null)
    assertEquals(emptyList<String>(), site.moved())
  }

  @Test
  fun `a server from before the rain alerts learns the move with the bells alone`() = runTest {
    val prefs = Memory()
    val site = Site().apply { old = true }
    val rainy = lorient.copy(rain = RainAlert())
    sync(prefs, site).sync(Choices(listOf(rainy, here), 0).bell(1, Bell.YELLOW), null)
    sync(prefs, site).sync(Choices(listOf(rainy, at(here, "Auray", 47.67, -2.98)), 0).bell(1, Bell.YELLOW), null)
    assertEquals(listOf("Auray"), site.moved())
    sync(prefs, site).sync(Choices(listOf(rainy, at(here, "Auray", 47.67, -2.98)), 0).bell(1, Bell.YELLOW), null)
    assertEquals(emptyList<String>(), site.moved())
  }

  @Test
  fun `the first move after the update is said, « Ici » noted where it was before it goes`() = runTest {
    val prefs = Memory()
    val site = Site()
    val c = Choices(listOf(here), 0).bell(0, Bell.YELLOW)
    sync(prefs, site).sync(c, null)
    prefs.map.remove(BellSync.KEY_HERE) // as an earlier version left it
    sync(prefs, site).noteHere(c)
    val moved = Choices(listOf(at(here, "Auray", 47.67, -2.98)), 0).bell(0, Bell.YELLOW)
    // Noted once: a later start, with « Ici » moved and not yet told, does not note it again.
    sync(prefs, site).noteHere(moved)
    sync(prefs, site).sync(moved, null)
    assertEquals(listOf("Auray"), site.moved())

    // A phone the server never knew has nothing to say it left.
    val fresh = Memory()
    sync(fresh, Site()).noteHere(c)
    assertEquals("", fresh.map[BellSync.KEY_HERE])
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
    assertEquals("47.75", rule["lat"]!!.jsonPrimitive.content)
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
  fun `a town whose point ends on a half finds its rule again, and its notification names it`() = runTest {
    // Toulouse (43.605) and Brest (-4.485): the node the app sends is not the two decimals with the half taken up (43.61, -4.49).
    val toulouse = FollowedPlace(Place("Toulouse", 43.605, 1.444, "Occitanie"), emptyList())
    val brest = FollowedPlace(Place("Brest", 48.391, -4.485, "Bretagne"), emptyList())
    val c = Choices(listOf(toulouse, brest), 0).rain(0, RainAlert(20)).rain(1, RainAlert(10)).bell(1, Bell.ORANGE)
    val state = sync(Memory(), Site()).sync(c, "Europe/Paris") as BellState.On
    val list = (state.rain as RainSync.Told).list
    assertEquals(20, Bells.ruleOf(list, c.places[0])!!.leadMinutes)
    assertEquals(10, Bells.ruleOf(list, c.places[1])!!.leadMinutes)
    // A notification names the point the server keeps: the node it was sent.
    val rules = (Json.parseToJsonElement(Bells.rules(c)) as JsonObject)["rules"] as JsonArray
    fun point(k: Int) = (rules[k] as JsonObject).let { "${it["lat"]!!.jsonPrimitive.content},${it["lon"]!!.jsonPrimitive.content}" }
    assertEquals("43.6,1.44", point(0))
    assertEquals("48.39,-4.48", point(1))
    assertSame(toulouse.place, Bells.rainPlaceOf(c, point(0))!!.place)
    assertSame(brest.place, Bells.placeOf(c, point(1))!!.place)
    // The same latitude and the hundredth of longitude next to it: another point, no place and no rule of the phone's.
    assertNull(Bells.placeOf(c, "43.6,1.45"))
    assertNull(Bells.rainPlaceOf(c, "43.6,1.45"))
    val next = Bells.alerts("""{"rules":[{"kind":"rain_soon","place":{"name":"?","lat":43.6,"lon":1.45},"leadMinutes":20,"state":"waiting"}],"history":[]}""")!!
    assertNull(Bells.ruleOf(next, c.places[0]))
  }

  @Test
  fun `what the server kept from before the nodes still names its town, after the place whose node it is`() {
    val toulouse = FollowedPlace(Place("Toulouse", 43.605, 1.444, "Occitanie"), emptyList())
    val north = FollowedPlace(Place("Toulouse, au nord", 43.611, 1.441), emptyList())
    fun kept(vararg rules: Pair<Double, Int>) =
      Bells.alerts(
        """{"rules":[${rules.joinToString(",") { (lat, lead) -> """{"kind":"rain_soon","place":{"name":"?","lat":$lat,"lon":1.44},"leadMinutes":$lead,"state":"waiting"}""" }}],"history":[]}"""
      )!!
    // The server worked out 43.61 itself from the 43.605 an earlier version of the app sent whole.
    val c = Choices(listOf(toulouse), 0).rain(0, RainAlert(20))
    assertEquals(20, Bells.ruleOf(kept(43.61 to 20), c.places[0])!!.leadMinutes)
    assertSame(toulouse.place, Bells.rainPlaceOf(c, "43.61,1.44")!!.place)
    assertSame(toulouse.place, Bells.placeOf(c, "43.61,1.44")!!.place)
    assertNull(Bells.ruleOf(kept(43.62 to 20), c.places[0]))
    assertNull(Bells.placeOf(c, "43.62,1.44"))
    // A place whose node that point is comes first: the point is its own, whatever the order.
    val both = Choices(listOf(toulouse, north), 0).rain(0, RainAlert(20)).rain(1, RainAlert(10))
    assertSame(north.place, Bells.rainPlaceOf(both, "43.61,1.44")!!.place)
    assertSame(north.place, Bells.placeOf(both, "43.61,1.44")!!.place)
    assertSame(toulouse.place, Bells.rainPlaceOf(both, "43.6,1.44")!!.place)
    val two = kept(43.61 to 5, 43.6 to 20)
    assertEquals(20, Bells.ruleOf(two, both.places[0])!!.leadMinutes)
    assertEquals(5, Bells.ruleOf(two, both.places[1])!!.leadMinutes)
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

  private val hossegor = AlertTarget("soorts-hossegor-plage-sud-point-d-or", "Plage Sud (Point d'Or)", 43.6601, -1.4448)
  private val cauterets = AlertTarget("ski-cauterets-e610", "Cauterets", 42.8897, -0.1146)
  private val surf = SlotAlert(hossegor, "surf")
  private val snow = SnowAlert(cauterets, 20, topM = 2420)

  @Test
  fun `a slot and the snow go as rules on their spot and area, those switched off do not`() {
    val c = Choices(listOf(lorient), 0).slot(surf.key, surf.copy(evening = false)).snow(snow.key, snow)
    val rules = ((Json.parseToJsonElement(Bells.rules(c)) as JsonObject)["rules"] as JsonArray).map { it as JsonObject }
    assertEquals(listOf("activity_slot", "fresh_snow"), rules.map { it["kind"]!!.jsonPrimitive.content })
    val slot = rules[0]
    assertEquals("soorts-hossegor-plage-sud-point-d-or", (slot["target"] as JsonObject)["id"]!!.jsonPrimitive.content)
    assertEquals("Plage Sud (Point d'Or)", (slot["target"] as JsonObject)["name"]!!.jsonPrimitive.content)
    assertEquals(43.6601, (slot["target"] as JsonObject)["lat"]!!.jsonPrimitive.double, 1e-9)
    assertEquals("surf", slot["activity"]!!.jsonPrimitive.content)
    assertFalse(slot["evening"]!!.jsonPrimitive.boolean)
    assertTrue(slot["morning"]!!.jsonPrimitive.boolean)
    assertEquals(20, rules[1]["thresholdCm"]!!.jsonPrimitive.int)
    // Switched off: kept on the phone, not sent; nothing left, the server need not know the phone.
    val off = c.slot(surf.key, surf.copy(on = false)).snow(snow.key, snow.copy(on = false))
    assertEquals(0, ((Json.parseToJsonElement(Bells.rules(off)) as JsonObject)["rules"] as JsonArray).size)
    assertFalse(off.needsServer)
    assertTrue(off.anyAlert)
    assertEquals(2, c.alertsOn)
  }

  @Test
  fun `a slot alone registers the phone with no place, its rule comes back with its state, and it goes with the phone`() = runTest {
    val prefs = Memory()
    val site = Site()
    val c = Choices(listOf(lorient), 0).slot(surf.key, surf)
    val state = sync(prefs, site).sync(c, "Europe/Paris") as BellState.On
    assertEquals(listOf("POST /account/app/device", "PUT /account/app/alerts"), site.calls)
    assertEquals(0, ((Json.parseToJsonElement(site.body!!) as JsonObject)["places"] as JsonArray).size)
    val list = (state.rain as RainSync.Told).list
    val rule = Bells.ruleOf(list, surf)!!
    assertEquals("waiting", rule.state)
    assertEquals("soorts-hossegor-plage-sud-point-d-or", rule.target)
    assertEquals(true, rule.evening)
    assertNull(Bells.ruleOf(list, surf.copy(activity = "kite")))
    assertNull(Bells.ruleOf(list, snow))

    // The snow too, then the slot removed: the snow alone stays on the server.
    val both = c.snow(snow.key, snow)
    val told = (sync(prefs, site).sync(both, null) as BellState.On).rain as RainSync.Told
    assertEquals(20, Bells.ruleOf(told.list, snow)!!.thresholdCm)
    val left = (sync(prefs, site).sync(both.slot(surf.key, null), null) as BellState.On).rain as RainSync.Told
    assertEquals(listOf("fresh_snow"), left.list.rules.map { it.kind })

    // Nothing left: the server forgets the phone.
    assertEquals(BellState.Off, sync(prefs, site).sync(both.slot(surf.key, null).snow(snow.key, null), null))
    assertEquals("DELETE /account/app/device", site.calls.last())
  }

  @Test
  fun `a server from before the slots takes the rain alone and says why the others wait`() = runTest {
    val prefs = Memory()
    val site = Site().apply { noTargets = true }
    val c = Choices(listOf(lorient), 0).rain(0, RainAlert()).slot(surf.key, surf)
    val rain = (sync(prefs, site).sync(c, null) as BellState.On).rain as RainSync.Told
    assertEquals(BellSync.TARGETS_NOT_YET, rain.note)
    assertEquals(listOf("rain_soon"), rain.list.rules.map { it.kind })
    assertEquals(listOf("POST /account/app/device", "PUT /account/app/alerts", "PUT /account/app/alerts"), site.calls)
  }

  @Test
  fun `a listing without the slots and snows on sends them again, to say why they wait`() {
    val c = Choices(listOf(lorient), 0).slot(surf.key, surf).snow(snow.key, snow)
    val rain = RuleSeen("rain_soon", "Lorient", 47.75, -3.37, 15, "on", null, null, null)
    val slot = rain.copy(kind = "activity_slot", target = surf.target.id, activity = "surf")
    assertTrue(Bells.targetsMissing(c, AlertList(listOf(rain), emptyList())))
    assertFalse(Bells.targetsMissing(c, AlertList(listOf(rain, slot), emptyList())))
    // None on: nothing is missing.
    val off = c.slot(surf.key, surf.copy(on = false)).snow(snow.key, snow.copy(on = false))
    assertFalse(Bells.targetsMissing(off, AlertList(listOf(rain), emptyList())))
  }

  @Test
  fun `the listing of the server reads the slots and the snow, and what they told`() {
    val list =
      Bells.alerts(
        """{"rules":[{"kind":"activity_slot","place":{"name":"Plage Sud","lat":43.6601,"lon":-1.4448},"leadMinutes":15,""" +
          """"state":"on","checkedUtc":1796026500,"readUtc":1796026200,"lastSentUtc":null,"target":"soorts-hossegor-plage-sud-point-d-or",""" +
          """"activity":"surf","evening":true,"morning":false,"thresholdCm":null}],""" +
          """"history":[{"kind":"fresh_snow","place":"Cauterets","activity":null,"eventUtc":1796090000,"endUtc":null,"amount":22,""" +
          """"toldUtc":1796026500,"outcome":"sent","source":"meteofrance","readUtc":1796026200}]}"""
      )!!
    val rule = list.rules.single()
    assertEquals("surf", rule.activity)
    assertEquals(false, rule.morning)
    assertNull(rule.thresholdCm)
    assertEquals(rule, Bells.ruleOf(list, surf))
    val told = list.history.single()
    assertEquals(22.0, told.amount!!, 1e-9)
    assertNull(told.endUtc)
  }

  @Test
  fun `a notification of a slot or of the snow names the place that shows its spot or its area`() {
    val hossegorPlace = FollowedPlace(Place("Hossegor", 43.66, -1.43), listOf("other", hossegor.id))
    val luz = FollowedPlace(Place("Luz-Saint-Sauveur", 42.873, -0.0028), emptyList())
    val c = Choices(listOf(lorient, hossegorPlace, luz), 0).snow(snow.key, snow)
    assertSame(hossegorPlace, Bells.slotPlaceOf(c, hossegor.id))
    assertNull(Bells.slotPlaceOf(c, "unknown"))
    // Cauterets is 9 km from Luz: its Pistes tab shows it; farther than 15 km, none does.
    assertSame(luz, Bells.snowPlaceOf(c, cauterets.id, 15.0))
    // A place that follows a spot has its Pistes page too.
    assertEquals("Luz-Saint-Sauveur", Bells.snowPlaceOf(Choices(listOf(luz.copy(spots = listOf(hossegor.id))), 0).snow(snow.key, snow), cauterets.id, 15.0)?.place?.name)
    assertNull(Bells.snowPlaceOf(c, cauterets.id, 5.0))
    assertNull(Bells.snowPlaceOf(c.snow(snow.key, null), cauterets.id, 15.0))
  }

  @Test
  fun `the gusts and the hail go as rules on their place, the gusts with their threshold, and « Ici » takes none`() {
    val c = Choices(listOf(lorient, corte, here), 0).gusts(0, GustAlert(80)).hail(1, HailAlert())
    assertSame(c, c.gusts(2, GustAlert()))
    assertSame(c, c.hail(2, HailAlert()))
    // Their places go without official warnings, as for the rain.
    assertEquals(listOf(lorient.place, corte.place), c.sent.map { it.place })
    val places = (Json.parseToJsonElement(Bells.body("token-1", null, c.sent)) as JsonObject)["places"] as JsonArray
    assertEquals(listOf("NONE", "NONE"), places.map { (it as JsonObject)["minLevel"]!!.jsonPrimitive.content })
    val rules = ((Json.parseToJsonElement(Bells.rules(c)) as JsonObject)["rules"] as JsonArray).map { it as JsonObject }
    assertEquals(listOf(Bells.GUSTS_SOON, Bells.HAIL_SOON), rules.map { it["kind"]!!.jsonPrimitive.content })
    assertEquals("47.75", rules[0]["lat"]!!.jsonPrimitive.content)
    assertEquals(80, rules[0]["thresholdKmh"]!!.jsonPrimitive.int)
    assertEquals("42.31", rules[1]["lat"]!!.jsonPrimitive.content)
    assertNull(rules[1]["thresholdKmh"])
    assertEquals(2, c.alertsOn)
    // Without the gusts (a server from before them): none of the two.
    assertEquals(0, ((Json.parseToJsonElement(Bells.rules(c, withGusts = false)) as JsonObject)["rules"] as JsonArray).size)
    // A threshold the server does not take becomes the default; switched off: kept on the phone, not sent.
    assertEquals(GustAlert.DEFAULT_KMH, c.gusts(0, GustAlert(75)).places[0].gusts!!.thresholdKmh)
    val off = c.gusts(0, GustAlert(80, on = false)).hail(1, HailAlert(on = false))
    assertEquals(0, ((Json.parseToJsonElement(Bells.rules(off)) as JsonObject)["rules"] as JsonArray).size)
    assertTrue(off.sent.isEmpty())
    assertFalse(off.needsServer)
    assertTrue(off.anyAlert)
  }

  @Test
  fun `the aurora goes as a rule on its place with its level and the night, and « Ici » takes none`() {
    val c = Choices(listOf(lorient, corte, here), 0).aurora(0, AuroraAlert()).aurora(1, AuroraAlert(AuroraAlert.LIKELY, night = true))
    assertSame(c, c.aurora(2, AuroraAlert()))
    // Their places go without official warnings, as for the rain.
    assertEquals(listOf(lorient.place, corte.place), c.sent.map { it.place })
    val rules = ((Json.parseToJsonElement(Bells.rules(c)) as JsonObject)["rules"] as JsonArray).map { it as JsonObject }
    assertEquals(listOf(Bells.AURORA_VISIBLE, Bells.AURORA_VISIBLE), rules.map { it["kind"]!!.jsonPrimitive.content })
    assertEquals("47.75", rules[0]["lat"]!!.jsonPrimitive.content)
    assertEquals("possible", rules[0]["auroraLevel"]!!.jsonPrimitive.content)
    assertFalse(rules[0]["night"]!!.jsonPrimitive.boolean)
    assertEquals("likely", rules[1]["auroraLevel"]!!.jsonPrimitive.content)
    assertTrue(rules[1]["night"]!!.jsonPrimitive.boolean)
    assertEquals(2, c.alertsOn)
    // Without the aurora (a server from before it): none; without the gusts either: none.
    assertEquals(0, ((Json.parseToJsonElement(Bells.rules(c, withAurora = false)) as JsonObject)["rules"] as JsonArray).size)
    assertEquals(0, ((Json.parseToJsonElement(Bells.rules(c, withGusts = false)) as JsonObject)["rules"] as JsonArray).size)
    // A level the server does not take becomes the default; switched off: kept on the phone, not sent.
    assertEquals(AuroraAlert.POSSIBLE, c.aurora(0, AuroraAlert("sure")).places[0].aurora!!.level)
    val off = c.aurora(0, AuroraAlert(on = false)).aurora(1, AuroraAlert(on = false))
    assertEquals(0, ((Json.parseToJsonElement(Bells.rules(off)) as JsonObject)["rules"] as JsonArray).size)
    assertTrue(off.sent.isEmpty())
    assertTrue(off.anyAlert)
  }

  @Test
  fun `the aurora comes back from the server with its level and the night`() = runTest {
    val prefs = Memory()
    val site = Site()
    val c = Choices(listOf(lorient), 0).aurora(0, AuroraAlert(AuroraAlert.LIKELY, night = true))
    val told = (sync(prefs, site).sync(c, null) as BellState.On).rain as RainSync.Told
    assertNull(told.note)
    val rule = Bells.ruleOf(told.list, c.places[0], Bells.AURORA_VISIBLE)!!
    assertEquals("likely", rule.auroraLevel)
    assertEquals(true, rule.night)
    assertEquals("waiting", rule.state)
    // Removed: the server forgets the phone.
    assertEquals(BellState.Off, sync(prefs, site).sync(c.aurora(0, null), null))
    assertEquals("DELETE /account/app/device", site.calls.last())
  }

  @Test
  fun `a server from before the aurora keeps the other alerts and says why the aurora waits`() = runTest {
    val c = Choices(listOf(lorient), 0).rain(0, RainAlert()).gusts(0, GustAlert()).aurora(0, AuroraAlert()).slot(surf.key, surf)
    val site = Site().apply { noAurora = true }
    val told = (sync(Memory(), site).sync(c, null) as BellState.On).rain as RainSync.Told
    assertEquals(BellSync.AURORA_NOT_YET, told.note)
    assertEquals(listOf("rain_soon", "gusts_soon", "activity_slot"), told.list.rules.map { it.kind })
    assertEquals(2, site.calls.count { it == "PUT /account/app/alerts" })

    // From before the gusts too: the gusts and the aurora wait together.
    val older = Site().apply { noGusts = true }
    val rain = (sync(Memory(), older).sync(c, null) as BellState.On).rain as RainSync.Told
    assertEquals(BellSync.GUSTS_AURORA_NOT_YET, rain.note)
    assertEquals(listOf("rain_soon", "activity_slot"), rain.list.rules.map { it.kind })

    // From before the slots too, with the aurora and no gusts: the rain alone.
    val auroraRain = Choices(listOf(lorient), 0).rain(0, RainAlert()).aurora(0, AuroraAlert()).slot(surf.key, surf)
    val oldest =
      Site().apply {
        noGusts = true
        noTargets = true
      }
    val alone = (sync(Memory(), oldest).sync(auroraRain, null) as BellState.On).rain as RainSync.Told
    assertEquals(BellSync.ONLY_RAIN, alone.note)
    assertEquals(listOf("rain_soon"), alone.list.rules.map { it.kind })

    // The aurora alone: nothing taken, the note says why.
    val aurora = Choices(listOf(lorient), 0).aurora(0, AuroraAlert())
    val none = (sync(Memory(), Site().apply { noAurora = true }).sync(aurora, null) as BellState.On).rain as RainSync.Told
    assertEquals(BellSync.AURORA_NOT_YET, none.note)
    assertTrue(none.list.rules.isEmpty())
  }

  @Test
  fun `a listing without the aurora on sends it again, and its notification opens « Mes alertes »`() {
    val c = Choices(listOf(lorient), 0).rain(0, RainAlert()).aurora(0, AuroraAlert())
    val rain = RuleSeen("rain_soon", "Lorient", 47.75, -3.37, 15, "on", null, null, null)
    assertTrue(Bells.targetsMissing(c, AlertList(listOf(rain), emptyList())))
    assertFalse(Bells.targetsMissing(c, AlertList(listOf(rain, rain.copy(kind = Bells.AURORA_VISIBLE)), emptyList())))
    assertFalse(Bells.targetsMissing(c.aurora(0, AuroraAlert(on = false)), AlertList(listOf(rain), emptyList())))
    val list =
      Bells.alerts(
        """{"rules":[{"kind":"aurora_visible","place":{"name":"Lorient","lat":47.75,"lon":-3.37},"leadMinutes":15,""" +
          """"state":"on","checkedUtc":1796026500,"readUtc":1796026200,"lastSentUtc":null,"auroraLevel":"possible","night":false}],""" +
          """"history":[{"kind":"aurora_visible","place":"Lorient","eventUtc":1796079600,"endUtc":1796083200,"amount":32,""" +
          """"toldUtc":1796060100,"outcome":"sent","source":"noaa_swpc","readUtc":1796059800}]}"""
      )!!
    assertEquals("possible", list.rules.single().auroraLevel)
    assertEquals(false, list.rules.single().night)
    assertEquals(32.0, list.history.single().amount!!, 1e-9)
    assertFalse(Bells.onPlace(Bells.AURORA_VISIBLE))
  }

  @Test
  fun `the gusts and the hail come back from the server with their threshold and their state`() = runTest {
    val prefs = Memory()
    val site = Site()
    val c = Choices(listOf(lorient), 0).gusts(0, GustAlert(90)).hail(0, HailAlert())
    val state = sync(prefs, site).sync(c, null) as BellState.On
    assertEquals(listOf("POST /account/app/device", "PUT /account/app/alerts"), site.calls)
    assertEquals(0, state.count)
    val told = state.rain as RainSync.Told
    assertNull(told.note)
    assertEquals(90, Bells.ruleOf(told.list, c.places[0], Bells.GUSTS_SOON)!!.thresholdKmh)
    assertEquals("waiting", Bells.ruleOf(told.list, c.places[0], Bells.HAIL_SOON)!!.state)
    assertNull(Bells.ruleOf(told.list, c.places[0]))
    // Both removed: the server forgets the phone.
    assertEquals(BellState.Off, sync(prefs, site).sync(c.gusts(0, null).hail(0, null), null))
    assertEquals("DELETE /account/app/device", site.calls.last())
  }

  @Test
  fun `a server from before the gusts keeps the other alerts and says why the gusts and the hail wait`() = runTest {
    val c = Choices(listOf(lorient), 0).rain(0, RainAlert()).gusts(0, GustAlert()).slot(surf.key, surf)
    val site = Site().apply { noGusts = true }
    val told = (sync(Memory(), site).sync(c, null) as BellState.On).rain as RainSync.Told
    assertEquals(BellSync.GUSTS_NOT_YET, told.note)
    assertEquals(listOf("rain_soon", "activity_slot"), told.list.rules.map { it.kind })
    assertEquals(listOf("POST /account/app/device", "PUT /account/app/alerts", "PUT /account/app/alerts"), site.calls)

    // From before the slots too: the rain alone.
    val older =
      Site().apply {
        noGusts = true
        noTargets = true
      }
    val rain = (sync(Memory(), older).sync(c, null) as BellState.On).rain as RainSync.Told
    assertEquals(BellSync.ONLY_RAIN, rain.note)
    assertEquals(listOf("rain_soon"), rain.list.rules.map { it.kind })
    assertEquals(3, older.calls.count { it == "PUT /account/app/alerts" })

    // The hail alone: nothing taken, the note says why.
    val hail = Choices(listOf(lorient), 0).hail(0, HailAlert())
    val none = (sync(Memory(), Site().apply { noGusts = true }).sync(hail, null) as BellState.On).rain as RainSync.Told
    assertEquals(BellSync.GUSTS_NOT_YET, none.note)
    assertTrue(none.list.rules.isEmpty())
  }

  @Test
  fun `a listing without the gusts and the hail on sends them again, to say why they wait`() {
    val c = Choices(listOf(lorient), 0).rain(0, RainAlert()).hail(0, HailAlert())
    val rain = RuleSeen("rain_soon", "Lorient", 47.75, -3.37, 15, "on", null, null, null)
    assertTrue(Bells.targetsMissing(c, AlertList(listOf(rain), emptyList())))
    assertFalse(Bells.targetsMissing(c, AlertList(listOf(rain, rain.copy(kind = Bells.HAIL_SOON)), emptyList())))
    assertFalse(Bells.targetsMissing(c.hail(0, HailAlert(on = false)), AlertList(listOf(rain), emptyList())))
  }

  @Test
  fun `the listing reads the threshold of the gusts and the strongest gust told, and their notification opens the place`() {
    val list =
      Bells.alerts(
        """{"rules":[{"kind":"gusts_soon","place":{"name":"Lorient","lat":47.75,"lon":-3.37},"leadMinutes":15,"state":"on",""" +
          """"checkedUtc":1796026500,"readUtc":1796026200,"lastSentUtc":null,"thresholdKmh":80}],""" +
          """"history":[{"kind":"gusts_soon","place":"Lorient","eventUtc":1796037300,"endUtc":1796044500,"amount":86,""" +
          """"toldUtc":1796026500,"outcome":"sent","source":"AROME-PI","readUtc":1796026200}]}"""
      )!!
    assertEquals(80, list.rules.single().thresholdKmh)
    assertEquals(86.0, list.history.single().amount!!, 1e-9)
    // The place with that alert first, as for the rain; the notification of the rain still names the place with the rain.
    val c = Choices(listOf(port, lorient), 0).rain(0, RainAlert()).gusts(1, GustAlert())
    assertSame(lorient.place, Bells.rainPlaceOf(c, "47.75,-3.37", Bells.GUSTS_SOON)!!.place)
    assertSame(lorient.place, Bells.rainPlaceOf(c, "47.75,-3.37", Bells.HAIL_SOON)!!.place)
    assertSame(port.place, Bells.rainPlaceOf(c, "47.75,-3.37")!!.place)
    assertTrue(Bells.onPlace(Bells.GUSTS_SOON))
    assertTrue(Bells.onPlace(Bells.HAIL_SOON))
    assertFalse(Bells.onPlace(Bells.ACTIVITY_SLOT))
    assertFalse(Bells.onPlace(null))
  }

  private companion object {
    const val SITE = "https://vigie.example"
  }
}
