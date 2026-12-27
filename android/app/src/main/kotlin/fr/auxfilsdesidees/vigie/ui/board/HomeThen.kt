package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.PressureReading
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlin.math.exp

/**
 * The Accueil at another hour than now, chosen in its block « Jour et heures »: the place as if [at], the start of that hour, were now
 * ([point]), for the blocks that draw now. Every value is the forecast of that hour in the one answer already read, the one the lines
 * of the block say too, never one measured now; what is not known there is null. [windOfDay]: the wind is only known for its whole
 * day, its strongest. Pure but for the two pieces of page under it.
 */
internal class HomeThen(val at: Long, val point: PointNow, val windOfDay: Boolean) {
  /** The gauges, as many as now ([now], those of the page) and in the same places: one without a forecast there says so. */
  fun gauges(now: List<HomeBoard.Gauge>): List<HomeBoard.Gauge> {
    val then = HomeBoard.gauges(point, at).associateBy { it.kind }
    return now.map { g ->
      val x = then[g.kind] ?: return@map HomeBoard.Gauge(g.kind, "–", "", nothing(), "t2", Double.NaN)
      if (g.kind == HomeBoard.GaugeKind.Wind && windOfDay) x.copy(sub = Lang.pick("max du jour", "day’s highest")) else x
    }
  }

  companion object {
    fun nothing(): String = Lang.pick("pas de prévision", "no forecast")

    /** [p] at the hour that starts at [at], from [hours]: every hour served, by its start ([fr.auxfilsdesidees.vigie.ui.Frise.hourly]). */
    fun of(p: PointNow, hours: Map<Long, HourWeather>, at: Long): HomeThen {
      val h = hours[at]
      val iso = HomeBoard.isoDay(HomeBoard.localDay(at, p.utcOffsetS))
      val day = p.days.firstOrNull { it.date.take(10) == iso }
      val whole = h?.windKmh == null
      val stead = h ?: HourWeather(at, null, null, null, null, null, null, null)
      return HomeThen(
        at,
        p.copy(
          tempC = h?.tempC,
          feelsLikeC = h?.feelsLikeC,
          windKmh = if (whole) day?.windMaxKmh else h?.windKmh,
          gustKmh = if (whole) day?.gustMax else h?.gustKmh,
          windDeg = if (whole) day?.windDeg else h?.windDeg,
          weatherCode = h?.weatherCode,
          humidityPct = h?.tempC?.let { t -> h.dewPointC?.let { humidity(t, it) } },
          pressureHpa = h?.pressureHpa,
          uvIndex = h?.uvIndex,
          aqiEu = p.airHours[at],
          days = listOfNotNull(day),
          // The gust is already said by the wind: the hour does not announce it as one to come. Its start is where the board looks for it.
          hours = listOf(stead.copy(timeUtc = at - Math.floorMod(at, 3600L), gustKmh = null)),
          pressureHistory = listOf(at - 3 * 3600, at).mapNotNull { t -> hours[t]?.pressureHpa?.let { PressureReading(t, it) } },
          shortTerm = null,
          rainSoon = null,
          measuredFog = null,
        ),
        whole,
      )
    }

    /** The relative humidity in % of an air at [t] °C whose dew point is [dew] (Magnus, the coefficients of Alduchov and Eskridge). */
    fun humidity(t: Double, dew: Double): Double {
      fun e(c: Double) = exp(17.625 * c / (243.04 + c))
      return (100 * e(dew) / e(t)).coerceIn(0.0, 100.0)
    }
  }
}

/** Keeps a block at least as tall as it was [away] from now or before leaving it: the page stays still while the finger slides on it. */
internal fun Modifier.holdHeight(held: IntArray, away: Boolean): Modifier = layout { m, c ->
  val p = m.measure(if (away) c.copy(minHeight = held[0].coerceIn(c.minHeight, c.maxHeight)) else c)
  held[0] = if (away) maxOf(held[0], p.height) else p.height
  layout(p.width, p.height) { p.place(0, 0) }
}

/** « Maintenant »: back from the hour chosen to the time it is. */
@Composable
internal fun BackToNow(onNow: () -> Unit) {
  val pal = BoardPalette.current
  val shape = RoundedCornerShape(50)
  Text(
    stringResource(R.string.lines_now),
    color = pal.accent,
    fontSize = fs(14f),
    fontWeight = FontWeight.Bold,
    maxLines = 1,
    modifier = Modifier.clip(shape).border(1.5.dp, pal.accent, shape).clickable(role = Role.Button, onClick = onNow).padding(horizontal = 14.dp, vertical = 8.dp),
  )
}

/**
 * A block that keeps saying now while the page shows another hour ([away]): the rain of the hour, the season, a warning in force. The
 * word « maintenant » stands on its edge, in the space between two blocks: nothing moves when it comes.
 */
@Composable
internal fun StaysNow(away: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  Box(modifier, propagateMinConstraints = true) {
    content()
    if (away) {
      val pal = BoardPalette.current
      val shape = RoundedCornerShape(50)
      Box(propagateMinConstraints = false, contentAlignment = Alignment.TopEnd, modifier = Modifier.matchParentSize()) {
        Text(
          stringResource(R.string.lines_at_now),
          color = pal.text,
          fontSize = fs(11f),
          lineHeight = fs(13f),
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          modifier = Modifier.offset(x = (-12).dp, y = (-8).dp).background(VigieColors.Sheet.copy(alpha = 1f), shape).border(1.dp, pal.t3, shape).padding(horizontal = 8.dp, vertical = 1.dp),
        )
      }
    }
  }
}
