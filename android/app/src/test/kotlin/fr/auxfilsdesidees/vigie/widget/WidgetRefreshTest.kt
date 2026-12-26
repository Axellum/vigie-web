package fr.auxfilsdesidees.vigie.widget

import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.ui.RainHour
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetRefreshTest {
  @Test
  fun `the half-hourly work runs without network, the read of a widget just placed needs it`() {
    // Without network the half-hourly work still draws every widget from its copy, with its age.
    assertEquals(NetworkType.NOT_REQUIRED, WidgetRefresh.periodicRequest().workSpec.constraints.requiredNetworkType)
    assertEquals(Constraints.NONE, WidgetRefresh.periodicRequest().workSpec.constraints)
    // A widget just placed is drawn at once from the copy; its read is of no use without network.
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.networkConstraints().requiredNetworkType)
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.nowRequest(21).workSpec.constraints.requiredNetworkType)
  }

  @Test
  fun `a refresh without network leaves a read that waits for it, and that read leaves no other`() = runTest {
    val steps = mutableListOf<String>()
    suspend fun run(online: Boolean, waiting: Boolean = false, attempt: Int = 0) =
      RefreshWorker.work(ageing = true, online, { on, _, _ -> steps += "refresh $on" }, {}, {}, waiting, attempt, waitForNetwork = { steps += "wait" })
    assertEquals(ListenableWorker.Result.success(), run(online = false))
    assertEquals(listOf("refresh false", "wait"), steps)
    steps.clear()
    // The network is there but not yet found to reach the Internet: tried again a few times, then left to the half-hourly work.
    assertEquals(ListenableWorker.Result.retry(), run(online = false, waiting = true))
    assertEquals(ListenableWorker.Result.success(), run(online = false, waiting = true, attempt = RefreshWorker.TRIES - 1))
    assertEquals(emptyList<String>(), steps)
    run(online = true, waiting = true)
    assertEquals(listOf("refresh true"), steps)
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.waitingRequest().workSpec.constraints.requiredNetworkType)
  }

  @Test
  fun `a read that failed online is asked again a few times, once at a time`() = runTest {
    var asked = 0
    suspend fun run(fails: Boolean, waiting: Boolean = false, attempt: Int = 0) =
      RefreshWorker.work(ageing = true, online = true, { _, _, failed -> if (fails) failed() }, {}, {}, waiting, attempt, readAgain = { asked++ })
    assertEquals(ListenableWorker.Result.success(), run(fails = true))
    assertEquals(1, asked)
    assertEquals(ListenableWorker.Result.success(), run(fails = false))
    assertEquals(1, asked)
    // The read asked again tries itself, and asks no other.
    assertEquals(ListenableWorker.Result.retry(), run(fails = true, waiting = true))
    assertEquals(ListenableWorker.Result.success(), run(fails = true, waiting = true, attempt = RefreshWorker.TRIES - 1))
    assertEquals(ListenableWorker.Result.success(), run(fails = false, waiting = true))
    assertEquals(1, asked)
    val request = WidgetRefresh.againRequest().workSpec
    assertEquals(60_000L, request.initialDelay)
    assertEquals(60_000L to BackoffPolicy.EXPONENTIAL, request.backoffDelayDuration to request.backoffPolicy)
    assertEquals(NetworkType.CONNECTED, request.constraints.requiredNetworkType)
    assertTrue(request.input.getBoolean(RefreshWorker.WAITING, false))
  }

  @Test
  fun `only a failure that may pass is asked again`() {
    assertEquals(listOf(429, 500, 502, 503), listOf(400, 404, 410, 422, 429, 500, 502, 503).filter { WidgetRefresh.worthAgain(ApiException(it)) })
    assertTrue(WidgetRefresh.worthAgain(IOException("timeout")))
    assertFalse(WidgetRefresh.worthAgain(IllegalStateException("not JSON")))
  }

  @Test
  fun `without network the widgets are drawn from their copies, and nothing is read`() = runTest {
    val steps = mutableListOf<String>()
    WidgetRefresh.drawThenRead(online = false, draw = { steps += "draw" }, read = { steps += "read"; true })
    assertEquals(listOf("draw"), steps)
  }

  @Test
  fun `on a network that reaches the Internet the widgets are drawn first, then read, then drawn again`() = runTest {
    val steps = mutableListOf<String>()
    WidgetRefresh.drawThenRead(online = true, draw = { steps += "draw" }, read = { steps += "read"; true })
    assertEquals(listOf("draw", "read", "draw"), steps)
    // Nothing kept (every copy was fresh, or every read failed): no second drawing.
    steps.clear()
    WidgetRefresh.drawThenRead(online = true, draw = { steps += "draw" }, read = { steps += "read"; false })
    assertEquals(listOf("draw", "read"), steps)
  }

  @Test
  fun `a copy turning old on a network that reaches the Internet is read first, then drawn`() = runTest {
    val steps = mutableListOf<String>()
    WidgetRefresh.readThenDraw(online = true, draw = { steps += "draw" }, read = { steps += "read"; true })
    assertEquals(listOf("read", "draw"), steps)
    // A read that failed, or kept nothing: drawn all the same, the copy then says its age.
    steps.clear()
    WidgetRefresh.readThenDraw(online = true, draw = { steps += "draw" }, read = { steps += "read"; false })
    assertEquals(listOf("read", "draw"), steps)
  }

  @Test
  fun `a copy turning old without network is drawn from its copy, and nothing is read`() = runTest {
    val steps = mutableListOf<String>()
    WidgetRefresh.readThenDraw(online = false, draw = { steps += "draw" }, read = { steps += "read"; true })
    assertEquals(listOf("draw"), steps)
  }

  @Test
  fun `the network counts as online only when the system validated it`() {
    val validated = setOf(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    assertTrue(WidgetRefresh.validated { { it in validated } })
    // Connected but not validated (a Wi-Fi with a sign-in page, a network that does not reach the Internet).
    assertFalse(WidgetRefresh.validated { { it == NetworkCapabilities.NET_CAPABILITY_INTERNET } })
    // No active network.
    assertFalse(WidgetRefresh.validated { null })
    // The system could not be asked: no network, the widgets are drawn from their copies.
    assertFalse(WidgetRefresh.validated { throw SecurityException("no ACCESS_NETWORK_STATE") })
    assertFalse(WidgetRefresh.validated { { throw IllegalStateException("gone") } })
  }

  /** What one run of the work does, and what it gives back to WorkManager. */
  private fun runWork(ageing: Boolean, online: Boolean): Pair<List<String>, ListenableWorker.Result> {
    val steps = mutableListOf<String>()
    var result: ListenableWorker.Result? = null
    runTest {
      result =
        RefreshWorker.work(
          ageing = ageing,
          online = online,
          refresh = { on, aged, _ -> steps += "refresh online=$on aged=$aged" },
          warm = { steps += "warm" },
          hello = { steps += "hello" },
        )
    }
    return steps to requireNotNull(result)
  }

  @Test
  fun `without network the work draws the widgets, reads nothing else and succeeds`() {
    assertEquals(listOf("refresh online=false aged=false") to ListenableWorker.Result.success(), runWork(ageing = false, online = false))
  }

  @Test
  fun `on a network that reaches the Internet the work also warms the sea map and says hello, and succeeds`() {
    assertEquals(
      listOf("refresh online=true aged=false", "warm", "hello") to ListenableWorker.Result.success(),
      runWork(ageing = false, online = true),
    )
  }

  @Test
  fun `a copy turning old without network is drawn again, and nothing else`() {
    assertEquals(listOf("refresh online=false aged=true") to ListenableWorker.Result.success(), runWork(ageing = true, online = false))
  }

  @Test
  fun `a copy turning old on a network that reaches the Internet is read, then drawn, and nothing else`() {
    assertEquals(listOf("refresh online=true aged=true") to ListenableWorker.Result.success(), runWork(ageing = true, online = true))
  }

  @Test
  fun `a copy drawn at 29 minutes is drawn again when it turns 30, with its age`() {
    val read = 1_795_373_156L
    val drawnMs = (read + 29 * 60) * 1000
    val atMs = requireNotNull(WidgetRefresh.nextAgeingMs(listOf(read), drawnMs))
    assertEquals((read + 30 * 60) * 1000, atMs)
    val request = WidgetRefresh.ageingRequest(atMs - drawnMs)
    assertEquals(60_000L, request.workSpec.initialDelay)
    // No read: no network needed, and no constraint that would hold the drawing back.
    assertEquals(Constraints.NONE, request.workSpec.constraints)
    assertTrue(request.workSpec.input.getBoolean(RefreshWorker.AGEING, false))
    // Drawn then, the widget says the age of its copy; its rain is worded by [KeptRain] (KeptRainTest).
    val snap = Snapshot(Place("Brest", 48.39, -4.49), point(read), emptyList(), false)
    val before = WidgetModel.view("Brest", snap, drawnMs / 1000)
    assertNull(before.age)
    assertEquals(RainHour.Status.None, before.rain.status)
    val after = WidgetModel.view("Brest", snap, atMs / 1000)
    assertNotNull(after.age)
    assertEquals(RainHour.Status.Unknown, after.rain.status)
  }

  @Test
  fun `the drawing again is asked for the first copy to turn old, not for one already old`() {
    val now = 1_795_373_156_000L
    val nowS = now / 1000
    // Read 40 minutes ago (old already), 10 and 20 minutes ago: the one of 20 minutes turns old first, in 10 minutes.
    assertEquals(now + 10 * 60_000L, WidgetRefresh.nextAgeingMs(listOf(nowS - 40 * 60, nowS - 10 * 60, nowS - 20 * 60), now))
    assertNull(WidgetRefresh.nextAgeingMs(listOf(nowS - 40 * 60), now))
    assertNull(WidgetRefresh.nextAgeingMs(listOf(0L), now))
    assertNull(WidgetRefresh.nextAgeingMs(emptyList(), now))
  }

  /** A copy read at [read] whose radar gives [rates] by five minutes, and whose hours rain from [rainAt] on. */
  private fun copy(read: Long, rates: List<Double>?, rainAt: Long? = null) =
    point(read).copy(
      rainSoon = rates?.let { RainNowcast(15, it.chunked(3).map { q -> q.average() / 4 }, it, read) },
      hours = (0 until 12).map { i -> (read / 3600 * 3600 + i * 3600L).let { h -> HourWeather(h, 12.0, if (rainAt != null && h + 3600 > rainAt) 1.0 else 0.0, 20.0, 30.0, 250.0, 3, true, 40.0, 90.0) } },
    )

  private val dry = List(12) { 0.0 }

  @Test
  fun `a place is read every ten minutes while the radar has rain, every fifteen when some is forecast, else as ever`() {
    val read = 1_795_737_600L
    val now = read + 60
    val wet = copy(read, List(12) { if (it >= 8) 1.0 else 0.0 })
    assertEquals(10 * 60L, WidgetRefresh.rainPace(wet, now))
    assertEquals(read + 600, WidgetRefresh.nextRainRead(wet, now))
    assertFalse(WidgetRefresh.fresh(wet, read + 600))
    assertTrue(WidgetRefresh.fresh(wet, read + 599))
    // The read asked at ten minutes failed: the next try is ten minutes later, not at once.
    assertEquals(read + 1200, WidgetRefresh.nextRainRead(wet, read + 600))
    val soon = copy(read, dry, rainAt = read + 90 * 60)
    assertEquals(15 * 60L, WidgetRefresh.rainPace(soon, now))
    assertNull(WidgetRefresh.rainPace(copy(read, dry, rainAt = read + 4 * 3600), now))
    assertNull(WidgetRefresh.rainPace(copy(read, dry), now))
    assertTrue(WidgetRefresh.fresh(copy(read, dry), read + 14 * 60))
    assertFalse(WidgetRefresh.fresh(copy(read, dry), read + 15 * 60))
    // Without a radar the forecast does not change by the minute; an old copy says nothing, and is not asked for more often.
    assertNull(WidgetRefresh.rainPace(copy(read, null, rainAt = read), now))
    assertNull(WidgetRefresh.rainPace(wet, read + 31 * 60))
  }

  /** What a widget did over an hour and a half dry, two hours of rain, the rest dry, on a phone awake with a network; [oldest]: of a copy that shows rain. */
  private data class Day(val reads: Int, val oldest: Long, val drawings: Int)

  private fun afternoon(paced: Boolean): Day {
    val start = 1_795_737_600L
    val from = start + 90 * 60
    val to = from + 2 * 3600
    fun served(at: Long) = copy(at, List(12) { i -> if (at + i * 300 in from until to) 1.0 else 0.0 }, rainAt = null)
    var held = served(start)
    var periodic = start + 1800
    var again: Long? = null
    var reads = 1
    var drawings = 1
    var oldest = 0L
    var t = start
    while (t < start + 6 * 3600) {
      t += 60
      val due = t >= periodic || (again != null && t >= again)
      if (t >= periodic) periodic += 1800
      if (due) {
        if (if (paced) !WidgetRefresh.fresh(held, t) else t - held.serverUtc >= WidgetRefresh.FRESH_S) {
          held = served(t)
          reads++
        }
        drawings++
        val drawn = BoardWidget.view("", Snapshot(Place("Brest", 48.39, -4.49), held, emptyList(), false), t)
        val turns = RainFirst.turns(drawn, null) + listOfNotNull(WidgetRefresh.nextRainRead(held, t))
        again = if (paced) WidgetRefresh.nextDrawingMs(WidgetRefresh.nextAgeingMs(listOf(held.serverUtc), t * 1000), turns, t * 1000)?.let { it / 1000 } else null
      }
      if (t < to && held.rainSoon!!.rate5mMmH!!.any { it > 0 }) oldest = maxOf(oldest, t - held.serverUtc)
    }
    return Day(reads, oldest, drawings)
  }

  @Test
  fun `around a rain the copy shown is never older than about ten minutes, for a few reads more`() {
    val before = afternoon(paced = false)
    val after = afternoon(paced = true)
    println("widgets, six hours with two of rain: before $before, after $after")
    assertTrue("$before", before.oldest >= 29 * 60)
    assertTrue("$after", after.reads - before.reads in 6..16)
    assertTrue("$after", after.oldest <= WidgetRefresh.RAIN_S)
  }

  private fun point(serverUtc: Long) =
    PointNow(
      serverUtc = serverUtc,
      utcOffsetS = 3600,
      provider = "Météo-France (AROME, ARPEGE)",
      alertLevel = null,
      tempC = 9.0,
      feelsLikeC = 6.0,
      windKmh = 20.0,
      gustKmh = 40.0,
      windDeg = 270.0,
      rain1hMm = 0.0,
      weatherCode = 3,
      days = emptyList(),
      rainSoon = RainNowcast(15, listOf(0.0, 0.0, 0.0, 0.0)),
    )

  @Test
  fun `the work of every widget comes every half hour, not more often`() {
    assertEquals(TimeUnit.MINUTES.toMillis(30), WidgetRefresh.periodicRequest().workSpec.intervalDuration)
  }

  @Test
  fun `the read of a placed widget names that widget`() {
    assertEquals(21, WidgetRefresh.nowRequest(21).workSpec.input.getInt(RefreshWorker.PLACED, -1))
    assertEquals(-1, WidgetRefresh.periodicRequest().workSpec.input.getInt(RefreshWorker.PLACED, -1))
  }

  @Test
  fun `a language change on a phone without a widget does not start the half-hourly read`() {
    // Glance calls onUpdate on LOCALE_CHANGED with the ids of the widgets on the home screen: none on a phone without one.
    assertFalse(WidgetRefresh.startsRefresh(intArrayOf()))
    assertTrue(WidgetRefresh.startsRefresh(intArrayOf(21)))
  }

  @Test
  fun `a change is drawn at once while the app is not in front`() {
    val later = LaterWhileInFront()
    assertTrue(later.changed())
    later.cameToFront()
    assertFalse(later.away())
    assertTrue(later.changed())
  }

  @Test
  fun `the changes kept while the app is in front are drawn once when it goes`() {
    val later = LaterWhileInFront()
    later.cameToFront()
    assertFalse(later.changed())
    assertFalse(later.changed())
    assertFalse(later.changed())
    assertTrue(later.away())
    // Gone and back with nothing new: nothing to draw.
    later.cameToFront()
    assertFalse(later.away())
  }

  @Test
  fun `a change waits again after the app came back to the front`() {
    val later = LaterWhileInFront()
    later.cameToFront()
    assertFalse(later.changed())
    assertTrue(later.away())
    assertTrue(later.changed())
    later.cameToFront()
    assertFalse(later.changed())
    assertTrue(later.away())
  }

  @Test
  fun `two refreshes asking 155 ms apart draw the widgets once`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    var draws = 0
    val drawn = mutableListOf<Long>()
    launch { drawings.ask(null) { draws++; delay(150) }; drawn += currentTime }
    delay(155)
    launch { drawings.ask(null) { draws++; delay(150) }; drawn += currentTime }
    advanceUntilIdle()
    assertEquals(1, draws)
    // Both wait for the drawing that covers them.
    assertEquals(listOf(WidgetRefresh.SETTLE_MS + 150, WidgetRefresh.SETTLE_MS + 150), drawn)
  }

  @Test
  fun `the asks that come while a drawing is under way are drawn once after it`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    var draws = 0
    launch { drawings.ask(null) { draws++; delay(1_000) } }
    delay(WidgetRefresh.SETTLE_MS + 100)
    repeat(3) { launch { drawings.ask(null) { draws++; delay(1_000) } } }
    advanceUntilIdle()
    assertEquals(2, draws)
  }

  @Test
  fun `an ask after the drawing is drawn again`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    var draws = 0
    drawings.ask(null) { draws++ }
    drawings.ask(null) { draws++ }
    assertEquals(2, draws)
  }

  @Test
  fun `the asks of one place and of every widget close together draw every widget once`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    val drawn = mutableListOf<Set<String>?>()
    launch { drawings.ask(setOf("a")) { drawn += it } }
    delay(155)
    launch { drawings.ask(null) { drawn += it } }
    advanceUntilIdle()
    assertEquals(listOf<Set<String>?>(null), drawn)
  }

  @Test
  fun `the asks of two places close together draw the widgets of both once`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    val drawn = mutableListOf<Set<String>?>()
    launch { drawings.ask(setOf("a")) { drawn += it } }
    delay(155)
    launch { drawings.ask(setOf("b")) { drawn += it } }
    advanceUntilIdle()
    assertEquals(listOf<Set<String>?>(setOf("a", "b")), drawn)
  }

  @Test
  fun `the places of a drawing that failed are drawn with the next ask`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    val drawn = mutableListOf<Set<String>?>()
    try {
      drawings.ask(setOf("a")) { error("no drawing") }
    } catch (_: IllegalStateException) {
      // The widgets keep what they show.
    }
    drawings.ask(setOf("b")) { drawn += it }
    assertEquals(listOf<Set<String>?>(setOf("a", "b")), drawn)
  }
}
