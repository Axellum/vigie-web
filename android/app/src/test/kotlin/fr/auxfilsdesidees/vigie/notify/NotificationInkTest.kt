package fr.auxfilsdesidees.vigie.notify

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The colour of a notification: a red alert is red, whether the app is open (it shows it) or closed (Android does). */
class NotificationInkTest {
  @Test
  fun `a warning has the colour the server gives it, a red one is red without it`() {
    assertEquals(0xFFF57C00.toInt(), VigieNotifications.inkOf("#F57C00", VigieNotifications.CHANNEL_ALERTS))
    assertEquals(0xFFE53935.toInt(), VigieNotifications.inkOf("#e53935", VigieNotifications.CHANNEL_RED))
    assertEquals("a server that gives no colour yet", VigieNotifications.RED, VigieNotifications.inkOf(null, VigieNotifications.CHANNEL_RED))
    assertEquals(VigieNotifications.ACCENT, VigieNotifications.inkOf(null, VigieNotifications.CHANNEL_ALERTS))
    assertEquals(VigieNotifications.ACCENT, VigieNotifications.inkOf(null, null))
    for (odd in listOf("", "red", "#fff", "#12345678", "E53935", "#-12345")) assertEquals(odd, VigieNotifications.RED, VigieNotifications.inkOf(odd, VigieNotifications.CHANNEL_RED))
  }

  @Test
  fun `the manifest gives no colour to a message without one`() {
    val res = File(System.getProperty("vigie.res") ?: "src/main/res")
    assertFalse(File(res.parentFile, "AndroidManifest.xml").readText().contains("default_notification_color"))
  }
}
