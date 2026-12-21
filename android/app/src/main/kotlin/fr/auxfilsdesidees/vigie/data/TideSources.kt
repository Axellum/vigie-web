package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.Lang

/**
 * The sources of a tide as the API names them in its `model` (`/v1/tides`, `/data/tide-field.json`: « FES2022b »,
 * « FES2022b + REFMAR », « EOT20 »; vigie-api ADR 0105): their names with who makes them available, as the Home Assistant card
 * and the site write them, and their credit in French and in English as the API's `attribution` gives it in English (vigie-api
 * `app/attribution.py`): who made the model and under which licence, and what Vigie changed in it. Their links are the ones the
 * `attribution` gives, none when it gives none.
 */
object TideSources {
  private class Source(
    /** What names it in a `model`. */
    val key: String,
    val name: String,
    /** What tells its links among those of an attribution, in the order its words take them. */
    val marks: List<String>,
    /** Its credit in French and in English, with its links (each null when the attribution does not give it). */
    val words: (List<String?>) -> Pair<String, String>,
  )

  private fun inParens(link: String?) = link?.let { " ($it)" } ?: ""

  private fun after(link: String?) = link?.let { ", $it" } ?: ""

  private val SOURCES =
    listOf(
      Source("FES2022", "FES2022 (AVISO)", listOf("10.24400/527896")) { (doi) ->
        "le produit FES2022 Tide a été financé par le CNES, produit par LEGOS, NOVELTIS et CLS et mis à disposition gratuitement par AVISO${inParens(doi)} ; constantes côtières arrondies par Vigie" to
          "the FES2022 Tide product was funded by CNES, produced by LEGOS, NOVELTIS and CLS and made freely available by AVISO${inParens(doi)}; coastal constants rounded by Vigie"
      },
      Source("REFMAR", "REFMAR (Shom)", listOf("shom.fr")) { (site) ->
        "calage sur les observations des marégraphes REFMAR du Shom (Licence Ouverte 2.0${after(site)}), correction calculée par Vigie" to
          "calibrated on the observations of the REFMAR tide gauges of the Shom (Licence Ouverte 2.0${after(site)}), the correction calculated by Vigie"
      },
      Source("EOT20", "EOT20", listOf("10.17882/79489", "creativecommons.org")) { (doi, licence) ->
        "modèle EOT20 (Hart-Davis et al. 2021, DGFI-TUM, SEANOE${after(doi)}), CC BY 4.0${inParens(licence)} ; constantes gardées près des côtes et arrondies par Vigie" to
          "EOT20 model (Hart-Davis et al. 2021, DGFI-TUM, SEANOE${after(doi)}), CC BY 4.0${inParens(licence)}; constants kept near the coasts and rounded by Vigie"
      },
    )

  private val LINK = Regex("""https?://[^\s;,()]+""")

  /** The links [attribution] gives, in order: its web addresses, without the punctuation that follows them. */
  fun links(attribution: String?): List<String> = attribution?.let { a -> LINK.findAll(a).map { it.value.trimEnd('.') }.toList() }.orEmpty()

  private fun named(model: String?): String? = model?.trim()?.takeIf { it.isNotEmpty() }

  private fun known(model: String?): List<Source> = named(model)?.let { m -> SOURCES.filter { it.key in m } }.orEmpty()

  /**
   * What a tide is computed with, from [model]: « FES2022 (AVISO) », « FES2022 (AVISO) et REFMAR (Shom) », « EOT20 »; a model
   * the app does not know as the API writes it; null when it names none.
   */
  fun names(model: String?): String? {
    val m = named(model) ?: return null
    return known(m).map { it.name }.ifEmpty { listOf(m) }.joinToString(Lang.pick(" et ", " and "))
  }

  /**
   * The credit of the sources [model] names, in the app's language, with the links [attribution] gives: « le produit FES2022 Tide
   * a été financé par le CNES, … AVISO (https://doi.org/…) ; constantes côtières arrondies par Vigie ». For a model the app does
   * not know, or none, the [attribution] as the API writes it; null when there is neither.
   */
  fun credit(model: String?, attribution: String?): String? {
    val sources = known(model)
    if (sources.isEmpty()) return attribution?.trim()?.takeIf { it.isNotEmpty() }
    val links = links(attribution)
    return sources.joinToString(Lang.pick(" ; ", "; ")) { s ->
      val (fr, en) = s.words(s.marks.map { mark -> links.firstOrNull { mark in it } })
      Lang.pick(fr, en)
    }
  }

  /** The first link of the sources [model] names, as [attribution] gives it (the licence a credit opens); null without one. */
  fun link(model: String?, attribution: String?): String? {
    val links = links(attribution)
    return known(model).flatMap { it.marks }.firstNotNullOfOrNull { mark -> links.firstOrNull { mark in it } }
  }
}
