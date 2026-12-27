package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * The blocks of the Accueil its place alone does not fill (the day and its hours, the sea, the surf, the mountain): the page that holds
 * the board reads what they need. [has]: whether a block has something to draw here; the others leave their room. [draw] draws one, a
 * small tile at the size it is given.
 */
internal class HomeExtras(val has: (HomeBlock) -> Boolean, val draw: @Composable (HomeBlock, Modifier) -> Unit)

/** A small tile of the sea, the surf or the mountain, half as wide as the page: as the tiles of the Pistes page. */
@Composable
internal fun HomeTileView(t: HomeTiles.Tile, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
  val pal = BoardPalette.current
  val shape = RoundedCornerShape(12.dp)
  val ink = pal.nearbyTone(t.tone, t.tempC)
  ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
    Column(
      modifier.clip(shape)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .semantics(mergeDescendants = true) {}
        .border(1.5.dp, pal.rule, shape)
        .padding(horizontal = 10.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      TileTitle(t.title, pal)
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        t.level?.let {
          Box(Modifier.size(28.dp).background(ink, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Text("$it", color = pal.onPill, fontSize = fs(16f), fontWeight = FontWeight.Bold)
          }
        }
        Text(
          buildAnnotatedString {
            withStyle(SpanStyle(color = ink, fontWeight = FontWeight.Bold)) { append(t.value) }
            t.unit?.let { withStyle(SpanStyle(color = pal.t2, fontWeight = FontWeight.Medium, fontSize = fs(13f))) { append(" $it") } }
          },
          // A sentence (« Basse à 12 h 49 ») is written smaller than a figure, to hold on its line.
          fontSize = fs(if (t.value.length > 8) 17f else 24f),
          lineHeight = fs(28f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      t.lines.forEach { Text(it, color = pal.t2, fontSize = fs(12f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
  }
}

@Composable
private fun TileTitle(text: String, pal: BoardPalette, more: String? = null) {
  Text(
    buildAnnotatedString {
      withStyle(SpanStyle(color = pal.t3, fontWeight = FontWeight.Bold, letterSpacing = 0.06.em)) { append(text.uppercase(NearbyBoard.upperLocale())) }
      if (more != null) withStyle(SpanStyle(color = pal.t4, fontWeight = FontWeight.Medium)) { append(" · $more") }
    },
    fontSize = fs(11f),
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
  )
}

/** The waves, the swell and the wind of a beach at the hour under way, as the first tiles of its page; [name] says which beach. */
@Composable
internal fun SwellBlock(b: Beach, name: String?, now: Long, modifier: Modifier = Modifier) {
  val pal = BoardPalette.current
  ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      TileTitle(HomeTiles.title(HomeBlock.Swell), pal, name)
      BoxWithConstraints { TilesView(maxWidth.value, pal) { level -> SeaBoard.seaTiles(b, now, level) } }
    }
  }
}

/** Whether the scene of the beach has something to draw at [at]: its waves, its tide or its sky. */
internal fun Beach.hasScene(at: Long): Boolean = SeaScene.seaAt(this, at) != null || SeaScene.airAt(this, at) != null

/**
 * The living scene of a beach at [at], the hour the page shows ([then]: not now): its light, its sun and its moon where they stand over
 * [p], its clouds and its rain (those of the weather [code] the page shows), its waves and its tide. The room of the scene is there before the beach is read; an hour the forecast does
 * not reach keeps the last one, under a word that says so. Without figures: the blocks beside it have them.
 */
@Composable
internal fun BeachScene(beach: Beach?, p: PointNow, code: Int?, at: Long, then: Boolean, failed: Boolean, modifier: Modifier = Modifier) {
  val pal = BoardPalette.current
  BoxWithConstraints(modifier.fillMaxWidth()) {
    val w = maxWidth.value
    val known = beach?.hasScene(at) == true
    val kept = remember(beach) { longArrayOf(at) }
    if (known) kept[0] = at
    val shown = kept[0]
    if (beach == null) Box(Modifier.fillMaxWidth().height((w * SeaScene.RATIO).dp).background(VigieColors.Ink.copy(alpha = 0.05f), RoundedCornerShape(12.dp)))
    else {
      val m = remember(beach, shown, code) { SeaScene.moment(beach, shown).under(code) }
      val light = remember(p.lat, p.lon, p.utcOffsetS, p.moonPasses, shown) { SeaScene.light(p, shown) }
      val moon = remember(p.moonPasses, shown / 86_400) { HomeBoard.moonPhase(shown).let { moonLit(40f, it, moonRight(p, shown, it.waxing)) } }
      val words = remember(beach, shown, then, Lang.en) { SeaScene.aria(SeaScene.words(beach, shown, then)) }
      SceneView(m, null, words, w, shown, light, moon)
    }
    val note = if (beach == null) Lang.pick("plage non lue pour le moment", "beach not read for now").takeIf { failed } else HomeThen.nothing().takeIf { !known }
    if (note != null)
      Text(
        note,
        color = pal.text,
        fontSize = fs(12f),
        fontWeight = FontWeight.Bold,
        modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(VigieColors.Sheet.copy(alpha = 0.85f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
      )
  }
}
