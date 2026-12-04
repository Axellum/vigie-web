package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.notify.AccountServer
import fr.auxfilsdesidees.vigie.notify.BellServer
import fr.auxfilsdesidees.vigie.notify.LinkCode
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HttpTest {
  @get:Rule val tempDir = TemporaryFolder()

  private lateinit var server: MockWebServer

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
  }

  @After
  fun tearDown() {
    server.shutdown()
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  @Test
  fun `production OkHttp client configures connect, write, read, and 25s call timeout`() {
    assertEquals(15_000, Http.client.connectTimeoutMillis)
    assertEquals(15_000, Http.client.writeTimeoutMillis)
    assertEquals(20_000, Http.client.readTimeoutMillis)
    assertEquals(25_000, Http.client.callTimeoutMillis)
  }

  @Test
  fun `cancelling coroutine immediately cancels active OkHttp call`() = runBlocking {
    val arrived = CompletableDeferred<Unit>()
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          arrived.complete(Unit)
          return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
        }
      }
    val testClient = Http.client.newBuilder().build()
    val startNs = System.nanoTime()
    val job =
      launch {
        Http.get(server.url("/slow").toString(), "application/json", forceNetwork = false, httpClient = testClient)
      }
    arrived.await()
    job.cancelAndJoin()
    val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs)
    assertTrue(job.isCancelled)
    assertTrue("cancellation took ${elapsedMs}ms", elapsedMs < 1_000L)

    var waited = 0
    while (testClient.dispatcher.runningCallsCount() > 0 && waited < 500) {
      delay(10)
      waited += 10
    }
    assertEquals(0, testClient.dispatcher.runningCallsCount())
  }

  @Test
  fun `callTimeout aborts slow headers and slow body within 1s`() = runBlocking {
    server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
    server.enqueue(MockResponse().setBody("slow-body-payload").throttleBody(1, 2, TimeUnit.SECONDS))
    val shortClient = Http.client.newBuilder().callTimeout(150, TimeUnit.MILLISECONDS).build()

    val start1 = System.nanoTime()
    try {
      Http.get(server.url("/headers").toString(), "application/json", forceNetwork = false, httpClient = shortClient)
      fail("expected IOException on slow headers")
    } catch (_: IOException) {
      assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start1) < 1_000L)
    }

    val start2 = System.nanoTime()
    try {
      Http.get(server.url("/body").toString(), "application/json", forceNetwork = false, httpClient = shortClient)
      fail("expected IOException on slow body")
    } catch (_: IOException) {
      assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start2) < 1_000L)
    }
  }

  @Test
  fun `Http get throws ApiException on non-2xx response`() = runBlocking {
    server.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
    try {
      Http.get(server.url("/err").toString(), "application/json")
      fail("expected ApiException")
    } catch (err: ApiException) {
      assertEquals(503, err.status)
    }
  }

  @Test
  fun `disk cache serves cached response unless forceNetwork sends Cache-Control no-cache`() = runBlocking {
    server.enqueue(MockResponse().addHeader("Cache-Control", "public, max-age=450").setBody("v1"))
    server.enqueue(MockResponse().addHeader("Cache-Control", "public, max-age=450").setBody("v2"))
    val cachedClient = Http.client.newBuilder().cache(Cache(tempDir.newFolder("http-cache"), 1024L * 1024)).build()
    val url = server.url("/v1/point").toString()

    // 1st read populates disk cache.
    assertEquals("v1", Http.get(url, "application/json", forceNetwork = false, httpClient = cachedClient).toString(Charsets.UTF_8))
    assertEquals(1, server.requestCount)
    val r1 = server.takeRequest()
    assertFalse((r1.getHeader("Cache-Control") ?: "").contains("no-cache"))

    // 2nd read hits disk cache without calling server.
    assertEquals("v1", Http.get(url, "application/json", forceNetwork = false, httpClient = cachedClient).toString(Charsets.UTF_8))
    assertEquals(1, server.requestCount)

    // 3rd read with forceNetwork = true sends Cache-Control: no-cache and fetches v2.
    assertEquals("v2", Http.get(url, "application/json", forceNetwork = true, httpClient = cachedClient).toString(Charsets.UTF_8))
    assertEquals(2, server.requestCount)
    val r2 = server.takeRequest()
    assertTrue(r2.getHeader("Cache-Control")?.contains("no-cache") == true)

    // 4th read returns refreshed v2 from cache.
    assertEquals("v2", Http.get(url, "application/json", forceNetwork = false, httpClient = cachedClient).toString(Charsets.UTF_8))
    assertEquals(2, server.requestCount)
  }

  @Test
  fun `VigieRepository with MockWebServer sends Cache-Control no-cache when forceRefresh is true`() = runBlocking {
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          val path = request.path.orEmpty()
          return when {
            path.startsWith("/v1/point") -> MockResponse().setBody(fixture("point_lorient.json"))
            path.startsWith("/v1/vigilances") -> MockResponse().setBody(fixture("vigilances_ajaccio.json"))
            else -> MockResponse().setResponseCode(404)
          }
        }
      }
    val baseUrl = server.url("").toString().trimEnd('/')
    val repo = VigieRepository(baseUrl = baseUrl, siteUrl = baseUrl)
    val place = Place("Lorient", 47.75, -3.37)

    repo.load(place, emptyList(), forceRefresh = false)
    val req1 = server.takeRequest()
    val req2 = server.takeRequest()
    assertFalse((req1.getHeader("Cache-Control") ?: "").contains("no-cache"))
    assertFalse((req2.getHeader("Cache-Control") ?: "").contains("no-cache"))

    repo.load(place, emptyList(), forceRefresh = true)
    val req3 = server.takeRequest()
    val req4 = server.takeRequest()
    assertTrue(req3.getHeader("Cache-Control")?.contains("no-cache") == true)
    assertTrue(req4.getHeader("Cache-Control")?.contains("no-cache") == true)
  }

  @Test
  fun `BellServer, AccountServer, and Hello over unified Http client send headers, bodyless DELETE Content-Type, and support cancellation`() =
    runBlocking {
      server.enqueue(MockResponse().setBody("""{"secret":"sec-1"}"""))
      server.enqueue(MockResponse().setResponseCode(204))
      server.enqueue(MockResponse().setResponseCode(204))
      server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
      server.enqueue(MockResponse().setResponseCode(401).setBody("unauthorized"))
      server.enqueue(MockResponse().setResponseCode(503).setBody("down"))

      val siteUrl = server.url("").toString().trimEnd('/')
      val bells = BellServer(siteUrl)
      val accounts = AccountServer(siteUrl)

      assertEquals("sec-1", bells.register("""{"token":"t1"}"""))
      val rPost = server.takeRequest()
      assertEquals("POST", rPost.method)
      assertEquals("/account/app/device", rPost.path)
      assertTrue(rPost.getHeader("User-Agent")?.startsWith("vigie-android") == true)
      assertEquals("application/json", rPost.getHeader("Accept"))
      assertTrue(rPost.getHeader("Content-Type")?.startsWith("application/json") == true)
      assertTrue(rPost.getHeader("Cache-Control")?.contains("no-cache") == true)

      bells.remove("sec-1")
      val rDelBell = server.takeRequest()
      assertEquals("DELETE", rDelBell.method)
      assertEquals("application/json", rDelBell.getHeader("Content-Type"))
      assertEquals("Bearer sec-1", rDelBell.getHeader("Authorization"))
      assertEquals(0L, rDelBell.bodySize)

      accounts.unlink("sec-2")
      val rDelAcc = server.takeRequest()
      assertEquals("DELETE", rDelAcc.method)
      assertEquals("/account/app/account", rDelAcc.path)
      assertEquals("application/json", rDelAcc.getHeader("Content-Type"))
      assertEquals("Bearer sec-2", rDelAcc.getHeader("Authorization"))

      val prefs =
        object : KeyValue {
          val map = mutableMapOf<String, String>()

          override fun read(key: String) = map[key]

          override fun write(key: String, value: String) {
            map[key] = value
          }
        }
      assertTrue(Hello(prefs, siteUrl, "1.22", today = { 20_000L }).say(Hello.APP))
      val rHello = server.takeRequest()
      assertEquals("POST", rHello.method)
      assertEquals("/account/app/hello", rHello.path)
      assertNull(rHello.getHeader("Authorization"))

      // 401 returns null on BellServer.alerts; 503 throws ApiException(503).
      assertNull(bells.alerts("expired"))
      server.takeRequest()
      try {
        bells.alerts("valid")
        fail("expected ApiException(503)")
      } catch (err: ApiException) {
        assertEquals(503, err.status)
      }
      server.takeRequest()

      // Coroutine cancellation cancels BellServer.alerts & AccountServer.poll promptly.
      val delayed = CompletableDeferred<Unit>()
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            delayed.complete(Unit)
            return MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
          }
        }
      val pollJob = async { accounts.poll(LinkCode("ABCD", "w1", 9_999_999L)) }
      delayed.await()
      val t0 = System.nanoTime()
      pollJob.cancelAndJoin()
      assertTrue(pollJob.isCancelled)
      assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0) < 1_000L)
    }
}
