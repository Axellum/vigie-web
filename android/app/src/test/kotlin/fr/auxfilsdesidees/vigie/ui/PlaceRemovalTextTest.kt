package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The question before a place is removed says what the server does: the alerts set on the website go with the place. */
class PlaceRemovalTextTest {
  @Test
  fun `removing a place says that its alerts stop, in French and in English`() {
    val fr = LangRes.text("values", "place_remove_text")
    assertTrue(fr, "il en sort aussi, et ses alertes réglées sur le site s'arrêtent." in fr)
    assertFalse(fr, "continuent" in fr)
    val en = LangRes.text("values-en", "place_remove_text")
    assertTrue(en, "it leaves it too, and its alerts set on the website stop." in en)
    assertFalse(en, "go on" in en)
  }
}
