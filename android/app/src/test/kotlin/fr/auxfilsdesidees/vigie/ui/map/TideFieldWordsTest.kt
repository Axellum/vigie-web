package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.TideField
import fr.auxfilsdesidees.vigie.data.TideFieldTest
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.TidePortsTest
import fr.auxfilsdesidees.vigie.data.TideSourcesTest
import fr.auxfilsdesidees.vigie.data.TideView
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The words of the open-ocean tide layer, read from the app's strings in French and in English (vigie-web#464 review). */
class TideFieldWordsTest {
  private val res = File(System.getProperty("vigie.res") ?: "src/main/res")

  private fun strings(dir: String): Map<String, String> {
    val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings.xml")).getElementsByTagName("string")
    return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
  }

  private fun name(id: Int): String = R.string::class.java.fields.first { it.getInt(null) == id }.name

  /** The words as a phone in French ([dir] `values`) or in English (`values-en`) reads them. */
  private class Words(val text: (Int) -> String, val textWith: (Int, String) -> String)

  private fun words(dir: String): Words {
    val map = strings(dir)
    val text = { id: Int -> map[name(id)] ?: error("no ${name(id)} in $dir") }
    return Words(text) { id, m -> String.format(text(id), m) }
  }

  private val fr = words("values")
  private val en = words("values-en")

  @After
  fun back() = LangRes.french()

  @Test
  fun `the page ends with what the grid is computed with, or none, and that it is not for navigation`() {
    assertEquals("Modèle FES2022 (AVISO), pas pour la navigation.", TideFieldWords.tail("FES2022b", fr.text, fr.textWith))
    assertEquals("FES2022 (AVISO) model, not for navigation.", TideFieldWords.tail("FES2022b", en.text, en.textWith))
    assertEquals("Pas pour la navigation.", TideFieldWords.tail(null, fr.text, fr.textWith))
    assertEquals("Not for navigation.", TideFieldWords.tail(null, en.text, en.textWith))
    // No model written in the words themselves.
    for (map in listOf(strings("values"), strings("values-en"))) for ((name, words) in map) {
      if (name.startsWith("map_tides") || name.startsWith("map_credits_tides")) assertFalse(name, "EOT20" in words || "FES2022" in words)
    }
  }

  @Test
  fun `the credit of the menu says what the grid is computed with, in the app's language, and opens the link its attribution gives`() {
    val meta = TideField.parseMeta(TideFieldTest.META_JSON)
    val fes = meta.copy(model = "FES2022b", attribution = TideSourcesTest.FES)
    val (frWords, frLink) = TideFieldWords.credit(fes, fr.text, fr.textWith)
    assertEquals(
      "Marées · calcul Vigie avec FES2022 (AVISO) : le produit FES2022 Tide a été financé par le CNES, produit par LEGOS, NOVELTIS et CLS et mis à " +
        "disposition gratuitement par AVISO (${TideSourcesTest.DOI_FES}) ; extrait et arrondi par Vigie",
      frWords,
    )
    assertEquals(TideSourcesTest.DOI_FES, frLink)
    LangRes.english()
    val (enWords, enLink) = TideFieldWords.credit(fes, en.text, en.textWith)
    assertEquals(
      "Tides · computed by Vigie with FES2022 (AVISO): the FES2022 Tide product was funded by CNES, produced by LEGOS, NOVELTIS and CLS and made " +
        "freely available by AVISO (${TideSourcesTest.DOI_FES}); extracted and rounded by Vigie",
      enWords,
    )
    assertEquals(TideSourcesTest.DOI_FES, enLink)
    LangRes.french()
    // A model the app does not know: the grid's own attribution as the API writes it, and its first link.
    assertEquals("Marées · calcul Vigie avec GOT5.6 : GOT5.6, its credit" to null, TideFieldWords.credit(meta.copy(model = "GOT5.6", attribution = "GOT5.6, its credit"), fr.text, fr.textWith))
    assertEquals(
      "Marées · calcul Vigie avec FES2022 (AVISO) et GOT5.6 : GOT5.6 (https://example.org/got)" to "https://example.org/got",
      TideFieldWords.credit(meta.copy(model = "FES2022b + GOT5.6", attribution = "GOT5.6 (https://example.org/got)"), fr.text, fr.textWith),
    )
    // No model and no attribution: without a model, never one by default.
    assertEquals("Marées · calcul Vigie" to null, TideFieldWords.credit(meta.copy(model = null, attribution = " "), fr.text, fr.textWith))
    assertEquals("Marées · calcul Vigie : ${TideSourcesTest.FES}" to TideSourcesTest.DOI_FES, TideFieldWords.credit(meta.copy(model = null, attribution = TideSourcesTest.FES), fr.text, fr.textWith))
    LangRes.english()
    assertEquals("Tides · computed by Vigie" to null, TideFieldWords.credit(meta.copy(model = null, attribution = ""), en.text, en.textWith))
  }

  @Test
  fun `the short credit says what the grid is computed with as the beach's tide does, else the tides`() {
    val meta = TideField.parseMeta(TideFieldTest.META_JSON)
    assertEquals("FES2022 (AVISO)", TideFieldWords.short(meta.copy(model = "FES2022b"), fr.text))
    assertEquals("EOT20", TideFieldWords.short(meta, fr.text))
    assertEquals("Marées", TideFieldWords.short(meta.copy(model = null), fr.text))
    assertEquals("Tides", TideFieldWords.short(meta.copy(model = null), en.text))
    // The line of the menu names no model either.
    assertEquals("Où la mer est haute ou basse, et pourquoi", fr.text(R.string.map_tides_detail))
    assertEquals("Where the sea is high or low, and why", en.text(R.string.map_tides_detail))
  }

  @Test
  fun `the credit of the ports names the sources of the site's answer, in the app's language`() {
    val ports = TidePorts.parse(TidePortsTest.PORTS_JSON)
    val (frWords, frLink) = TideFieldWords.portsCredit(ports, fr.text)
    assertTrue(frWords, "FES2022" in frWords && "REFMAR" in frWords)
    assertFalse(frWords, "was funded by" in frWords)
    assertEquals("https://refmar.shom.fr", frLink)
    LangRes.english()
    val (enWords, _) = TideFieldWords.portsCredit(ports, en.text)
    assertTrue(enWords, "FES2022" in enWords && "REFMAR" in enWords && "Licence Ouverte 2.0" in enWords)
    LangRes.french()
    // A source the app does not know: its attribution as it is written.
    val other = TideFieldWords.portsCredit(ports.copy(attributions = listOf("NOAA CO-OPS (https://example.org/tides)")), fr.text)
    assertTrue(other.first, "NOAA CO-OPS" in other.first)
    assertEquals("https://example.org/tides", other.second)
  }

  @Test
  fun `the credit of the beaches' tides names their sources, in the app's language`() {
    val said = TidePorts.parse(TidePortsTest.PORTS_JSON).attributions.joinToString(" | ")
    val (frWords, link) = TideFieldWords.beachesCredit(said, fr.text)
    assertTrue(frWords, frWords.startsWith("Marée des plages, calculée par Vigie : ") && "FES2022" in frWords && "REFMAR" in frWords)
    assertEquals("https://refmar.shom.fr", link)
    LangRes.english()
    val (enWords, _) = TideFieldWords.beachesCredit(said, en.text)
    assertTrue(enWords, enWords.startsWith("Tide at the beaches, computed by Vigie: ") && "Licence Ouverte 2.0" in enWords)
    LangRes.french()
  }

  @Test
  fun `the map shows the tide's credits only while the layer is on and its grid known, the ports' near them`() {
    val fes = TideField.parseMeta(TideFieldTest.META_JSON).copy(model = "FES2022b", attribution = TideSourcesTest.FES)
    val on = TideFieldModel.State(on = true, view = TideView.When, meta = fes)
    assertEquals(listOf(TideFieldWords.credit(fes, fr.text, fr.textWith)), TideFieldWords.creditsOf(on, fr.text, fr.textWith))
    assertEquals("FES2022 (AVISO)", TideFieldWords.shortOf(on, fr.text))
    // The layer off, or its grid not known yet (loading, failed): no credit of the tide.
    for (state in listOf(on.copy(on = false), on.copy(meta = null), on.copy(meta = null, loading = true), on.copy(meta = null, failed = true))) {
      assertEquals(emptyList<Any>(), TideFieldWords.creditsOf(state, fr.text, fr.textWith))
      assertNull(TideFieldWords.shortOf(state, fr.text))
    }
    // The gauges are named with the ports they correct, near them only.
    val ports = on.copy(ports = TidePorts.parse(TidePortsTest.PORTS_JSON))
    assertEquals(1, TideFieldWords.creditsOf(ports, fr.text, fr.textWith).size)
    val near = ports.copy(near = listOf(TidePorts.byId("brest")!!))
    assertEquals(2, TideFieldWords.creditsOf(near, fr.text, fr.textWith).size)
    assertTrue(TideFieldWords.shortOf(near, fr.text)!!.let { "FES2022" in it && "REFMAR" in it })
  }
}
