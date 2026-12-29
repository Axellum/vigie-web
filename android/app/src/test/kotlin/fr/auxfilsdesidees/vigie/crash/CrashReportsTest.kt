package fr.auxfilsdesidees.vigie.crash

import android.content.Intent
import fr.auxfilsdesidees.vigie.MainActivity
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The consent to the crash reports: nothing leaves without a yes, the question comes once, a no stops everything at once. */
@OptIn(ExperimentalCoroutinesApi::class)
class CrashReportsTest {
  @get:Rule val temp = TemporaryFolder()

  private val phone by lazy { CrashPhone(temp.root) }
  private val kept = object : KeyValue {
    override fun read(key: String) = phone.answer.takeIf { key == "answer" }

    override fun write(key: String, value: String) {
      phone.answer = value.takeIf { key == "answer" }
    }
  }

  /** Crashlytics as its code works: it starts as it remembers, and turning it on sends the reports it finds. */
  private inner class FakeTool : CrashTool {
    override var enabled = phone.remembered ?: false
      private set

    var sent = 0

    override fun enable(on: Boolean) {
      enabled = on
      phone.remembered = on
      if (on) sent += left()
    }
  }

  private fun left() = phone.reports.count { it.exists() }

  /** A start of the app on this phone, from its first call: what goes before Firebase starts, then the library, then the rest. */
  private fun TestScope.start(): Pair<CrashReports, FakeTool> {
    CrashReports.beforeFirebase(phone)
    val tool = FakeTool()
    return app(tool) to tool
  }

  private fun TestScope.app(tool: CrashTool?): CrashReports =
    CrashReports(kept, tool, phone.files, backgroundScope).also {
      it.start()
      runCurrent()
    }

  @Test
  fun `before an answer nothing is enabled, and what an earlier crash left is deleted`() = runTest {
    phone.fill()
    val (crash, tool) = start()
    assertEquals(CrashAnswer.Unasked, crash.answer.value)
    assertFalse(tool.enabled)
    assertEquals(0, left())
    assertEquals(0, tool.sent)
  }

  @Test
  fun `the answer is kept from one start to the next`() = runTest {
    for ((yes, answer) in listOf(true to CrashAnswer.Yes, false to CrashAnswer.No)) {
      phone.answer = null
      start().first.answer(yes)
      runCurrent()
      val (second, tool) = start()
      assertEquals(answer, second.answer.value)
      assertEquals(yes, tool.enabled)
      second.askOnce()
      assertFalse("asked again after $answer", second.asking.value)
    }
  }

  @Test
  fun `updated from version 50, which sent without asking, the phone sends nothing more and is asked once`() = runTest {
    // Version 50 never wrote Crashlytics' own setting: its manifest said yes, the one of now says no.
    phone.fill()
    assertEquals(null, phone.remembered)
    val (crash, tool) = start()
    assertFalse(tool.enabled)
    assertEquals(0, left())
    assertFalse("what waited for the network is still there", phone.queue.any { it.exists() })
    crash.askOnce()
    assertTrue(crash.asking.value)
    crash.close()
    val (next, after) = start()
    next.askOnce()
    assertFalse(next.asking.value)
    assertEquals(0, tool.sent + after.sent)
  }

  @Test
  fun `a yes deletes what was left before it enables anything`() = runTest {
    val (crash, tool) = start()
    phone.fill()
    crash.answer(true)
    runCurrent()
    assertEquals("a crash from before the yes left the phone", 0, tool.sent)
    assertEquals(0, left())
    assertTrue(tool.enabled)
  }

  @Test
  fun `a yes enables nothing while what was left cannot be deleted`() = runTest {
    val (crash, tool) = start()
    phone.fill()
    val report = phone.reports.first()
    // Windows keeps a file that is open, Linux one whose folder is read only.
    report.inputStream().use {
      report.parentFile!!.setWritable(false)
      crash.answer(true)
      runCurrent()
      report.parentFile!!.setWritable(true)
    }
    assertEquals(CrashAnswer.Yes, crash.answer.value)
    assertTrue(report.exists())
    assertFalse(tool.enabled)
    assertEquals(0, tool.sent)
    // The next start finishes it, still in that order.
    val (_, next) = start()
    assertTrue(next.enabled)
    assertEquals(0, next.sent)
  }

  @Test
  fun `a yes cut short by the end of the app is finished at the next start, still in that order`() = runTest {
    val (crash, tool) = start()
    phone.fill()
    crash.answer(true)
    assertFalse("the app ends here", tool.enabled)
    val (_, next) = start()
    assertTrue(next.enabled)
    assertEquals(0, next.sent)
    assertEquals(0, left())
  }

  @Test
  fun `a no after a yes stops at once, and empties what was waiting to leave`() = runTest {
    phone.answer = "yes"
    phone.remembered = true
    phone.fill()
    val (crash, tool) = start()
    assertTrue(tool.enabled)
    crash.answer(false)
    assertFalse("the no waited for something", tool.enabled)
    assertEquals(CrashAnswer.No, crash.answer.value)
    runCurrent()
    assertEquals(0, left())
    assertEquals(CrashFiles.QUEUE_TABLES.map { "DELETE FROM $it" }, phone.emptied)
    assertEquals(0, tool.sent)
  }

  @Test
  fun `a no cut short by the end of the app holds at the next start`() = runTest {
    phone.answer = "yes"
    phone.remembered = true
    phone.fill()
    start()
    // The answer is written first; the app ends before the library is told.
    phone.answer = "no"
    val (_, tool) = start()
    assertFalse("the library started on, after a no", tool.enabled)
    assertEquals(0, left())
  }

  @Test
  fun `yes, no, then yes in the same opening is on again, and sends nothing from before`() = runTest {
    phone.answer = "yes"
    phone.remembered = true
    val (crash, tool) = start()
    crash.answer(false)
    runCurrent()
    phone.fill()
    crash.answer(true)
    runCurrent()
    assertTrue(tool.enabled)
    assertEquals(0, tool.sent)
  }

  @Test
  fun `a no given while the yes is still at work wins`() = runTest {
    val (crash, tool) = start()
    crash.answer(true)
    crash.answer(false)
    runCurrent()
    assertFalse(tool.enabled)
  }

  @Test
  fun `the question comes once, and closed without an answer it sends nothing`() = runTest {
    val tool = FakeTool()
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
    app(FakeTool()).askOnce()
    val next = app(FakeTool())
    next.askOnce()
    assertEquals(CrashAnswer.Closed, next.answer.value)
    assertFalse(next.asking.value)
  }

  @Test
  fun `opened for an alert or by a widget the app does not ask, the next opening does`() = runTest {
    val crash = app(FakeTool())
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
    val crash = app(FakeTool())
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
    val crash = app(FakeTool())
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
