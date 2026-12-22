package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.PortSide
import fr.auxfilsdesidees.vigie.data.TidePorts
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which ports get a label and on which side, as the site's `tidePins.test.ts`. */
class TidePinsTest {
  private fun pin(id: String, x: Float, y: Float) = PinAt(TidePorts.byId(id)!!, x, y, 120f)

  private fun sides(ports: List<PinAt>, covers: List<DpBox> = emptyList()) = TidePins.place(ports, 400f, 400f, covers).map { it.port.id to it.side }

  @Test
  fun `keeps the first ports, on the side they have room for, and the others as a point`() {
    assertEquals(
      // No room for Biarritz on its right, the edge of the map; the two sides of Le Havre are under the label of Brest.
      listOf("brest" to PortSide.Left, "biarritz" to PortSide.Left, "le-havre" to null),
      sides(listOf(pin("le-havre", 100f, 100f), pin("brest", 250f, 100f), pin("biarritz", 385f, 300f))),
    )
  }

  @Test
  fun `covers the point of no other port`() {
    assertEquals(listOf("brest" to null, "le-havre" to null), sides(listOf(pin("brest", 200f, 104f), pin("le-havre", 190f, 100f))))
  }

  @Test
  fun `leaves out a port that is not in view`() {
    assertEquals(emptyList<Any>(), sides(listOf(pin("brest", -5f, 100f))))
  }

  @Test
  fun `writes no label under the search or the bar of the tides`() {
    val bar = DpBox(0f, 250f, 330f, 400f)
    assertEquals(listOf("brest" to PortSide.Top), sides(listOf(pin("brest", 200f, 240f)), listOf(bar)))
    assertEquals(listOf("brest" to null), sides(listOf(pin("brest", 200f, 300f)), listOf(bar)))
  }
}
