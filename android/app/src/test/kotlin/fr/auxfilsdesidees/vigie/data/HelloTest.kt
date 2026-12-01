package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.notify.Answer
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The daily hello: what it says, to which address, and when it is said again. */
class HelloTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private val prefs = Memory()
  private val calls = mutableListOf<Triple<String, String, String?>>()
  private var status = 204
  private var day = LocalDate.of(2026, 12, 1).toEpochDay()
  private val hello =
    Hello(prefs, "https://vigie.example/", "1.0", send = { method, url, secret, body ->
      assertEquals(null, secret)
      calls += Triple(method, url, body)
      Answer(status, "")
    }, today = { day })

  @Test
  fun saysThePlatformTheVersionAndTheSurfaceOnly() = runTest {
    assertTrue(hello.say(Hello.APP))
    val (method, url, body) = calls.single()
    assertEquals("POST", method)
    assertEquals("https://vigie.example/account/app/hello", url)
    val sent = Json.parseToJsonElement(body!!) as JsonObject
    assertEquals(setOf("platform", "version", "surface"), sent.keys)
    assertEquals("android", sent["platform"]!!.jsonPrimitive.content)
    assertEquals("1.0", sent["version"]!!.jsonPrimitive.content)
    assertEquals("app", sent["surface"]!!.jsonPrimitive.content)
  }

  @Test
  fun onceADayForEachSurface() = runTest {
    assertTrue(hello.say(Hello.APP))
    assertFalse(hello.say(Hello.APP))
    assertTrue(hello.say(Hello.WIDGET))
    assertFalse(hello.say(Hello.WIDGET))
    assertEquals(2, calls.size)
    day += 1
    assertTrue(hello.say(Hello.APP))
    assertEquals(3, calls.size)
  }

  @Test
  fun aFailureIsTriedAgainARefusalIsNot() = runTest {
    status = 503
    assertFalse(hello.say(Hello.APP))
    status = 429
    assertFalse(hello.say(Hello.APP))
    status = 404
    assertFalse(hello.say(Hello.APP))
    assertFalse(hello.say(Hello.APP))
    assertEquals(3, calls.size)
  }

  @Test
  fun theDayIsTheUtcDayWithoutJavaTime() {
    val first = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli()
    assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), Hello.utcDay(first))
    assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), Hello.utcDay(first + 86_399_999))
    assertEquals(LocalDate.of(2026, 12, 2).toEpochDay(), Hello.utcDay(first + 86_400_000))
    assertEquals(-1, Hello.utcDay(-1))
  }

  @Test
  fun aBuildThatIsNotForPhonesSaysSo() {
    assertEquals("1.0", Hello.version("1.0", false, "fr.auxfilsdesidees.vigie"))
    assertEquals("1.0-debug", Hello.version("1.0", true, "fr.auxfilsdesidees.vigie"))
    assertEquals("1.0-bench", Hello.version("1.0", false, "fr.auxfilsdesidees.vigie.bench"))
    assertEquals("0", Hello.version(null, false, "fr.auxfilsdesidees.vigie"))
  }
}
