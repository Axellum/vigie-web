package fr.auxfilsdesidees.vigie.data

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.core.content.edit
import fr.auxfilsdesidees.vigie.notify.Answer
import fr.auxfilsdesidees.vigie.notify.BellServer
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * How many phones use the app, without saying which: once a UTC day for each surface (the app opened, the widgets
 * refreshed), a hello to the site with the platform, the app's version and the surface, and nothing else: no token, no
 * secret, no place. The site adds one to that day's count (its privacy page says so). The day is marked once the site
 * has answered; a hello that failed is tried again at the next opening or refresh. The day is counted in whole days since
 * 1970 (UTC), without java.time: Android 7 (API 24 and 25) has no java.time, and the hello runs at every opening.
 */
class Hello(
  private val prefs: KeyValue,
  private val siteUrl: String,
  private val version: String,
  private val send: suspend (method: String, url: String, secret: String?, body: String?) -> Answer =
    { method, url, secret, body -> BellServer.http(method, url, secret, body) },
  private val today: () -> Long = { utcDay(System.currentTimeMillis()) },
) {
  /** Says hello for [surface] ([APP] or [WIDGET]) unless it was said today; true when the site counted it now. */
  suspend fun say(surface: String): Boolean {
    val key = "$KEY_DAY$surface"
    val day = today().toString()
    if (prefs.read(key) == day) return false
    val body =
      buildJsonObject {
          put("platform", "android")
          put("version", version)
          put("surface", surface)
        }
        .toString()
    val status = send("POST", "${siteUrl.trimEnd('/')}/account/app/hello", null, body).status
    // Counted, or refused for good by this site (one from before the count answers 404): not again today. A server
    // that failed or a full share of its address (429): tried again next time.
    if (status in 200..299 || (status in 400..499 && status != 429)) prefs.write(key, day)
    return status in 200..299
  }

  companion object {
    const val APP = "app"
    const val WIDGET = "widget"
    private const val PREFS = "hello"
    private const val KEY_DAY = "said_"
    private const val DAY_MS = 86_400_000L

    /** The UTC day of [epochMs], in days since 1970-01-01. */
    internal fun utcDay(epochMs: Long): Long = Math.floorDiv(epochMs, DAY_MS)

    /** The app's version as the site counts it: a debug or bench build says so, so it never passes for a phone. */
    internal fun version(name: String?, debuggable: Boolean, packageName: String): String {
      val base = name?.takeIf { it.isNotBlank() } ?: "0"
      return when {
        debuggable -> "$base-debug"
        packageName.endsWith(".bench") -> "$base-bench"
        else -> base
      }
    }

    /** Says hello for [surface] if it was not said today; never throws (no network: tried again next time). */
    suspend fun once(context: Context, surface: String) {
      try {
        val app = context.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val prefs =
          object : KeyValue {
            override fun read(key: String): String? = p.getString(key, null)

            override fun write(key: String, value: String) = p.edit { putString(key, value) }
          }
        @Suppress("DEPRECATION") val name = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        val debuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        Hello(prefs, PhoneBells.siteUrl(app), version(name, debuggable, app.packageName)).say(surface)
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        // No network or no site: the hello waits for the next opening or refresh.
      }
    }
  }
}
