package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.PathParser
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The icons copied from the Home Assistant card (`FamilyIconData.kt`) read whole: every weather the home page can show has
 * its drawing, every shape is one the small reader draws, every mask it points to is there. No Android in these tests: the
 * outlines are parsed, not turned into paths.
 */
class FamilyIconsTest {
  private val drawn = setOf("g", "mask", "circle", "rect", "path", "polygon", "line")

  private fun walk(n: SvgNode, f: (SvgNode) -> Unit) {
    f(n)
    n.kids.forEach { walk(it, f) }
  }

  @Test
  fun `the twenty icons of the family are there`() {
    assertEquals(
      setOf(
        "soleil", "lune", "eclaircies", "nuit_nuageuse", "couvert", "brouillard", "bruine", "pluie", "pluie_forte", "pluie_verglacante",
        "averses", "averses_nuit", "averses_violentes", "neige", "neige_forte", "grains_de_neige", "averses_neige", "averses_neige_nuit",
        "orage", "orage_grele",
      ),
      MERIDIEN_ICONS.keys,
    )
    assertEquals(setOf("parapluie", "secheresse", "montagne", "fleur", "flamme", "danger"), CARD_GLYPHS.keys)
  }

  @Test
  fun `a drawing is worked out once for its colours, and again for others`() {
    // Its two layers alone, without a shape: no outline is made here.
    val root = SvgReader.read("""<mask id="hole"></mask><g mask="url(#hole)"><g></g></g>""")
    fun ink(color: Color) = SvgInk(mapOf("cloud" to color), SvgStyle0("none", "currentColor", 2f, color))
    val white = root.strokes(ink(Color.White))
    assertEquals(listOf(true, false), white.map { it.opens })
    assertSame(white, root.strokes(ink(Color.White)))
    assertNotSame(white, root.strokes(ink(Color.Red)))
    // A colour that fades: those of its steps do not pile up, and the drawing stays the same.
    repeat(100) { assertEquals(2, root.strokes(ink(Color.White.copy(alpha = it / 100f))).size) }
    assertNotSame(white, root.strokes(ink(Color.White)))
  }

  @Test
  fun `every weather code shows an icon, by day and by night`() {
    for (code in 0..99) {
      val kind = HomeBoard.wmoKind(code)
      assertTrue("code $code → $kind", kind in MERIDIEN_ICONS)
      val night = HomeBoard.atNight(kind, false)
      assertTrue("code $code at night → $night", night in MERIDIEN_ICONS)
    }
  }

  @Test
  fun `every drawing reads into shapes the reader knows, with its masks`() {
    for ((name, svg) in MERIDIEN_ICONS + CARD_GLYPHS) {
      val root = SvgReader.read(svg)
      val masks = HashSet<String>()
      val wanted = HashSet<String>()
      var shapes = 0
      walk(root) { n ->
        if (n === root) return@walk
        assertTrue("$name: <${n.tag}>", n.tag in drawn)
        if (n.tag == "mask") n.attrs["id"]?.let(masks::add)
        n.attrs["mask"]?.let { wanted += it.removePrefix("url(#").removeSuffix(")") }
        when (n.tag) {
          "path" -> assertTrue("$name: empty path", PathParser().parsePathString(n.attrs.getValue("d")).toNodes().isNotEmpty())
          "circle" -> assertTrue("$name: circle without r", n.attrs["r"]?.toFloatOrNull() != null)
          "polygon" -> assertEquals("$name: odd polygon", 0, n.attrs.getValue("points").trim().split(Regex("[\\s,]+")).size % 2)
        }
        if (n.tag != "g" && n.tag != "mask") shapes++
      }
      assertTrue("$name draws nothing", shapes > 0)
      assertTrue("$name: masks $wanted not in $masks", masks.containsAll(wanted))
    }
  }

  @Test
  fun `concurrent reads of icons and glyphs share one parsed node per key`() {
    val threads = 8
    val rounds = 50
    val pool = Executors.newFixedThreadPool(threads)
    val start = CountDownLatch(1)
    val done = CountDownLatch(threads)
    val errors = java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
    val iconNames = MERIDIEN_ICONS.keys.toList()
    val glyphNames = CARD_GLYPHS.keys.toList()
    val seenIcons = java.util.concurrent.ConcurrentHashMap<String, SvgNode>()
    val seenGlyphs = java.util.concurrent.ConcurrentHashMap<String, SvgNode>()

    try {
      repeat(threads) {
        pool.submit {
          try {
            start.await()
            repeat(rounds) {
              for (name in iconNames) {
                val node = requireNotNull(FamilyIcons.icon(name)) { "missing icon $name" }
                val first = seenIcons.putIfAbsent(name, node)
                if (first != null) assertSame("icon $name parsed twice", first, node)
              }
              for (name in glyphNames) {
                val node = requireNotNull(FamilyIcons.glyph(name)) { "missing glyph $name" }
                val first = seenGlyphs.putIfAbsent(name, node)
                if (first != null) assertSame("glyph $name parsed twice", first, node)
              }
              assertNull(FamilyIcons.icon("unknown-icon"))
              assertNull(FamilyIcons.glyph("unknown-glyph"))
            }
          } catch (t: Throwable) {
            errors += t
          } finally {
            done.countDown()
          }
        }
      }
      start.countDown()
      assertTrue("timed out waiting for icon threads", done.await(15, TimeUnit.SECONDS))
      assertTrue("unexpected errors: $errors", errors.isEmpty())
    } finally {
      pool.shutdownNow()
    }
  }
}
