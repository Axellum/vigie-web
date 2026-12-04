package fr.auxfilsdesidees.vigie.ui

import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeUriTest {
  private class FakeUriHandler(private val failure: RuntimeException? = null) : UriHandler {
    val opened = mutableListOf<String>()

    override fun openUri(uri: String) {
      failure?.let { throw it }
      opened += uri
    }
  }

  @Test
  fun `safeHttpsUri accepts valid https links and normalizes scheme casing`() {
    assertEquals(
      "https://www.meteofrance.fr/vigilance?zone=29&q=a%20b#top",
      safeHttpsUri("https://www.meteofrance.fr/vigilance?zone=29&q=a%20b#top"),
    )
    assertEquals("https://Example.COM/Path", safeHttpsUri("HTTPS://Example.COM/Path"))
    assertTrue(isSafeHttpsUri("https://www.georisques.gouv.fr/rapport"))
  }

  @Test
  fun `safeHttpsUri rejects unsafe, opaque, credentialed, or malformed links`() {
    val rejected =
      listOf(
        "http://example.com",
        "javascript:alert(1)",
        "file:///etc/passwd",
        "content://com.example.provider/item",
        "intent://scan/#Intent;scheme=zxing;end",
        "mailto:test@example.com",
        "tel:+33123456789",
        "https:opaque",
        "https:///nohost",
        "https://user:pass@evil.com",
        "",
        "   ",
        " https://example.com",
        "https://example.com ",
        "not a uri",
      )
    for (raw in rejected) {
      assertNull("expected null for $raw", safeHttpsUri(raw))
      assertFalse("expected false for $raw", isSafeHttpsUri(raw))
    }
  }

  @Test
  fun `openHttpsUri opens normalized https uri and handles rejections or handler errors`() {
    val okHandler = FakeUriHandler()
    assertTrue(openHttpsUri(okHandler, "HTTPS://example.com/bulletin"))
    assertEquals(listOf("https://example.com/bulletin"), okHandler.opened)

    assertFalse(openHttpsUri(okHandler, "http://example.com/bulletin"))
    assertFalse(openHttpsUri(okHandler, "javascript:alert(1)"))
    assertEquals(1, okHandler.opened.size)

    assertFalse(openHttpsUri(FakeUriHandler(ActivityNotFoundException("none")), "https://example.com"))
    assertFalse(openHttpsUri(FakeUriHandler(IllegalArgumentException("bad")), "https://example.com"))
    assertFalse(openHttpsUri(FakeUriHandler(SecurityException("denied")), "https://example.com"))
  }

  @Test
  fun `isLoopbackHttpUri only accepts loopback hosts with explicit port`() {
    assertTrue(isLoopbackHttpUri("http://127.0.0.1:4174/account#link=abc"))
    assertTrue(isLoopbackHttpUri("http://localhost:8080"))
    assertEquals("http://localhost:8080/page", safeLoopbackHttpUri("HTTP://localhost:8080/page"))

    assertFalse(isLoopbackHttpUri("http://127.0.0.2:4174"))
    assertFalse(isLoopbackHttpUri("http://example.com:4174"))
    assertFalse(isLoopbackHttpUri("http://127.0.0.1"))
    assertFalse(isLoopbackHttpUri("http://user@127.0.0.1:4174"))
    assertFalse(isLoopbackHttpUri("https://127.0.0.1:4174"))
  }
}
