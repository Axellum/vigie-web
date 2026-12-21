package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.LangRes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sources of a tide, their names and their credit in French and in English with the links the API's attribution gives. */
class TideSourcesTest {
  companion object {
    // The API's credits, as vigie-api `app/attribution.py` writes them (`fes2022b`, `refmar_tides`, `eot20`), joined by « | ».
    const val FES =
      "The FES2022 Tide product was funded by CNES, produced by LEGOS, NOVELTIS and CLS and made freely available by AVISO " +
        "(https://doi.org/10.24400/527896/A01-2024.004); coastal constants rounded by Vigie. Not for navigation"
    const val REFMAR = "Calibration of the tide: observations of REFMAR, SHOM (Licence Ouverte 2.0, https://refmar.shom.fr); the correction is calculated by Vigie"
    const val EOT20 =
      "Tides computed by Vigie from the EOT20 ocean tide model (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), " +
        "CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/); constants kept near the coasts and rounded by Vigie. Not for navigation"
    const val DOI_FES = "https://doi.org/10.24400/527896/A01-2024.004"
  }

  @After
  fun back() = LangRes.french()

  @Test
  fun `the sources are named with who makes them available, a model not known as written, none when none is said`() {
    assertEquals("FES2022 (AVISO)", TideSources.names("FES2022b"))
    assertEquals("FES2022 (AVISO) et REFMAR (Shom)", TideSources.names(" FES2022b + REFMAR "))
    assertEquals("EOT20", TideSources.names("EOT20"))
    assertEquals("GOT5.6", TideSources.names("GOT5.6"))
    assertNull(TideSources.names(null))
    assertNull(TideSources.names(" "))
    LangRes.english()
    assertEquals("FES2022 (AVISO) and REFMAR (Shom)", TideSources.names("FES2022b + REFMAR"))
  }

  @Test
  fun `the links are the web addresses of the attribution, without what follows them`() {
    assertEquals(listOf(DOI_FES), TideSources.links(FES))
    assertEquals(listOf(DOI_FES, "https://refmar.shom.fr"), TideSources.links("$FES | $REFMAR"))
    assertEquals(listOf("https://doi.org/10.17882/79489", "https://creativecommons.org/licenses/by/4.0/"), TideSources.links(EOT20))
    assertEquals(listOf("https://example.org/a"), TideSources.links("see https://example.org/a."))
    assertEquals(emptyList<String>(), TideSources.links(null))
    assertEquals(emptyList<String>(), TideSources.links("EOT20"))
  }

  @Test
  fun `the credit says who made the model, its licence with its link, and what Vigie changed, in French and in English`() {
    val fes =
      "le produit FES2022 Tide a été financé par le CNES, produit par LEGOS, NOVELTIS et CLS et mis à disposition gratuitement par AVISO " +
        "($DOI_FES) ; constantes côtières arrondies par Vigie"
    assertEquals(fes, TideSources.credit("FES2022b", FES))
    assertEquals(
      "$fes ; calage sur les observations des marégraphes REFMAR du Shom (Licence Ouverte 2.0, https://refmar.shom.fr), correction calculée par Vigie",
      TideSources.credit("FES2022b + REFMAR", "$FES | $REFMAR"),
    )
    assertEquals(
      "modèle EOT20 (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/) ; " +
        "constantes gardées près des côtes et arrondies par Vigie",
      TideSources.credit("EOT20", EOT20),
    )
    LangRes.english()
    assertEquals(
      "the FES2022 Tide product was funded by CNES, produced by LEGOS, NOVELTIS and CLS and made freely available by AVISO ($DOI_FES); " +
        "coastal constants rounded by Vigie; calibrated on the observations of the REFMAR tide gauges of the Shom (Licence Ouverte 2.0, " +
        "https://refmar.shom.fr), the correction calculated by Vigie",
      TideSources.credit("FES2022b + REFMAR", "$FES | $REFMAR"),
    )
    assertEquals(
      "EOT20 model (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/); " +
        "constants kept near the coasts and rounded by Vigie",
      TideSources.credit("EOT20", EOT20),
    )
  }

  @Test
  fun `without a link in the attribution none is written, and a model not known keeps the attribution as the API writes it`() {
    // No attribution, or one without its link: the words without a link, and no empty brackets.
    for (a in listOf(null, "FES2022b")) {
      val c = TideSources.credit("FES2022b", a)!!
      assertFalse(c, "http" in c || "()" in c || "( " in c)
      assertTrue(c, c.endsWith("AVISO ; constantes côtières arrondies par Vigie"))
    }
    assertEquals("modèle EOT20 (Hart-Davis et al. 2021, DGFI-TUM, SEANOE), CC BY 4.0 ; constantes gardées près des côtes et arrondies par Vigie", TideSources.credit("EOT20", null))
    // A model the app does not know, or none: the attribution itself; neither: nothing.
    assertEquals("GOT5.6, its own credit", TideSources.credit("GOT5.6", " GOT5.6, its own credit "))
    assertEquals(FES, TideSources.credit(null, FES))
    assertNull(TideSources.credit("GOT5.6", null))
    assertNull(TideSources.credit(null, " "))
  }

  @Test
  fun `the link a credit opens is the first of its sources the attribution gives`() {
    assertEquals(DOI_FES, TideSources.link("FES2022b", FES))
    assertEquals(DOI_FES, TideSources.link("FES2022b + REFMAR", "$FES | $REFMAR"))
    assertEquals("https://refmar.shom.fr", TideSources.link("FES2022b + REFMAR", REFMAR))
    assertEquals("https://doi.org/10.17882/79489", TideSources.link("EOT20", EOT20))
    // Not a link of another source, nor one of a model the app does not know.
    assertNull(TideSources.link("EOT20", FES))
    assertNull(TideSources.link("GOT5.6", FES))
    assertNull(TideSources.link("FES2022b", null))
  }
}
