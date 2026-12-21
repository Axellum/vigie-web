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
    // The link to the AVISO licence, which the API may add to the credit of FES2022 (vigie-api `app/data/README.md`).
    const val LICENCE_AVISO = "https://www.aviso.altimetry.fr/fileadmin/documents/data/License_Aviso.pdf"
    // The short credits of a point, in French, as a beach's sheet writes them.
    const val POINT_FES = "FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, doi.org/10.24400/527896/A01-2024.004, constantes arrondies)"
    const val POINT_REFMAR = "REFMAR (Shom, Licence Ouverte 2.0, refmar.shom.fr)"
  }

  @After
  fun back() = LangRes.french()

  @Test
  fun `the sources are named with who makes them available, one not known as written, none when none is said`() {
    assertEquals("FES2022 (AVISO)", TideSources.names("FES2022b"))
    assertEquals("FES2022 (AVISO) et REFMAR (Shom)", TideSources.names(" FES2022b + REFMAR "))
    assertEquals("EOT20", TideSources.names("EOT20"))
    assertEquals("GOT5.6", TideSources.names("GOT5.6"))
    // A source the app does not know beside one it knows is kept.
    assertEquals("FES2022 (AVISO) et GOT5.6", TideSources.names("FES2022b + GOT5.6"))
    assertNull(TideSources.names(null))
    assertNull(TideSources.names(" "))
    assertNull(TideSources.names(" + "))
    LangRes.english()
    assertEquals("FES2022 (AVISO) and REFMAR (Shom)", TideSources.names("FES2022b + REFMAR"))
  }

  @Test
  fun `the links are the web addresses of the attribution, without what follows them`() {
    assertEquals(listOf(DOI_FES), TideSources.links(FES))
    assertEquals(listOf(DOI_FES, "https://refmar.shom.fr"), TideSources.links("$FES | $REFMAR"))
    assertEquals(listOf("https://doi.org/10.17882/79489", "https://creativecommons.org/licenses/by/4.0/"), TideSources.links(EOT20))
    assertEquals(listOf("https://example.org/a"), TideSources.links("see https://example.org/a."))
    assertEquals(listOf(LICENCE_AVISO), TideSources.links("(Issue 20: <$LICENCE_AVISO>)"))
    assertEquals(emptyList<String>(), TideSources.links(null))
    assertEquals(emptyList<String>(), TideSources.links("EOT20"))
  }

  @Test
  fun `the tide of a point names its sources in short, with their makers, licence and links, in French and in English`() {
    assertEquals(POINT_FES, TideSources.pointNames("FES2022b", FES))
    assertEquals("$POINT_FES et $POINT_REFMAR", TideSources.pointNames("FES2022b + REFMAR", "$FES | $REFMAR"))
    assertEquals(
      "EOT20 (Hart-Davis et al. 2021, DGFI-TUM, doi.org/10.17882/79489, CC BY 4.0, creativecommons.org/licenses/by/4.0, constantes arrondies)",
      TideSources.pointNames("EOT20", EOT20),
    )
    // The AVISO licence, once the API gives its link.
    assertEquals(
      "FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, doi.org/10.24400/527896/A01-2024.004, licence aviso.altimetry.fr/fileadmin/documents/data/" +
        "License_Aviso.pdf, constantes arrondies)",
      TideSources.pointNames("FES2022b", "$FES (AVISO License Agreement: $LICENCE_AVISO)"),
    )
    // Short: about 150 characters with REFMAR, where the API's credits are 280.
    assertTrue(TideSources.pointNames("FES2022b + REFMAR", "$FES | $REFMAR")!!.length <= 160)
    // Nothing left to say beside them.
    assertNull(TideSources.rawCredit("FES2022b + REFMAR", "$FES | $REFMAR"))
    LangRes.english()
    assertEquals(
      "FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, doi.org/10.24400/527896/A01-2024.004, constants rounded) and $POINT_REFMAR",
      TideSources.pointNames("FES2022b + REFMAR", "$FES | $REFMAR"),
    )
  }

  @Test
  fun `the grid of the map says who made the model, its licence with its links, and that Vigie extracted and rounded it`() {
    val fes =
      "le produit FES2022 Tide a été financé par le CNES, produit par LEGOS, NOVELTIS et CLS et mis à disposition gratuitement par AVISO " +
        "($DOI_FES) ; extrait et arrondi par Vigie"
    assertEquals(fes, TideSources.gridCredit("FES2022b", FES))
    assertEquals(
      "modèle EOT20 (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/) ; " +
        "extrait et arrondi par Vigie",
      TideSources.gridCredit("EOT20", EOT20),
    )
    assertEquals(
      "le produit FES2022 Tide a été financé par le CNES, produit par LEGOS, NOVELTIS et CLS et mis à disposition gratuitement par AVISO " +
        "($DOI_FES), licence AVISO ($LICENCE_AVISO) ; extrait et arrondi par Vigie",
      TideSources.gridCredit("FES2022b", "$FES (AVISO License Agreement: $LICENCE_AVISO)"),
    )
    // The coastal constants are the points' (a beach), not the open-ocean grid's.
    for (c in listOf(TideSources.gridCredit("FES2022b", FES)!!, TideSources.gridCredit("EOT20", EOT20)!!)) assertFalse(c, "côt" in c)
    LangRes.english()
    assertEquals(
      "the FES2022 Tide product was funded by CNES, produced by LEGOS, NOVELTIS and CLS and made freely available by AVISO ($DOI_FES); " +
        "extracted and rounded by Vigie",
      TideSources.gridCredit("FES2022b", FES),
    )
    assertEquals(
      "EOT20 model (Hart-Davis et al. 2021, DGFI-TUM, SEANOE, https://doi.org/10.17882/79489), CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/); " +
        "extracted and rounded by Vigie",
      TideSources.gridCredit("EOT20", EOT20),
    )
  }

  @Test
  fun `without a link in the attribution none is written, and no empty brackets`() {
    for (a in listOf(null, "FES2022b")) {
      val point = TideSources.pointNames("FES2022b", a)!!
      val grid = TideSources.gridCredit("FES2022b", a)!!
      for (c in listOf(point, grid)) assertFalse(c, "http" in c || "doi" in c || "()" in c || "( " in c || ", ," in c)
      assertEquals("FES2022 (AVISO, CNES/LEGOS/NOVELTIS/CLS, constantes arrondies)", point)
      assertTrue(grid, grid.endsWith("par AVISO ; extrait et arrondi par Vigie"))
    }
    assertEquals("REFMAR (Shom, Licence Ouverte 2.0)", TideSources.pointNames("REFMAR", null))
    assertEquals("EOT20 (Hart-Davis et al. 2021, DGFI-TUM, CC BY 4.0, constantes arrondies)", TideSources.pointNames("EOT20", null))
    assertEquals("modèle EOT20 (Hart-Davis et al. 2021, DGFI-TUM, SEANOE), CC BY 4.0 ; extrait et arrondi par Vigie", TideSources.gridCredit("EOT20", null))
  }

  @Test
  fun `what the app cannot say all of, the attribution says as the API writes it`() {
    // A source the app does not know, alone or beside one it knows: its name kept, and the API's credit of all of them.
    assertEquals("GOT5.6, its own credit", TideSources.gridCredit("GOT5.6", " GOT5.6, its own credit "))
    assertEquals("FES2022 (AVISO) et GOT5.6", TideSources.pointNames("FES2022b + GOT5.6", "$FES | GOT5.6, its own credit"))
    assertEquals("$FES | GOT5.6, its own credit", TideSources.rawCredit("FES2022b + GOT5.6", "$FES | GOT5.6, its own credit"))
    assertEquals("$FES | GOT5.6, its own credit", TideSources.gridCredit("FES2022b + GOT5.6", "$FES | GOT5.6, its own credit"))
    // A link of the attribution no source of the app claims (the API's credit changed since): its words, not the app's.
    val moved = "$FES; see the terms at https://example.org/terms"
    assertEquals("FES2022 (AVISO)", TideSources.pointNames("FES2022b", moved))
    assertEquals(moved, TideSources.rawCredit("FES2022b", moved))
    assertEquals(moved, TideSources.gridCredit("FES2022b", moved))
    // The credit of another model than the one named: as the API writes it.
    assertEquals(FES, TideSources.gridCredit("EOT20", FES))
    // No model: the attribution itself; neither: nothing.
    assertEquals(FES, TideSources.gridCredit(null, FES))
    assertEquals(FES, TideSources.rawCredit(null, FES))
    assertNull(TideSources.gridCredit("GOT5.6", null))
    assertNull(TideSources.gridCredit(null, " "))
    assertNull(TideSources.rawCredit("GOT5.6", " "))
    assertNull(TideSources.rawCredit("FES2022b", FES))
    assertNull(TideSources.rawCredit("FES2022b", null))
  }

  @Test
  fun `the link a credit opens is its first source's, as the attribution gives it, else the attribution's first`() {
    assertEquals(DOI_FES, TideSources.link("FES2022b", FES))
    assertEquals(DOI_FES, TideSources.link("FES2022b + REFMAR", "$FES | $REFMAR"))
    assertEquals(DOI_FES, TideSources.link("FES2022b", "(AVISO License Agreement: $LICENCE_AVISO) $FES"))
    assertEquals("https://refmar.shom.fr", TideSources.link("FES2022b + REFMAR", REFMAR))
    assertEquals("https://doi.org/10.17882/79489", TideSources.link("EOT20", EOT20))
    // Of two links of the same source, the first, in the words as in the link opened.
    val twice = "$FES (also https://doi.org/10.24400/527896/A01-2024.005)"
    assertEquals(DOI_FES, TideSources.link("FES2022b", twice))
    assertEquals(POINT_FES, TideSources.pointNames("FES2022b", twice))
    // What the app cannot say all of: the first link of the attribution as the API writes it.
    assertEquals("https://example.org/a", TideSources.link("GOT5.6", "GOT5.6 (https://example.org/a), https://example.org/b"))
    assertEquals(DOI_FES, TideSources.link("FES2022b", "$FES; see https://example.org/terms"))
    assertNull(TideSources.link("GOT5.6", "GOT5.6"))
    assertNull(TideSources.link("FES2022b", null))
  }
}
