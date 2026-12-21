package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.TideField
import fr.auxfilsdesidees.vigie.data.TideFieldStyle
import fr.auxfilsdesidees.vigie.data.TideFieldTest
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

  @Test
  fun `the legend says what each style draws, then the model the grid names, or none`() {
    for (style in TideFieldStyle.entries) {
      assertTrue(TideFieldWords.legend(style, "FES2022b", fr.text, fr.textWith).endsWith(". Modèle FES2022b, pas pour la navigation."))
      assertTrue(TideFieldWords.legend(style, "FES2022b", en.text, en.textWith).endsWith(". FES2022b model, not for navigation."))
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
      }
    }
    // The isolines say their contours, as drawn: every metre from -4 to +4 m.
    assertTrue(TideFieldWords.legend(TideFieldStyle.Isolines, null, fr.text, fr.textWith).startsWith("Courbes de hauteur de −4 à +4 m"))
    assertTrue(TideFieldWords.legend(TideFieldStyle.Isolines, null, en.text, en.textWith).startsWith("Height contours from −4 to +4 m"))
  }

  @Test
  fun `the credits name the grid's own credit, else its model, else no model`() {
    val meta = TideField.parseMeta(TideFieldTest.META_JSON)
    assertEquals("EOT20", TideFieldWords.credit(meta, fr.text, fr.textWith)) // the grid's own credit
    val fes = meta.copy(model = "FES2022b", attribution = "")
    assertEquals("Marées · calcul Vigie (modèle FES2022b)", TideFieldWords.credit(fes, fr.text, fr.textWith))
    assertEquals("Tides · computed by Vigie (FES2022b model)", TideFieldWords.credit(fes, en.text, en.textWith))
    assertEquals("FES2022b", TideFieldWords.short(fes, fr.text))
    val none = meta.copy(model = null, attribution = " ")
    assertEquals("Marées · calcul Vigie", TideFieldWords.credit(none, fr.text, fr.textWith))
    assertEquals("Tides · computed by Vigie", TideFieldWords.credit(none, en.text, en.textWith))
    assertEquals("Marées", TideFieldWords.short(none, fr.text))
    assertEquals("Tides", TideFieldWords.short(none, en.text))
    // The line of the menu names no model either.
    assertEquals("Onde de marée au large", fr.text(R.string.map_tides_detail))
    assertEquals("Open-ocean tide wave", en.text(R.string.map_tides_detail))
  }
}
