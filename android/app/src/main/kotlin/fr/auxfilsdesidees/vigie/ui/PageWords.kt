package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.PlaceBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * The sentence at the head of a page (the owner's sketch 2A, 2026-12-22): what the page shows, in the figures it draws, never more
 * than they say; a figure not known is left out, and the sentence with it when nothing remains. The day's own is [Words.wholeDay], a
 * ski area's `NearbyBoard.areaSentence`, the climate's its answer.
 */
internal object PageWords {
  private const val NBSP = '\u00A0'

  /** « Mer très forte, vagues de 3,8 m, vent de 28 km/h. » */
  fun sea(waveM: Double?, windKmh: Double?): String? {
    val waves = waveM?.let {
      val m = "${HomeBoard.fmt(it, 1)}${NBSP}m"
      Lang.pick("mer ${SeaBoard.seaState(it)}, vagues de $m", "${SeaBoard.seaState(it)} sea, waves of $m")
    }
    val wind = windKmh?.let { Lang.pick("vent de ${Words.kmh(it)}", "wind of ${Words.kmh(it)}") }
    val said = listOfNotNull(waves, wind).ifEmpty { return null }
    return said.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
  }

  /** The next 12 hours of a place ([Words.next12Hours]), from the hour under way. */
  fun nextHours(p: PointNow, now: Long): String? = Words.next12Hours(HomeBoard.currentHours(p, now), p.utcOffsetS)

  /** « Canche à Brimeux : stable. Nappe normale pour la saison. » */
  fun water(p: PlaceBoard.WaterPage): String? {
    val river = p.river?.let { r -> r.trend?.let { t -> "${r.name}${Lang.pick("$NBSP: ", ": ")}${t.text.replaceFirstChar { it.lowercase() }}." } }
    val well = p.well?.takeIf { it.gauge }?.let { "${PlaceBoard.groundwaterTitle()} ${it.words.replaceFirstChar { c -> c.lowercase() }}." }
    return listOfNotNull(river, well).ifEmpty { return null }.joinToString(" ")
  }

  /** « 5 risques naturels et 2 technologiques sont recensés ici. » */
  fun risks(natural: Int, technological: Int): String? =
    when {
      natural + technological == 0 -> null
      Lang.en -> {
        val what = listOfNotNull(natural.takeIf { it > 0 }?.let { "$it natural" }, technological.takeIf { it > 0 }?.let { "$it technological" }).joinToString(" and ")
        "$what ${if (natural + technological > 1) "risks are" else "risk is"} on record here."
      }
      natural > 0 && technological > 0 -> "$natural risque${s(natural)} naturel${s(natural)} et $technological technologique${s(technological)} sont recensés ici."
      else -> {
        val n = natural + technological
        "$n risque${s(n)} ${if (natural > 0) "naturel" else "technologique"}${s(n)} ${if (n > 1) "sont recensés" else "est recensé"} ici."
      }
    }

  /** « 3 vigilances en cours, la plus haute orange. » for the warnings in force [live]; null with none. */
  fun warnings(live: List<Vigilance>, highest: String?): String? {
    val n = live.size
    if (n == 0) return null
    val level = Words.warningLevel(highest)
    return if (n == 1) Lang.pick("1 vigilance en cours, niveau $level.", "1 warning in force, level $level.")
    else Lang.pick("$n vigilances en cours, la plus haute $level.", "$n warnings in force, the highest $level.")
  }

  private fun s(n: Int): String = if (n > 1) "s" else ""
}

/** The sentence of a page as drawn: one size, one weight, on every page. Nothing without one. */
@Composable
internal fun PageSentence(text: String?, modifier: Modifier = Modifier) {
  if (!text.isNullOrEmpty()) Text(text, color = VigieColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 1.35.em, modifier = modifier.fillMaxWidth())
}
