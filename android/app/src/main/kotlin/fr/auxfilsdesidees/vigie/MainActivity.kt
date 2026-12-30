package fr.auxfilsdesidees.vigie

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import fr.auxfilsdesidees.vigie.crash.CrashReports
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.BundledMap
import fr.auxfilsdesidees.vigie.data.Hello
import fr.auxfilsdesidees.vigie.data.MapWarm
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.drawUnderBars
import fr.auxfilsdesidees.vigie.ui.theme.VigieTheme
import fr.auxfilsdesidees.vigie.widget.WidgetRefresh
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  /** The place a widget or a notification was touched for: the app opens on it (see [MainNavigation]). */
  private val placeAsked = MutableStateFlow<Asked?>(null)
  private val routeAlertAsked = MutableStateFlow<RouteAlertAsked?>(null)
  private val routeImportAsked = MutableStateFlow<RouteImportAsked?>(null)
  private val nextAskedId = AtomicLong(1L)

  /** A debug build only: the notification permission, then the token in the log (see [debugToken]). */
  private val askNotifications =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { debugToken() }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    // The words written in code follow the language of the resources (a change of language makes the screen again).
    Lang.sync(this)
    // The sky is dark in every theme of the charter's default: light system icons over it.
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
    )
    val baseUrl = localApi() ?: VigieRepository.BASE_URL
    val siteUrl = (if (debuggable()) localSite() else null) ?: VigieRepository.BASE_URL
    // « Ma position » of before becomes « Ici » before anything reads the places; its widgets follow it just after.
    AppData.adoptHere(this)
    PhoneBells.noteHere(this)
    lifecycleScope.launch { runCatching { WidgetRefresh.rekeyHere(this@MainActivity) } }
    // What the sea map shows first, read in the background once per install or update: the map opens with its pins.
    lifecycleScope.launch(Dispatchers.IO) { runCatching { MapWarm.once(this@MainActivity) } }
    if (savedInstanceState == null) {
      handleIncomingIntent(intent)
      if (debuggable()) PhoneBells.useLocalSite(this, localSite())
    }
    setContent {
      VigieTheme {
        MainNavigation(
          baseUrl = baseUrl,
          siteUrl = siteUrl,
          placeAsked = placeAsked,
          routeAlertAsked = routeAlertAsked,
          routeImportAsked = routeImportAsked,
        )
      }
    }
    drawUnderBars()
    // MapLibre made once the screen is idle after its first frame: the sea map opens without waiting for it.
    Looper.myQueue().addIdleHandler {
      runCatching { BundledMap.install(applicationContext) }
      false
    }
    if (savedInstanceState == null && debuggable() && intent?.getBooleanExtra(EXTRA_DEBUG_TOKEN, false) == true) {
      askDebugToken()
    }
  }

  /**
   * A debug build only, to try Firebase Cloud Messaging before the app has its own screen for it:
   * `adb shell am start -S -n fr.auxfilsdesidees.vigie/.MainActivity --ez vigie_debug_token true` asks the
   * notification permission, makes the two categories and writes the token in the log (tag `VigieNotify`).
   */
  private fun askDebugToken() {
    if (!VigieNotifications.available(this)) {
      Log.w(DEBUG_TAG, "No Firebase config in this build: no notifications")
      return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !VigieNotifications.allowed(this)) {
      askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      debugToken()
    }
  }

  private fun debugToken() {
    lifecycleScope.launch {
      VigieNotifications.makeChannels(this@MainActivity)
      runCatching { VigieNotifications.token(this@MainActivity) }
        .onSuccess { Log.d(DEBUG_TAG, "allowed=${VigieNotifications.allowed(this@MainActivity)} token=$it") }
        .onFailure { Log.w(DEBUG_TAG, "No token", it) }
    }
  }

  private fun debuggable(): Boolean = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

  /** The app's hello of the day, each time it comes to the front: one more phone in the site's count, not which. */
  override fun onStart() {
    super.onStart()
    lifecycleScope.launch { Hello.once(this@MainActivity, Hello.APP) }
  }

  /** The screen in front: the widgets are drawn when it goes, not after each read ([WidgetRefresh.afterChange]). */
  override fun onResume() {
    super.onResume()
    WidgetRefresh.cameToFront()
  }

  /** The screen goes (home, recent apps, back, another app): the widgets are drawn now if a read waited. Not for a rotation. */
  override fun onPause() {
    super.onPause()
    if (!isChangingConfigurations) WidgetRefresh.wentAway(this)
  }

  /** The app is no longer seen (not for a rotation): the question of the crash reports may come at its next opening. */
  override fun onStop() {
    super.onStop()
    if (!isChangingConfigurations) CrashReports.of(this).left()
  }

  /** A widget or a notification touched while the app is open: the same activity shows its place. */
  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  private fun handleIncomingIntent(intent: Intent?) {
    CrashReports.of(this).opened(CrashReports.plainOpening(intent))
    intent ?: return
    val id = nextAskedId.getAndIncrement()
    RouteIntentParser.parseRouteAlert(
      kind = intent.getStringExtra(VigieNotifications.EXTRA_KIND),
      target = intent.getStringExtra(VigieNotifications.EXTRA_TARGET),
      at = intent.getStringExtra(VigieNotifications.EXTRA_AT),
      offsetMin = intent.getStringExtra(VigieNotifications.EXTRA_OFFSET_MIN),
      id = id,
    )?.let {
      routeAlertAsked.value = it
      return
    }
    RouteIntentParser.parseRouteImport(
      action = intent.action,
      mimeType = intent.type,
      dataUriString = intent.data?.toString(),
      extraText = intent.getStringExtra(Intent.EXTRA_TEXT),
      id = id,
    )?.let {
      routeImportAsked.value = it
      return
    }
    asked(intent)?.let { placeAsked.value = it }
  }

  /**
   * The place asked by the launch: a widget's key, or the point of a notification's place (its `data.place`, which
   * Android puts in the extras when it shows the message itself): its warnings for a bell, its Détails for an alert of the
   * rain, the gusts or the hail (`data.kind`). A place no longer followed: none. A slot or the snow name their spot or area (`data.target`): the place
   * that shows it ([Bells.slotPlaceOf], [Bells.snowPlaceOf]), else « Mes alertes ». The aurora opens « Mes alertes »: the app
   * has no page of the aurora yet.
   */
  private fun asked(intent: Intent?): Asked? {
    intent ?: return null
    val widgetDest = intent.getStringExtra(EXTRA_WIDGET_DEST)
    val widgetPlace = intent.getStringExtra(EXTRA_PLACE)
    if (widgetDest != null || widgetPlace != null) {
      val routeId = intent.getStringExtra(EXTRA_ROUTE_ID)?.takeIf { it.isNotBlank() }
      val routeDir = intent.getStringExtra(EXTRA_ROUTE_DIRECTION)?.let(RouteDirection::of)
      return Asked(
        key = widgetPlace,
        warnings = widgetDest == DEST_WARNINGS,
        rain = widgetDest == DEST_RAIN,
        hours = widgetDest == DEST_HOURS,
        beaches = widgetDest == DEST_BEACHES,
        mountain = widgetDest == DEST_MOUNTAIN,
        map = widgetDest == DEST_MAP,
        route = widgetDest == DEST_ROUTES,
        routeId = routeId,
        routeDirection = routeDir,
        alerts = widgetDest == DEST_ALERTS,
        fromNotification = false,
        id = nextAskedId.getAndIncrement(),
      )
    }
    val kind = intent.getStringExtra(VigieNotifications.EXTRA_KIND)
    val target = intent.getStringExtra(VigieNotifications.EXTRA_TARGET)
    if (target != null && (kind == Bells.ACTIVITY_SLOT || kind == Bells.FRESH_SNOW)) {
      val choices = AppData.places(this).load()
      return if (kind == Bells.ACTIVITY_SLOT) {
        Bells.slotPlaceOf(choices, target)?.let { Asked(it.key, spot = target, fromNotification = true, id = nextAskedId.getAndIncrement()) }
          ?: Asked(null, alerts = true, fromNotification = true, id = nextAskedId.getAndIncrement())
      } else {
        Bells.snowPlaceOf(choices, target, NearbyBoard.SKI_KM)?.let { Asked(it.key, area = target, fromNotification = true, id = nextAskedId.getAndIncrement()) }
          ?: Asked(null, alerts = true, fromNotification = true, id = nextAskedId.getAndIncrement())
      }
    }
    if (kind == Bells.AURORA_VISIBLE) return Asked(null, alerts = true, fromNotification = true, id = nextAskedId.getAndIncrement())
    val point = intent.getStringExtra(VigieNotifications.EXTRA_POINT) ?: return null
    // The rain, the gusts and the hail open the Détails of their place; a bell, its warnings.
    val rain = Bells.onPlace(kind)
    val choices = AppData.places(this).load()
    val place = if (rain) Bells.rainPlaceOf(choices, point, kind ?: Bells.RAIN_SOON) else Bells.placeOf(choices, point)
    return place?.let { Asked(it.key, warnings = !rain, rain = rain, fromNotification = true, id = nextAskedId.getAndIncrement()) }
  }

  /**
   * A debug build only, for trying the bells against a local site: `adb reverse tcp:4174 tcp:4174`, then
   * `--es vigie_site_url http://127.0.0.1:4174`. The bells go there until the next start without the extra.
   */
  private fun localSite(): String? = intent?.getStringExtra(EXTRA_SITE_URL)?.trimEnd('/')?.takeIf { LOOPBACK.matches(it) }

  /**
   * A debug build only, for trying an API that is not deployed yet: `adb reverse tcp:8080 tcp:8080`, then
   * `adb shell am start -n fr.auxfilsdesidees.vigie/.MainActivity --es vigie_base_url http://127.0.0.1:8080`.
   * The loopback address alone is accepted; a release build ignores the extra.
   */
  private fun localApi(): String? {
    if (!debuggable()) return null
    val url = intent?.getStringExtra(EXTRA_BASE_URL) ?: return null
    return url.trimEnd('/').takeIf { LOOPBACK.matches(it) }
  }

  companion object {
    const val EXTRA_BASE_URL = "vigie_base_url"
    const val EXTRA_SITE_URL = "vigie_site_url"
    const val EXTRA_DEBUG_TOKEN = "vigie_debug_token"
    private const val DEBUG_TAG = "VigieNotify"

    /** The key of a followed place ([fr.auxfilsdesidees.vigie.data.FollowedPlace.key]) to show at once. */
    const val EXTRA_PLACE = "vigie_place"

    /** Optional widget deep-link destination inside Vigie (rain, warnings, hours, beaches, mountain, routes, map, alerts). */
    const val EXTRA_WIDGET_DEST = "vigie_widget_dest"
    const val EXTRA_ROUTE_ID = "vigie_widget_route_id"
    const val EXTRA_ROUTE_DIRECTION = "vigie_widget_route_direction"

    const val DEST_RAIN = "rain"
    const val DEST_WARNINGS = "warnings"
    const val DEST_HOURS = "hours"
    const val DEST_BEACHES = "beaches"
    const val DEST_MOUNTAIN = "mountain"
    const val DEST_ROUTES = "routes"
    const val DEST_MAP = "map"
    const val DEST_ALERTS = "alerts"

    private val LOOPBACK = Regex("""http://(127\.0\.0\.1|localhost):\d{2,5}""")
  }
}
