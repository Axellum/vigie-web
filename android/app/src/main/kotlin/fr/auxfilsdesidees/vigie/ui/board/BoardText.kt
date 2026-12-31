package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/** The measurer of the bands of hours and days, and what it measures for. */
private class BoardText(val resolver: FontFamily.Resolver, val density: Density, val direction: LayoutDirection) {
  val measurer = TextMeasurer(resolver, density, direction, cacheSize = 512)

  fun fits(resolver: FontFamily.Resolver, density: Density, direction: LayoutDirection) = this.resolver === resolver && this.density == density && this.direction == direction
}

private var last: BoardText? = null

/**
 * One [TextMeasurer] for the bands of hours and days of every page, on the thread of the screen. They write the same few numbers over and over, some 200 texts a
 * band: one of its own a band, with the eight texts Compose keeps, laid nearly all of them out again each time a page was made or read afresh.
 */
@Composable
internal fun rememberBoardMeasurer(): TextMeasurer {
  val resolver = LocalFontFamilyResolver.current
  val density = LocalDensity.current
  val direction = LocalLayoutDirection.current
  return remember(resolver, density, direction) { (last?.takeIf { it.fits(resolver, density, direction) } ?: BoardText(resolver, density, direction).also { last = it }).measurer }
}
