package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.Lang

/**
 * The sources of a tide as the API names them in its `model` (`/v1/tides`, `/data/tide-field.json`: « FES2022b »,
 * « FES2022b + REFMAR », « EOT20 »; vigie-api ADR 0105): their names with who makes them available, as the Home Assistant card
 * and the site write them, and their credit in French and in English as the API's `attribution` gives it in English (vigie-api
 * `app/attribution.py`): who made the model and under which licence, and what Vigie changed in it. Their links are the ones the
 * `attribution` gives, none when it gives none. When the app cannot say it all (a source it does not know, or a link of the
 * `attribution` no source of the app claims), the `attribution` as the API writes it.
 */
object TideSources {
  private class Source(
    /** What names it in a `model`. */
    val key: String,
    val name: String,
    /** What tells its links among those of an attribution, in the order its words take them. */
    val marks: List<String>,
    /** Its credit for the tide of a point, short, in French and in English, with its links written bare. */
    val point: (List<String?>) -> Pair<String, String>,
    /** Its credit for the open-ocean grid of the map, whole, in French and in English, with its links. */
    val grid: (List<String?>) -> Pair<String, String>,
  )

  private fun inParens(link: String?) = link?.let { " ($it)" } ?: ""

  private fun after(link: String?) = link?.let { ", $it" } ?: ""

  /** A link written without its scheme, for the short credits: « doi.org/10.24400/527896/A01-2024.004 ». */
  private fun plain(link: String) = link.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

  private fun bare(link: String?) = link?.let { ", " + plain(it) } ?: ""

  private val SOURCES =
    listOf(
      Source("FES2022", "FES2022 (AVISO)", listOf("10.24400/527896", "License_Aviso"), { (doi, licence) ->
        "FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS${bare(doi)}${licence?.let { ", licence ${plain(it)}" } ?: ""}, constantes arrondies)" to
          "FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS${bare(doi)}${licence?.let { ", licence ${plain(it)}" } ?: ""}, constants rounded)"
      }) { (doi, licence) ->
        "le produit FES2022 Tide a été financé par le CNES, produit par LEGOS, NOVELTIS et CLS et mis à disposition gratuitement par AVISO${inParens(doi)}${licence?.let { ", licence AVISO ($it)" } ?: ""} ; extrait et arrondi par Vigie" to
          "the FES2022 Tide product was funded by CNES, produced by LEGOS, NOVELTIS and CLS and made freely available by AVISO${inParens(doi)}${licence?.let { ", AVISO licence ($it)" } ?: ""}; extracted and rounded by Vigie"
      },
      Source("REFMAR", "REFMAR (Shom)", listOf("shom.fr"), { (site) ->
        "REFMAR (Shom, Licence Ouverte 2.0${bare(site)})" to "REFMAR (Shom, Licence Ouverte 2.0${bare(site)})"
      }) { (site) ->
        "calage sur les observations des marégraphes REFMAR du Shom (Licence Ouverte 2.0${after(site)}), correction calculée par Vigie" to
          "calibrated on the observations of the REFMAR tide gauges of the Shom (Licence Ouverte 2.0${after(site)}), the correction calculated by Vigie"
      },
      Source("EOT20", "EOT20", listOf("10.17882/79489", "creativecommons.org"), { (doi, licence) ->
        "EOT20 (Hart-Davis et al. 2021, DGFI-TUM${bare(doi)}, CC BY 4.0${bare(licence)}, constantes arrondies)" to
          "EOT20 (Hart-Davis et al. 2021, DGFI-TUM${bare(doi)}, CC BY 4.0${bare(licence)}, constants rounded)"
      }) { (doi, licence) ->
        "modèle EOT20 (Hart-Davis et al. 2021, DGFI-TUM, SEANOE${after(doi)}), CC BY 4.0${inParens(licence)} ; extrait et arrondi par Vigie" to
          "EOT20 model (Hart-Davis et al. 2021, DGFI-TUM, SEANOE${after(doi)}), CC BY 4.0${inParens(licence)}; extracted and rounded by Vigie"
      },
    )

  private val LINK = Regex("""https?://[^\s;,()<>]+""")

  /** The links [attribution] gives, in order: its web addresses, without the punctuation that follows them. */
  fun links(attribution: String?): List<String> = attribution?.let { a -> LINK.findAll(a).map { it.value.trimEnd('.') }.toList() }.orEmpty()

  /** The parts of [model], « FES2022b + REFMAR » giving « FES2022b » and « REFMAR »; none when it names none. */
  private fun parts(model: String?): List<String> = model?.split('+')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

  private fun source(part: String): Source? = SOURCES.firstOrNull { it.key in part }

  /**
   * The sources [model] names, when the app knows them all and claims every link of [attribution] (so it says all the API says);
   * null otherwise: a source it does not know (« FES2022b + GOT5.6 »), a link no source of it claims, or no model.
   */
  private fun known(model: String?, attribution: String?): List<Source>? {
    val sources = parts(model).map { source(it) ?: return null }.ifEmpty { return null }
    val marks = sources.flatMap { it.marks }
    return sources.takeIf { links(attribution).all { link -> marks.any { it in link } } }
  }

  private fun linksOf(s: Source, links: List<String>): List<String?> = s.marks.map { mark -> links.firstOrNull { mark in it } }

  private fun raw(attribution: String?): String? = attribution?.trim()?.takeIf { it.isNotEmpty() }

  /**
   * What an answer is computed with, from its [attribution] alone when it has no `model` (the hours of the ports, the tides of the
   * beaches): « FES2022 + REFMAR »; null when one of its parts names none of the sources the app knows.
   */
  fun modelOf(attribution: String?): String? {
    val parts = raw(attribution)?.split(" | ")?.filter { it.isNotBlank() }.orEmpty()
    if (parts.isEmpty() || !parts.all { part -> SOURCES.any { it.key in part } }) return null
    return MODEL_ORDER.filter { key -> parts.any { key in it } }.joinToString(" + ")
  }

  private val MODEL_ORDER = listOf("FES2022", "EOT20", "REFMAR")

  /**
   * What a tide is computed with, from [model]: « FES2022 (AVISO) », « FES2022 (AVISO) et REFMAR (Shom) », « EOT20 »; a source
   * the app does not know as the API writes it (« FES2022 (AVISO) et GOT5.6 »); null when it names none.
   */
  fun names(model: String?): String? =
    parts(model).map { source(it)?.name ?: it }.ifEmpty { null }?.joinToString(Lang.pick(" et ", " and "))

  /**
   * What the tide of a point is computed with, with its credit in short and its links (a beach's sheet): « FES2022 (AVISO,
   * CNES/LEGOS/NOVELTIS/CLS, doi.org/…, constantes arrondies) et REFMAR (Shom, Licence Ouverte 2.0, refmar.shom.fr) »; the names
   * alone ([names]) when the app cannot say it all, [rawCredit] then saying the rest; null when [model] names none.
   */
  fun pointNames(model: String?, attribution: String?): String? {
    val sources = known(model, attribution) ?: return names(model)
    val links = links(attribution)
    return sources.joinToString(Lang.pick(" et ", " and ")) { s ->
      val (fr, en) = s.point(linksOf(s, links))
      Lang.pick(fr, en)
    }
  }

  /** The [attribution] as the API writes it, when the app cannot say it all from [model] ([pointNames], [gridCredit]); else null. */
  fun rawCredit(model: String?, attribution: String?): String? = if (known(model, attribution) != null) null else raw(attribution)

  /**
   * The credit of the open-ocean grid of the map, in the app's language, with the links [attribution] gives: « le produit FES2022
   * Tide a été financé par le CNES, … AVISO (https://doi.org/…) ; extrait et arrondi par Vigie ». When the app cannot say it all
   * from [model], the [attribution] as the API writes it; null when there is neither.
   */
  fun gridCredit(model: String?, attribution: String?): String? {
    val sources = known(model, attribution) ?: return raw(attribution)
    val links = links(attribution)
    return sources.joinToString(Lang.pick(" ; ", "; ")) { s ->
      val (fr, en) = s.grid(linksOf(s, links))
      Lang.pick(fr, en)
    }
  }

  /**
   * The link a credit opens: the first of the sources [model] names, as [attribution] gives it (the DOI of FES2022, the site of
   * REFMAR); the first link of [attribution] when the app cannot say it all; null without one.
   */
  fun link(model: String?, attribution: String?): String? {
    val sources = known(model, attribution) ?: return links(attribution).firstOrNull()
    val links = links(attribution)
    return sources.flatMap { linksOf(it, links) }.firstNotNullOfOrNull { it }
  }
}
