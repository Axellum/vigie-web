package fr.auxfilsdesidees.vigie.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.ui.platform.UriHandler
import androidx.core.net.toUri
import java.net.URI
import java.net.URISyntaxException

/**
 * Validates and normalizes an external HTTPS URI so untrusted links from API or CAP feeds cannot launch
 * `http:`, `javascript:`, `file:`, `content:`, `intent:`, or credentialed phishing URLs.
 */
internal fun safeHttpsUri(raw: String): String? {
  if (raw.isEmpty() || raw != raw.trim()) return null
  val uri =
    try {
      URI(raw)
    } catch (_: URISyntaxException) {
      return null
    }
  if (!uri.isAbsolute || uri.isOpaque) return null
  if (!uri.scheme.equals("https", ignoreCase = true)) return null
  if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
  val sep = raw.indexOf("://")
  if (sep <= 0) return null
  return "https://" + raw.substring(sep + 3)
}

fun isSafeHttpsUri(raw: String): Boolean = safeHttpsUri(raw) != null

/** Validates a local debug loopback HTTP URL (`http://127.0.0.1:<port>` or `http://localhost:<port>`). */
internal fun safeLoopbackHttpUri(raw: String): String? {
  if (raw.isEmpty() || raw != raw.trim()) return null
  val uri =
    try {
      URI(raw)
    } catch (_: URISyntaxException) {
      return null
    }
  if (!uri.isAbsolute || uri.isOpaque) return null
  if (!uri.scheme.equals("http", ignoreCase = true)) return null
  if (uri.rawUserInfo != null) return null
  if (uri.host != "127.0.0.1" && uri.host != "localhost") return null
  if (uri.port !in 1..65535) return null
  val sep = raw.indexOf("://")
  if (sep <= 0) return null
  return "http://" + raw.substring(sep + 3)
}

internal fun isLoopbackHttpUri(raw: String): Boolean = safeLoopbackHttpUri(raw) != null

/** Opens [raw] via Compose [handler] only if it is a valid `https://` URI; returns whether opening succeeded. */
fun openHttpsUri(handler: UriHandler, raw: String): Boolean {
  val safe = safeHttpsUri(raw) ?: return false
  return try {
    handler.openUri(safe)
    true
  } catch (_: ActivityNotFoundException) {
    false
  } catch (_: IllegalArgumentException) {
    false
  } catch (_: SecurityException) {
    false
  }
}

/**
 * Opens [raw] in an external browser via `ACTION_VIEW` when it is a safe `https://` URI, or a loopback `http://`
 * URI if [allowDebugLoopback] is true (debuggable builds only).
 */
fun openExternalUri(context: Context, raw: String, allowDebugLoopback: Boolean = false): Boolean {
  val safe = safeHttpsUri(raw) ?: if (allowDebugLoopback) safeLoopbackHttpUri(raw) else null
  if (safe == null) return false
  return try {
    context.startActivity(Intent(Intent.ACTION_VIEW, safe.toUri()))
    true
  } catch (_: ActivityNotFoundException) {
    false
  } catch (_: IllegalArgumentException) {
    false
  } catch (_: SecurityException) {
    false
  }
}
