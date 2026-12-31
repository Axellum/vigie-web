package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.Unsure
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.Words
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IconCertaintyTest {
  private fun days(vararg said: String?) =
    VigieParser.point(
        """{"daily":[${said.withIndex().joinToString(",") { (i, s) -> """{"date":"2026-10-${20 + i}","code":61,"tmin":5,"tmax":9${if (s == null) "" else ""","icon_certainty":$s"""}}""" }}]}"""
      )
      .days

  @After
  fun off() {
    IconCertainty.shown = false
  }

  @Test
  fun `only an icon that is not sure is kept, any other answer says nothing`() {
    assertEquals(listOf(Unsure.Low, Unsure.Medium, null, null, null, null), days("\"low\"", "\"medium\"", "\"high\"", null, "null", "\"other\"").map { it.iconUnsure })
  }

  @Test
  fun `a screen reader says it once the setting is on`() {
    val d = days("\"low\"", "\"high\"")
    val low = { Words.dayCell(20_000, d[0]) }
    assertFalse("sûre" in low())
    IconCertainty.shown = true
    assertTrue(low().endsWith("icône pas sûre\u00A0: dans ce cas, elle a raison 1 fois sur 3"))
    assertFalse("sûre" in Words.dayCell(20_000, d[1]))
  }

  @Test
  fun `the mark stays in the box of the smallest icon of a day`() {
    val size = 28f
    val r = IconCertainty.DP / 2
    assertTrue(IconCertainty.X * size + r <= size && IconCertainty.Y * size - r >= 0)
    // and in its hole
    assertTrue(r < IconCertainty.HOLE * size)
  }
}
