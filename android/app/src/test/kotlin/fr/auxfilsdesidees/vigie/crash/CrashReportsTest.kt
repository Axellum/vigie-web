package fr.auxfilsdesidees.vigie.crash

import android.content.Intent
import fr.auxfilsdesidees.vigie.MainActivity
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The consent to the crash reports: nothing leaves without a yes, the question comes once, a no stops everything at once. */
@OptIn(ExperimentalCoroutinesApi::class)
class CrashReportsTest {
  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  /** Crashlytics as its code works: reports left by a crash go away when they are deleted, or leave when it is enabled. */
  private class FakeTool(override var enabled: Boolean, var left: Int = 0, var queued: Int = 0) : CrashTool {
    val done = mutableListOf<String>()
    var sent = 0
    var checked = CompletableDeferred(Unit)

    override fun enable(on: Boolean) {
      done += if (on) "on" else "off"
      enabled = on
      if (on) {
        sent += left
        left = 0
      }
    }

    override suspend fun deleteLeft(): Boolean {
      checked.await()
      done += "delete"
      left = 0
      return true
    }

    override fun emptyQueue() {
      done += "queue"
      queued = 0
    }
  }

  private val kept = Memory()

  /** A start of the app on this phone. */
  private fun TestScope.app(tool: CrashTool?): CrashReports =
    CrashReports(kept, tool, backgroundScope).also {
      it.start()
      runCurrent()
    }

  @Test
  fun `before an answer nothing is enabled, and what an earlier crash left is deleted`() = runTest {
    val tool = FakeTool(enabled = false, left = 2)
    val crash = app(tool)
    assertEquals(CrashAnswer.Unasked, crash.answer.value)
    assertFalse(tool.enabled)
    assertEquals(0, tool.left)
    assertEquals(0, tool.sent)
  }

  @Test
  fun `the answer is kept from one start to the next`() = runTest {
    for ((yes, answer) in listOf(true to CrashAnswer.Yes, false to CrashAnswer.No)) {
      kept.map.clear()
      val first = app(FakeTool(enabled = false))
      first.answer(yes)
      runCurrent()
      val tool = FakeTool(enabled = yes)
      val second = app(tool)
      assertEquals(answer, second.answer.value)
      assertEquals(yes, tool.enabled)
      second.askOnce()
      assertFalse("asked again after $answer", second.asking.value)
    }
  }

  @Test
  fun `updated from a version that sent without asking, the phone stops sending and is asked once`() = runTest {
    val tool = FakeTool(enabled = true, left = 1)
    val crash = app(tool)
    assertFalse(tool.enabled)
    assertEquals(0, tool.sent)
    crash.askOnce()
    assertTrue(crash.asking.value)
    crash.close()
    val next = app(FakeTool(enabled = false))
    next.askOnce()
    assertFalse(next.asking.value)
  }

  @Test
  fun `a yes deletes what was left before it enables anything`() = runTest {
    val tool = FakeTool(enabled = false)
    val crash = app(tool)
    tool.left = 3
    tool.done.clear()
    crash.answer(true)
    runCurrent()
    assertEquals(listOf("delete", "on"), tool.done)
    assertEquals("a crash from before the yes left the phone", 0, tool.sent)
    assertTrue(tool.enabled)
  }

  @Test
  fun `a yes enables nothing while what was left cannot be deleted`() = runTest {
    val tool = FakeTool(enabled = false, left = 1).apply { checked = CompletableDeferred() }
    val crash = app(tool)
    crash.answer(true)
    runCurrent()
    assertEquals(CrashAnswer.Yes, crash.answer.value)
    assertFalse(tool.enabled)
    tool.checked.complete(Unit)
    runCurrent()
    assertTrue(tool.enabled)
    assertEquals(0, tool.sent)
  }

  @Test
  fun `a yes cut short by the end of the app is finished at the next start, still in that order`() = runTest {
    app(FakeTool(enabled = false).apply { checked = CompletableDeferred() }).answer(true)
    val tool = FakeTool(enabled = false, left = 1)
    app(tool)
    assertEquals(listOf("delete", "on"), tool.done)
    assertEquals(0, tool.sent)
  }

  @Test
  fun `a no after a yes stops at once, and empties what was waiting to leave`() = runTest {
    app(FakeTool(enabled = false)).answer(true)
    val tool = FakeTool(enabled = true, queued = 2)
    val crash = app(tool)
    assertTrue(tool.enabled)
    crash.answer(false)
    assertFalse("the no waited for something", tool.enabled)
    assertEquals(CrashAnswer.No, crash.answer.value)
    tool.left = 1
    runCurrent()
    assertEquals(0, tool.queued)
    assertEquals(0, tool.left)
    assertEquals(0, tool.sent)
  }

  @Test
  fun `a no given while the yes is still at work wins`() = runTest {
    val tool = FakeTool(enabled = false).apply { checked = CompletableDeferred() }
    val crash = app(tool)
    crash.answer(true)
    runCurrent()
    crash.answer(false)
    tool.checked.complete(Unit)
    runCurrent()
    assertFalse(tool.enabled)
    assertFalse("on" in tool.done)
  }

  @Test
  fun `the question comes once, and closed without an answer it sends nothing`() = runTest {
    val tool = FakeTool(enabled = false)
    val crash = app(tool)
    crash.askOnce()
    assertTrue(crash.asking.value)
    crash.close()
    runCurrent()
    assertFalse(crash.asking.value)
    assertEquals(CrashAnswer.Closed, crash.answer.value)
    crash.left()
    crash.askOnce()
    assertFalse(crash.asking.value)
    assertFalse(tool.enabled)
  }

  @Test
  fun `the app ended with the question on the screen does not ask again`() = runTest {
    app(FakeTool(enabled = false)).askOnce()
    val next = app(FakeTool(enabled = false))
    next.askOnce()
    assertEquals(CrashAnswer.Closed, next.answer.value)
    assertFalse(next.asking.value)
  }

  @Test
  fun `opened for an alert or by a widget the app does not ask, the next opening does`() = runTest {
    val crash = app(FakeTool(enabled = false))
    crash.opened(plain = false)
    crash.askOnce()
    assertFalse(crash.asking.value)
    assertEquals(CrashAnswer.Unasked, crash.answer.value)
    crash.left()
    crash.askOnce()
    assertTrue(crash.asking.value)
  }

  @Test
  fun `an alert touched while the question is there takes its place, and the question comes back later`() = runTest {
    val crash = app(FakeTool(enabled = false))
    crash.askOnce()
    assertTrue(crash.asking.value)
    crash.opened(plain = false)
    assertFalse(crash.asking.value)
    crash.askOnce()
    assertFalse(crash.asking.value)
    crash.left()
    crash.askOnce()
    assertTrue(crash.asking.value)
  }

  @Test
  fun `an answer given in the settings first leaves nothing to ask`() = runTest {
    val crash = app(FakeTool(enabled = false))
    crash.opened(plain = false)
    crash.answer(false)
    crash.left()
    crash.askOnce()
    assertFalse(crash.asking.value)
  }

  @Test
  fun `a build with nothing to send never asks`() = runTest {
    val crash = app(null)
    assertFalse(crash.offered)
    crash.askOnce()
    assertFalse(crash.asking.value)
    assertEquals(CrashAnswer.Unasked, crash.answer.value)
  }

  @Test
  fun `only the app's own icon is a plain opening`() {
    val main = Intent.ACTION_MAIN
    assertTrue(CrashReports.plainOpening(main, null, emptySet()))
    assertTrue("an extra of the launcher's own", CrashReports.plainOpening(main, null, setOf("profile")))
    // A notification the app writes, and one Android shows by itself: the launcher's intent with the message in its extras.
    val message = setOf(VigieNotifications.EXTRA_KIND, VigieNotifications.EXTRA_POINT, VigieNotifications.EXTRA_TARGET, VigieNotifications.EXTRA_TAG, VigieNotifications.EXTRA_URL)
    for (extra in message + "google.message_id") assertFalse(extra, CrashReports.plainOpening(main, null, setOf(extra)))
    for (extra in setOf(MainActivity.EXTRA_PLACE, MainActivity.EXTRA_WIDGET_DEST)) assertFalse(extra, CrashReports.plainOpening(null, null, setOf(extra)))
    assertFalse(CrashReports.plainOpening(null, "vigie-widget://rain/ici", emptySet()))
    assertFalse(CrashReports.plainOpening(Intent.ACTION_VIEW, "geo:43.66,-1.4", emptySet()))
    assertFalse(CrashReports.plainOpening(Intent.ACTION_SEND, null, setOf(Intent.EXTRA_TEXT)))
  }
}
