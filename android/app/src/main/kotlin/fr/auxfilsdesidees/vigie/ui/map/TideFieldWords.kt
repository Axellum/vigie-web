package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.TideFieldMeta
import fr.auxfilsdesidees.vigie.data.TidePortsData
import fr.auxfilsdesidees.vigie.data.TideSources

/**
 * The credits of the map of the tides: what its grid is computed with (`model` of `/data/tide-field.json`, « FES2022b » or
 * « EOT20 » as the API serves it, named as [TideSources] names it), never a model by default, in the app's language, with the
 * link its `attribution` gives; and what the hours of the ports are computed with. [text] reads a string, [textWith] a string
 * with a name in it.
 */
internal object TideFieldWords {
  /** The last line of the page: « Modèle FES2022 (AVISO), pas pour la navigation. », or no model named. */
  fun tail(model: String?, text: (Int) -> String, textWith: (Int, String) -> String): String =
    TideSources.names(model)?.let { textWith(R.string.map_tides_tail_model, it) } ?: text(R.string.map_tides_tail)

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

  /**
   * The credit of the ports' hours, of the gauges and of the coefficients, from the attributions the site gives: the sources the
   * app knows, in its language, or the attributions as they are written when one of them names none of these.
   */
  fun portsCredit(ports: TidePortsData, text: (Int) -> String): Pair<String, String?> {
    val said = ports.attributions.joinToString(" | ")
    return listCredit(text(R.string.map_credits_tides_ports), said)
  }

  /** The credit of the tides of the beaches, on their pills and in their sheets, from the attribution of their list, as the ports'. */
  fun beachesCredit(attribution: String, text: (Int) -> String): Pair<String, String?> =
    listCredit(text(R.string.map_credits_beach_tides), attribution)

  private fun listCredit(head: String, said: String): Pair<String, String?> {
    val model = TideSources.modelOf(said)
    val words = TideSources.gridCredit(model, said)?.let { head + Lang.pick(" : ", ": ") + it } ?: head
    return words to (TideSources.links(said).firstOrNull { "shom.fr" in it } ?: TideSources.link(model, said))
  }

  /** The short credit, always on screen: what the grid is computed with (« FES2022 (AVISO) »), else « Marées ». */
  fun short(meta: TideFieldMeta, text: (Int) -> String): String = TideSources.names(meta.model) ?: text(R.string.map_credits_short_tides)

  /** The tides' lines among the map's credits: only while the layer is on and its grid is known; the ports' when they are shown. */
  fun creditsOf(tide: TideFieldModel.State, text: (Int) -> String, textWith: (Int, String) -> String): List<Pair<String, String?>> {
    val meta = tide.meta?.takeIf { tide.on } ?: return emptyList()
    return listOfNotNull(credit(meta, text, textWith), tide.portsNear?.let { portsCredit(it, text) })
  }

  /** The tide's short credit on the map: only while the layer is on and its grid is known; the gauges' with the ports. */
  fun shortOf(tide: TideFieldModel.State, text: (Int) -> String): String? {
    val meta = tide.meta?.takeIf { tide.on } ?: return null
    val gauges = tide.portsNear?.attributions.orEmpty().any { GAUGES in it }
    val model = meta.model
    return short(if (gauges && model != null && GAUGES !in model) meta.copy(model = "$model + $GAUGES") else meta, text)
  }

  private const val GAUGES = "REFMAR"
}
