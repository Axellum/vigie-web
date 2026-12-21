package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.TideFieldMeta
import fr.auxfilsdesidees.vigie.data.TideFieldStyle
import fr.auxfilsdesidees.vigie.data.TideSources

/**
 * The words of the open-ocean tide layer: what each style draws, and what its grid is computed with (`model` of
 * `/data/tide-field.json`, « FES2022b » or « EOT20 » as the API serves it, named as [TideSources] names it), never a model by
 * default; its credit in the app's language, with the link its `attribution` gives. [text] reads a string, [textWith] a string
 * with a name in it.
 */
internal object TideFieldWords {
  /** The legend under the styles: what is drawn, then « Modèle FES2022 (AVISO), pas pour la navigation. », or no model named. */
  fun legend(style: TideFieldStyle, model: String?, text: (Int) -> String, textWith: (Int, String) -> String): String {
    val drawn =
      text(
        when (style) {
          TideFieldStyle.Shaded -> R.string.map_tides_legend_shaded
          TideFieldStyle.Isolines -> R.string.map_tides_legend_isolines
          TideFieldStyle.Prisms -> R.string.map_tides_legend_prisms
        }
      )
    val tail = TideSources.names(model)?.let { textWith(R.string.map_tides_tail_model, it) } ?: text(R.string.map_tides_tail)
    return "$drawn $tail"
  }

  /**
   * The credit in the menu, with the link it opens: « Marées · calcul Vigie avec FES2022 (AVISO) : le produit FES2022 Tide a été
   * financé par le CNES, … ; extrait et arrondi par Vigie », its sources' credit in the app's language with the links of the
   * grid's `attribution`; when the app cannot say it all (a source it does not know, a link none of its sources claims), the
   * grid's own attribution as the API writes it; without a model when the grid names none.
   */
  fun credit(meta: TideFieldMeta, text: (Int) -> String, textWith: (Int, String) -> String): Pair<String, String?> {
    val head = TideSources.names(meta.model)?.let { textWith(R.string.map_credits_tides_model, it) } ?: text(R.string.map_credits_tides)
    val words = TideSources.gridCredit(meta.model, meta.attribution)?.let { head + Lang.pick(" : ", ": ") + it } ?: head
    return words to TideSources.link(meta.model, meta.attribution)
  }

  /** The short credit, always on screen: what the grid is computed with (« FES2022 (AVISO) »), else « Marées ». */
  fun short(meta: TideFieldMeta, text: (Int) -> String): String = TideSources.names(meta.model) ?: text(R.string.map_credits_short_tides)

  /** The tide's line among the map's credits: only while the layer is on and its grid is known. */
  fun creditOf(tide: TideFieldModel.State, text: (Int) -> String, textWith: (Int, String) -> String): Pair<String, String?>? =
    tide.meta?.takeIf { tide.on }?.let { credit(it, text, textWith) }

  /** The tide's short credit on the map: only while the layer is on and its grid is known. */
  fun shortOf(tide: TideFieldModel.State, text: (Int) -> String): String? = tide.meta?.takeIf { tide.on }?.let { short(it, text) }

  /** The legend of the layer's page, for its style and its grid (no model named while the grid is not known). */
  fun legendOf(tide: TideFieldModel.State, text: (Int) -> String, textWith: (Int, String) -> String): String =
    legend(tide.style, tide.meta?.model, text, textWith)
}
