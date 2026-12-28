package fr.auxfilsdesidees.vigie.widget

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Vigil
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard

/**
 * Priority "At a Glance" status line computed purely from cached place weather, official warnings,
 * rain nowcast, and active pre-departure routes. Zero extra network call; tested on the JVM.
 */
object WidgetFlash {
  enum class Kind {
    WarningHigh,
    RainSoon,
    RouteSoon,
    WarningLow,
    GustsOrSeason,
    Stale,
    Calm,
  }

  /** Where tapping the flash banner navigates inside Vigie. */
  enum class Tap {
    Warnings,
    RainDetails,
    Route,
    PlaceHome,
  }

  data class Item(
    val kind: Kind,
    val title: String,
    val detail: String? = null,
    val badge: String? = null,
    /** Semantic tone key resolved via [WidgetColors.tone] (`red`, `orange`, `yellow`, `rain`, `green`, `route`, `neutral`). */
    val tone: String,
    val tap: Tap,
    val routeId: String? = null,
    val routeDirection: RouteDirection? = null,
    val showRainBars: Boolean = false,
  ) {
    /** Single-line summary for compact 4×1 layouts. */
    val singleLine: String
      get() =
        if (detail.isNullOrBlank()) title
        else "$title · $detail"
  }

  /** The words of the YELLOW warning in force (« Vent jaune »), or null. */
  private fun yellow(w: WidgetModel.Warnings): String? = if (w.level == "YELLOW") BoardWidget.pill(w) else null

  /** The YELLOW warning in force when the rain or a route came before it in [pick]: said beside them, never left out. */
  fun warningBeside(flash: Item, view: BoardWidget.View): String? =
    if (flash.kind == Kind.RainSoon || flash.kind == Kind.RouteSoon) yellow(view.warnings) else null

  /**
   * Picks the single most relevant status item right now, ordered by urgency:
   * 1. High official warning (RED / ORANGE)
   * 2. Rain within the hour (PIAF 5-min nowcast)
   * 3. Upcoming saved route inside its pre-departure window
   * 4. Yellow official warning (also said beside the rain and the route: [warningBeside])
   * 5. Strong gusts (>= 60 km/h) or active seasonal alert (avalanche, pollen, drought)
   * 6. Stale offline copy
   * 7. Calm summary (dry spell or quiet warning status)
   */
  fun pick(
    view: BoardWidget.View,
    activeRoute: Pair<SavedRoute, RouteSchedule>? = null,
    french: Boolean = !Lang.en,
  ): Item {
    val level = view.warnings.level
    val pill = BoardWidget.pill(view.warnings)
    val yellow = yellow(view.warnings)

    // 1. Official ORANGE or RED warning always comes first.
    if (pill != null && (level == "RED" || level == "ORANGE")) {
      return Item(
        kind = Kind.WarningHigh,
        title = pill,
        detail = view.warnings.until,
        badge = if (level == "RED") (if (french) "Rouge" else "Red") else (if (french) "Orange" else "Orange"),
        tone = if (level == "RED") "red" else "orange",
        tap = Tap.Warnings,
      )
    }

    // 2. Rain expected or ongoing within the next hour (fresh read only: an old copy never announces a rain here).
    val rain = view.rain
    val wetNowcast = view.age == null && !HomeBoard.nowcastStale(view.point, view.now) && rain != null && rain.bars.any { it.r > 0.0 }
    if (wetNowcast) {
      return Item(
        kind = Kind.RainSoon,
        title = view.sayHead,
        detail = view.saySub.takeIf { it.isNotBlank() },
        badge = null,
        tone = "rain",
        tap = Tap.RainDetails,
        showRainBars = true,
      )
    }

    // 3. Regular saved route inside its pre-departure lead window.
    if (activeRoute != null) return route(activeRoute, french)

    // 4. Official YELLOW warning.
    if (yellow != null) {
      return Item(
        kind = Kind.WarningLow,
        title = yellow,
        detail = view.warnings.until,
        badge = if (french) "Jaune" else "Yellow",
        tone = "yellow",
        tap = Tap.Warnings,
      )
    }

    // 5. Strong upcoming gusts or non-neutral seasonal alert (avalanche, drought, pollen).
    gustsOrSeason(view, french)?.let { return it }

    // 6. Stale offline copy: show age honestly, and the rain it still knows of.
    if (view.age != null) {
      return Item(
        kind = Kind.Stale,
        title = view.age,
        // The rain the copy still knows of, never as an alert.
        detail = view.sayHead,
        badge = null,
        tone = "yellow",
        tap = Tap.PlaceHome,
      )
    }

    // 7. Calm weather: dry spell or quiet status.
    val dryTitle =
      listOf(view.sayHead, view.saySub).filter { it.isNotBlank() }.joinToString(" ").ifBlank {
        if (french) "Temps calme" else "Quiet weather"
      }
    val quietBadge =
      when (view.warnings.state) {
        Vigil.State.None -> if (french) "Aucune vig." else "No warning"
        else -> null
      }
    return Item(
      kind = Kind.Calm,
      title = dryTitle,
      detail = null,
      badge = quietBadge,
      tone = if (view.warnings.state == Vigil.State.None) "green" else "neutral",
      tap = Tap.PlaceHome,
    )
  }

  /** The route [active] about to leave, inside its pre-departure window. */
  fun route(active: Pair<SavedRoute, RouteSchedule>, french: Boolean = !Lang.en): Item {
    val (route, schedule) = active
    val mode =
      when (route.profile) {
        RouteProfile.BIKE -> if (french) "Vélo" else "Bike"
        RouteProfile.FOOT -> if (french) "Rando" else "Hike"
        RouteProfile.CAR -> if (french) "Trajet" else "Trip"
      }
    return Item(
      kind = Kind.RouteSoon,
      title = route.name.ifBlank { mode },
      detail = schedule.departureLocalTime,
      badge = mode,
      tone = "route",
      tap = Tap.Route,
      routeId = route.id,
      routeDirection = schedule.direction,
    )
  }

  /** Whether [tone] is a step of the wind ([WindScale.tone]): the gusts. */
  fun isWind(tone: String): Boolean = tone.startsWith("wind")

  /**
   * The sign of a notice, by its [tone]: the route's, the wind's for the gusts, else the triangle. Gusts are a forecast, never an
   * official warning, and in a light theme the brick of their fourth step is close to the red of one: they never wear its triangle.
   */
  fun sign(tone: String): Int =
    when {
      tone == "route" -> R.drawable.ic_route
      isWind(tone) -> R.drawable.ic_wind
      else -> R.drawable.ic_warning
    }

  /** The sign of the banner of the « Design » widget: that of its notice, the umbrella for the rain, the season and a quiet hour. */
  fun bannerSign(item: Item): Int =
    when (item.kind) {
      Kind.WarningHigh, Kind.WarningLow, Kind.RouteSoon -> sign(item.tone)
      else -> if (isWind(item.tone)) sign(item.tone) else R.drawable.ic_umbrella
    }

  /** Strong gusts to come (from 60 km/h) or the season's alert (avalanche, drought, pollen), else null. */
  fun gustsOrSeason(view: BoardWidget.View, french: Boolean = !Lang.en): Item? {
    val gustPeak = HomeBoard.gustPeak(view.point, view.now)
    if (gustPeak != null && gustPeak.first >= 60.0) {
      val (v, at) = gustPeak
      val hm = HomeBoard.hm(at, view.offsetS)
      val title = if (french) "Rafales ${Units.windFigure(v)} ${Units.windUnit()}" else "Gusts ${Units.windFigure(v)} ${Units.windUnit()}"
      val detail = if (french) "vers $hm" else "around $hm"
      return Item(
        kind = Kind.GustsOrSeason,
        title = title,
        detail = detail,
        badge = null,
        tone = WindScale.tone(v) ?: "neutral",
        tap = Tap.PlaceHome,
      )
    }

    val season = HomeBoard.seasonPill(view.point, view.now)
    if (season != null && season.tone != "neutre") {
      val tone =
        when (season.tone) {
          "rouge" -> "red"
          "orange" -> "orange"
          "jaune" -> "yellow"
          "vert" -> "green"
          else -> "neutral"
        }
      return Item(
        kind = Kind.GustsOrSeason,
        title = season.text,
        detail = season.detail.takeIf { it.isNotBlank() },
        badge = if (season.more > 0) "+${season.more}" else null,
        tone = tone,
        tap = Tap.PlaceHome,
      )
    }
    return null
  }

  /** Short wind summary beside temperature (« 18 km/h O »), null when wind is missing. */
  fun windLine(view: BoardWidget.View): String? {
    val kmh = view.point.windKmh ?: return null
    val dir = WidgetModel.compass(view.point.windDeg)
    val base = "${Units.windFigure(kmh)} ${Units.windUnit()}"
    return if (dir.isNotEmpty()) "$base $dir" else base
  }
}
