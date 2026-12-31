package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Room
import org.junit.Assert.assertEquals
import org.junit.Test

class PageFrameTest {
  @Test
  fun the_margins_are_thin_and_never_under_the_rounded_corners() {
    assertEquals(12, sideOf(Room.Normal))
    assertEquals(8, sideOf(Room.Compact))
    assertEquals(18, sideOf(Room.Airy))
  }

  /** A head 200 px tall at 900 px down its page, over a frise: a block of 1 800 px, under a clock whose room is 145 px. */
  private fun at(scrolled: Int) = held(scrolled, top = 900, bar = 145, whole = 1800, head = 200)

  @Test
  fun a_head_stays_where_it_is_until_it_reaches_the_clock() {
    assertEquals(Held(0, 0), at(0))
    assertEquals(Held(0, 0), at(755))
  }

  @Test
  fun once_held_its_ground_goes_up_with_the_move_and_never_past_the_top_of_the_screen() {
    // 60 px further, the 60 px over the head are its own place left empty: its ground covers them and nothing before the block.
    assertEquals(Held(60, 60), at(815))
    assertEquals(Held(145, 145), at(900))
    assertEquals(Held(1000, 145), at(1755))
  }

  @Test
  fun the_end_of_the_block_pushes_it_away() {
    assertEquals(Held(1600, 145), at(2400))
    assertEquals(Held(1600, 145), at(5000))
  }

  @Test
  fun a_block_shorter_than_its_head_never_moves_it() {
    assertEquals(0, held(5000, top = 900, bar = 145, whole = 150, head = 200).down)
  }

  @Test
  fun a_speed_never_breaks_in_two_lines() {
    assertEquals("rafales à 60 km/\u2060h vers 22 h", Units.unbroken("rafales à 60 km/h vers 22 h"))
    assertEquals("Pas de pluie.", Units.unbroken("Pas de pluie."))
    assertEquals("12 m/\u2060s, 8 kn", Units.unbroken("12 m/s, 8 kn"))
  }
}
