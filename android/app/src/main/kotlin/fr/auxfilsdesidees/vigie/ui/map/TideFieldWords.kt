package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.TideFieldMeta
import fr.auxfilsdesidees.vigie.data.TideFieldStyle

/**
 * The words of the open-ocean tide layer: what each style draws, and the model its grid names (`model` of
 * `/data/tide-field.json`, « EOT20 » or « FES2022b » as the API serves it), never a model by default. [text] reads a string,
 * [textWith] a string with the model in it.
 */
internal object TideFieldWords {
  /** The legend under the styles: what is drawn, then « Modèle FES2022b, pas pour la navigation. », or no model named. */
  fun legend(style: TideFieldStyle, model: String?, text: (Int) -> String, textWith: (Int, String) -> String): String {
    val drawn =
      text(
        when (style) {
          TideFieldStyle.Shaded -> R.string.map_tides_legend_shaded
          TideFieldStyle.Isolines -> R.string.map_tides_legend_isolines
          TideFieldStyle.Prisms -> R.string.map_tides_legend_prisms
        }
      )
    val tail = model?.let { textWith(R.string.map_tides_tail_model, it) } ?: text(R.string.map_tides_tail)
    return "$drawn $tail"
  }

  /** The credit in the menu: the grid's own, else « Marées · calcul Vigie (modèle FES2022b) », else without a model. */
  fun credit(meta: TideFieldMeta, text: (Int) -> String, textWith: (Int, String) -> String): String =
    meta.attribution.takeIf { it.isNotBlank() }
      ?: meta.model?.let { textWith(R.string.map_credits_tides_model, it) }
      ?: text(R.string.map_credits_tides)

  /** The short credit, always on screen: the model the grid names, else « Marées ». */
  fun short(meta: TideFieldMeta, text: (Int) -> String): String = meta.model ?: text(R.string.map_credits_short_tides)
}
