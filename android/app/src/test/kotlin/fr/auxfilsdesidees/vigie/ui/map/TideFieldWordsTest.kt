package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.TideField
import fr.auxfilsdesidees.vigie.data.TideFieldStyle
import fr.auxfilsdesidees.vigie.data.TideFieldTest
import fr.auxfilsdesidees.vigie.data.TideSourcesTest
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
  fun `the legend says what each style draws, then what the grid is computed with, or none`() {
    for (style in TideFieldStyle.entries) {
      assertTrue(TideFieldWords.legend(style, "FES2022b", fr.text, fr.textWith).endsWith(". Modèle FES2022 (AVISO), pas pour la navigation."))
      assertTrue(TideFieldWords.legend(style, "FES2022b", en.text, en.textWith).endsWith(". FES2022 (AVISO) model, not for navigation."))
      assertTrue(TideFieldWords.legend(style, "EOT20", fr.text, fr.textWith).endsWith(". Modèle EOT20, pas pour la navigation."))
      assertTrue(TideFieldWords.legend(style, "EOT20", en.text, en.textWith).endsWith(". EOT20 model, not for navigation."))
      val frNone = TideFieldWords.legend(style, null, fr.text, fr.textWith)
      val enNone = TideFieldWords.legend(style, null, en.text, en.textWith)
      assertTrue(frNone, frNone.endsWith(". Pas pour la navigation."))
      assertTrue(enNone, enNone.endsWith(". Not for navigation."))
      // No model written in the words themselves, and no ribbon, which is no longer drawn (vigie-web#464).
      for (w in listOf(frNone, enNone)) {
        assertFalse(w, "EOT20" in w || "FES2022" in w)
        assertFalse(w, "ruban" in w || "ribbon" in w)
        // The lines are light on the dark map and dark on the IGN's plan: the words say their form, not a shade.
        assertFalse(w, listOf("clair", "lumineu", "bright", "light dash").any { it in w })
      }
    }
    // The isolines say their contours, as drawn: every metre from -4 to +4 m, the high water solid, the next hours dashed.
    assertTrue(TideFieldWords.legend(TideFieldStyle.Isolines, null, fr.text, fr.textWith).startsWith("Courbes de hauteur de −4 à +4 m (MSL), crête de pleine mer (trait plein), +1 h et +2 h (tirets fins)"))
    assertTrue(TideFieldWords.legend(TideFieldStyle.Isolines, null, en.text, en.textWith).startsWith("Height contours from −4 to +4 m (model MSL), high-water ridge (solid line), +1 h and +2 h (thin dashes)"))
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
    assertEquals("Onde de marée au large", fr.text(R.string.map_tides_detail))
    assertEquals("Open-ocean tide wave", en.text(R.string.map_tides_detail))
  }

  @Test
  fun `the map shows the tide's credits only while the layer is on and its grid known, and its legend for its style`() {
    val fes = TideField.parseMeta(TideFieldTest.META_JSON).copy(model = "FES2022b", attribution = TideSourcesTest.FES)
    val on = TideFieldModel.State(on = true, style = TideFieldStyle.Isolines, meta = fes)
    assertEquals(TideFieldWords.credit(fes, fr.text, fr.textWith), TideFieldWords.creditOf(on, fr.text, fr.textWith))
    assertEquals("FES2022 (AVISO)", TideFieldWords.shortOf(on, fr.text))
    // The layer off, or its grid not known yet (loading, failed): no credit of the tide.
    for (state in listOf(on.copy(on = false), on.copy(meta = null), on.copy(meta = null, loading = true), on.copy(meta = null, failed = true))) {
      assertNull(TideFieldWords.creditOf(state, fr.text, fr.textWith))
      assertNull(TideFieldWords.shortOf(state, fr.text))
    }
    assertEquals(TideFieldWords.legend(TideFieldStyle.Isolines, "FES2022b", fr.text, fr.textWith), TideFieldWords.legendOf(on, fr.text, fr.textWith))
    assertEquals(TideFieldWords.legend(TideFieldStyle.Prisms, null, fr.text, fr.textWith), TideFieldWords.legendOf(on.copy(style = TideFieldStyle.Prisms, meta = null), fr.text, fr.textWith))
  }
}
