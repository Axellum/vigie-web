package fr.auxfilsdesidees.vigie.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.data.PlacePicture
import fr.auxfilsdesidees.vigie.ui.scene.PhotoState
import fr.auxfilsdesidees.vigie.ui.scene.rememberPlacePhoto
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.HomeBoardView
import fr.auxfilsdesidees.vigie.ui.board.HomeCover
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlin.math.roundToInt

/** The head of a page of the settings: the arrow back and the title. */
@Composable
internal fun SettingsHead(@StringRes title: Int, onBack: () -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), tint = VigieColors.Text) }
    Text(stringResource(title), color = VigieColors.Text, style = MaterialTheme.typography.headlineSmall)
  }
}

/** A page of the settings: its head, whose arrow comes back in sight once the page has moved ([SkyPage]), then its [content]. */
@Composable
internal fun SettingsPage(@StringRes title: Int, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
  SkyPage(onBack = onBack) {
    SettingsHead(title, onBack)
    content()
  }
}

/**
 * A line that opens a page: its [icon], its name, what is chosen there now, under the name ([sub], a line taller) or at its end ([value]), and
 * the chevron.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LinkRow(label: String, value: String = "", @DrawableRes icon: Int? = null, sub: String? = null, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = if (sub != null) 64.dp else 52.dp).padding(horizontal = 4.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (icon != null) {
      Icon(painterResource(icon), contentDescription = null, tint = VigieColors.Text2, modifier = Modifier.size(24.dp))
      Spacer(Modifier.width(14.dp))
    }
    Column(Modifier.weight(1f)) {
      // Under the name where both do not hold on a line: large text, a narrow phone.
      FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(label, color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 8.dp))
        if (value.isNotEmpty()) Text(value, color = VigieColors.Text3, style = MaterialTheme.typography.bodyMedium)
      }
      if (!sub.isNullOrEmpty()) Text(sub, color = VigieColors.Text3, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.padding(start = 4.dp).size(16.dp))
  }
}

/** A line that does something at once: its name alone, greyed when it cannot. */
@Composable
internal fun TapRow(label: String, enabled: Boolean = true, onClick: () -> Unit) {
  Box(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 4.dp),
    contentAlignment = Alignment.CenterStart,
  ) {
    Text(label, color = if (enabled) VigieColors.Text else VigieColors.Text3, style = MaterialTheme.typography.bodyLarge)
  }
}

/** Lines one under the other, with a [RowRule] between two, and the line of the page at their end. */
@Composable
internal fun LineList(content: @Composable ColumnScope.() -> Unit) {
  Column(Modifier.fillMaxWidth().endLine(LocalBleed.current).padding(vertical = 2.dp), content = content)
}

/** The title of a list its lines are dragged in ([OrderedRows]), and how. */
@Composable
internal fun OrderTitle(@StringRes title: Int) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    BlockTitle(stringResource(title))
    Text(stringResource(R.string.order_hint), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(top = 6.dp))
  }
}

/** What a setting does, small under it. */
@Composable
internal fun SettingHint(@StringRes text: Int) {
  Text(stringResource(text), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun RowRule() {
  HorizontalDivider(color = VigieColors.GlassBorder)
}

/** The switch of the settings, green when it is on (what is chosen). [onChange]: where its row does something else; null, the row is what is touched. */
@Composable
internal fun GreenSwitch(on: Boolean, enabled: Boolean = true, onChange: ((Boolean) -> Unit)? = null) {
  val green = BoardPalette.current.accent
  Switch(
    checked = on,
    onCheckedChange = onChange,
    enabled = enabled,
    colors =
      SwitchDefaults.colors(
        checkedThumbColor = BoardPalette.current.onPill,
        checkedTrackColor = green,
        checkedBorderColor = green,
        uncheckedThumbColor = VigieColors.Text3,
        uncheckedTrackColor = VigieColors.Track,
        uncheckedBorderColor = VigieColors.Track,
        disabledCheckedThumbColor = BoardPalette.current.onPill,
        disabledCheckedTrackColor = green.copy(alpha = 0.6f),
        disabledCheckedBorderColor = green.copy(alpha = 0.6f),
      ),
  )
}

/**
 * How many choices stand on a row [width] px wide, [gap] apart, each at least as wide as the longest word of all ([least], the least width of
 * each): all of them when they hold, else even rows, five as three and two.
 */
internal fun rowOf(least: List<Int>, width: Int, gap: Int): Int {
  val n = least.size
  if (n < 2) return 1
  val widest = least.max()
  val most = (n downTo 2).firstOrNull { widest * it + gap * (it - 1) <= width } ?: 1
  val rows = (n + most - 1) / most
  return (n + rows - 1) / rows
}

/** One choice among a few, of the same width side by side and as tall as the tallest; on more rows where a word would be cut ([rowOf]). */
@Composable
internal fun ChoiceRows(content: @Composable () -> Unit) {
  Layout(content, Modifier.fillMaxWidth().selectableGroup()) { options, c ->
    val gap = 6.dp.roundToPx()
    val rows = options.chunked(rowOf(options.map { it.minIntrinsicWidth(Constraints.Infinity) }, c.maxWidth, gap))
    val laid =
      rows.map { row ->
        val w = (c.maxWidth - gap * (row.size - 1)) / row.size
        val h = row.maxOf { it.maxIntrinsicHeight(w) }
        row.map { it.measure(Constraints.fixed(w, h)) }
      }
    layout(c.maxWidth, laid.sumOf { it.first().height } + gap * (laid.size - 1).coerceAtLeast(0)) {
      var y = 0
      laid.forEach { row ->
        row.forEachIndexed { i, p -> p.placeRelative(i * (p.width + gap), y) }
        y += row.first().height + gap
      }
    }
  }
}

/** One choice among a few, side by side ([ChoiceRows]): the one chosen ringed in green over its veil. */
@Composable
internal fun <T> Pills(options: List<T>, chosen: T, label: @Composable (T) -> String, onChoose: (T) -> Unit) {
  ChoiceRows {
    options.forEach { o ->
      val on = o == chosen
      val shape = RoundedCornerShape(12.dp)
      Box(
        Modifier.clip(shape)
          .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.08f), shape)
          .border(1.5.dp, if (on) chosenEdge else Color.Transparent, shape)
          .selectable(selected = on, role = Role.RadioButton) { onChoose(o) }
          .heightIn(min = 44.dp)
          .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(label(o), color = if (on) chosenWords else VigieColors.Text, fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center)
      }
    }
  }
}

/** The name of a choice over its [pills]. */
@Composable
internal fun Choice(@StringRes title: Int, pills: @Composable () -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(stringResource(title), color = VigieColors.Text2, style = MaterialTheme.typography.labelLarge)
    pills()
  }
}

/**
 * Where a line of a list goes when it is dragged by [dy] px from [from]: past a neighbour once over half of its height. [heights]: those
 * of the lines, in their order.
 */
internal fun dropIndex(heights: List<Int>, from: Int, dy: Float): Int {
  var to = from
  var gone = 0f
  if (dy > 0) while (to < heights.lastIndex && dy > gone + heights[to + 1] / 2f) { gone += heights[to + 1]; to++ }
  else while (to > 0 && -dy > gone + heights[to - 1] / 2f) { gone += heights[to - 1]; to-- }
  return to
}

/**
 * A list put in order by the handle of its lines: the line follows the finger, the others make room, [onMove] is told where it was let
 * go. A screen reader moves a line up or down by its actions. [name]: what it says of the handle's line; [row]: the line, after its handle.
 */
@Composable
internal fun <T> OrderedRows(items: List<T>, id: (T) -> String, name: @Composable (T) -> String, onMove: (Int, Int) -> Unit, row: @Composable (Int, T) -> Unit) {
  val heights = remember { mutableStateMapOf<String, Int>() }
  // The line held, by its name: a list changed meanwhile (the account) moves it, or takes it away.
  var heldKey by remember { mutableStateOf<String?>(null) }
  var dy by remember { mutableFloatStateOf(0f) }
  val list by rememberUpdatedState(items)
  val move by rememberUpdatedState(onMove)
  fun heldAt() = heldKey?.let { k -> list.indexOfFirst { id(it) == k } } ?: -1
  fun sizes() = list.map { heights[id(it)] ?: 0 }
  Column {
    items.forEachIndexed { i, item ->
      val k = id(item)
      key(k) {
        val at by rememberUpdatedState(i)
        DisposableEffect(Unit) { onDispose { if (heldKey == k) heldKey = null } }
        val up = stringResource(R.string.order_up)
        val down = stringResource(R.string.order_down)
        val said = stringResource(R.string.order_move, name(item))
        Column(
          Modifier.zIndex(if (heldKey == k) 1f else 0f)
            .onSizeChanged { heights[k] = it.height }
            .graphicsLayer {
              val held = heldAt()
              if (held < 0) return@graphicsLayer
              val h = sizes()
              val to = dropIndex(h, held, dy)
              translationY =
                when {
                  i == held -> dy
                  i in (held + 1)..to -> -(h.getOrElse(held) { 0 }).toFloat()
                  i in to until held -> h.getOrElse(held) { 0 }.toFloat()
                  else -> 0f
                }
            }
        ) {
          if (i > 0) RowRule()
          Row(
            Modifier.fillMaxWidth().then(if (heldKey == k) Modifier.background(VigieColors.palette.grounds.first(), RoundedCornerShape(8.dp)) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            // A line alone has no order to change.
            if (items.size > 1) Box(
              Modifier.size(36.dp, 48.dp)
                .pointerInput(Unit) {
                  detectVerticalDragGestures(
                    onDragStart = {
                      heldKey = k
                      dy = 0f
                    },
                    onDragEnd = {
                      val from = heldAt()
                      heldKey = null
                      if (from >= 0) dropIndex(sizes(), from, dy).let { if (it != from) move(from, it) }
                    },
                    onDragCancel = { heldKey = null },
                  ) { change, by ->
                    change.consume()
                    dy += by
                  }
                }
                .semantics {
                  contentDescription = said
                  customActions =
                    listOfNotNull(
                      if (at > 0) CustomAccessibilityAction(up) { move(at, at - 1); true } else null,
                      if (at < list.lastIndex) CustomAccessibilityAction(down) { move(at, at + 1); true } else null,
                    )
                },
              contentAlignment = Alignment.Center,
            ) {
              val dot = VigieColors.Text3
              Canvas(Modifier.size(10.dp, 18.dp)) {
                for (r in 0..2) for (c in 0..1) drawCircle(dot, 1.6.dp.toPx(), Offset(size.width * (0.2f + 0.6f * c), size.height * (0.2f + 0.3f * r)))
              }
            }
            Box(Modifier.weight(1f)) { row(i, item) }
          }
        }
      }
    }
  }
}

/** A setting on or off: its name, what it does ([hint]) and its switch, the whole row to tap; [enabled] false keeps it as it is (the last block). */
@Composable
internal fun SwitchRow(label: String, on: Boolean, enabled: Boolean = true, hint: String? = null, onChange: (Boolean) -> Unit) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).toggleable(value = on, enabled = enabled, role = Role.Switch) { onChange(it) }.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = if (hint != null) 8.dp else 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      Text(label, color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge)
      if (hint != null) Text(hint, color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.width(8.dp))
    GreenSwitch(on, enabled)
  }
}

/** The height the small Accueil of the settings may take, in dp; less on a phone held sideways ([previewHeight]). */
private const val PREVIEW_HEIGHT = 190

/** Three tenths of a [screen] (dp) at most: it stays in view above the settings, which a phone held sideways must still show. */
internal fun previewHeight(screen: Int): Int = minOf(PREVIEW_HEIGHT, screen * 3 / 10)

/** Where the blocks of the small Accueil go to its second column, for the least height; their number for a single column. */
internal fun previewSplit(heights: List<Int>): Int = (1..heights.size).minByOrNull { maxOf(heights.take(it).sum(), heights.drop(it).sum()) } ?: 0

/**
 * « APERÇU · BIARRITZ »: the Accueil of the place shown, as the settings make it, drawn small: the real blocks in their order, on two
 * columns ([previewSplit]) to be read in little height, each laid out at the width of the
 * page and scaled to hold in [previewHeight]. Nothing in it is touched, and a screen reader hears one name. Nothing before a first read.
 */
@Composable
internal fun LookPreview(viewModel: HomeViewModel, sea: SeaViewModel, nearby: NearbyViewModel, modifier: Modifier = Modifier) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val place = app.choices.currentPlace ?: return
  val state = app.stateOf(place) as? HomeState.Ready ?: return
  val snap = state.snapshot
  val now = rememberWallNowUtc()
  val title = stringResource(R.string.look_preview, snap.place.label)
  val shape = RoundedCornerShape(12.dp)
  Column(
    modifier.fillMaxWidth().border(1.5.dp, VigieColors.GlassBorder, shape).padding(10.dp).clearAndSetSemantics { contentDescription = title },
    verticalArrangement = Arrangement.spacedBy(6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    // In the middle: the way back of the page, once its head is gone, stands over the corner.
    Box(Modifier.fillMaxWidth().padding(horizontal = 40.dp), contentAlignment = Alignment.Center) { BlockTitle(title) }
    // Drawn afresh when a unit changes: the blocks keep the words they have written.
    val settings by AppSettingsStore.of(LocalContext.current).settings.collectAsStateWithLifecycle()
    val drawing = HomeCover.chosen(rememberHomeDrawing(place, snap.point.serverUtc, sea, nearby), place.picture, place.place)
    val photo = rememberPlacePhoto(place.picture as? PlacePicture.Photo).takeUnless { it == PhotoState.Missing }
    val drawn = (drawing as? HomeCover.Drawing.Of)?.place
    val covered = drawing != HomeCover.Drawing.None || photo != null
    val look = lookAt(place).let { if (covered) it else it.uncovered }
    val (extras, _) = homeExtras(state, place, look, now, remember { HomeHour() }, sea, nearby, opens = null, choices = app.choices, drawing = drawing)
    val picture = if (covered) homePicture(drawing, place, snap.point, now, null, look.againstYesterday, sea, nearby) else null
    val height = previewHeight(LocalConfiguration.current.screenHeightDp)
    Layout(
      // The small drawing has its own edges: its strips stop at them.
      content = {
        CompositionLocalProvider(LocalBleed provides 0.dp) {
          // The picture of the page is over every block, whatever their order is.
          if (picture != null) key("picture", settings) { SmallCover(drawn, picture, photo) }
          HomeLook.rows(look.drawn).forEach { row -> key(row, settings) { Box { HomeBoardView(snap.point, now, look = look.copy(blocks = row.toSet()), extras = extras, covered = covered) } } }
        }
      },
      modifier = Modifier.fillMaxWidth(),
    ) { measurables, c ->
      val gap = 8.dp.roundToPx()
      val blocks = measurables.map { it.measure(Constraints(minWidth = c.maxWidth, maxWidth = c.maxWidth)) }.filter { it.height > 0 }
      val split = previewSplit(blocks.map { it.height + gap })
      val columns = listOf(blocks.take(split), blocks.drop(split)).filter { it.isNotEmpty() }
      val tall = columns.maxOfOrNull { col -> col.sumOf { it.height + gap } - gap } ?: 0
      // Two columns and the space between them hold in the width.
      val k = minOf((c.maxWidth - 2f * gap) / (2f * c.maxWidth), height.dp.toPx() / tall.coerceAtLeast(1))
      val wide = columns.size * c.maxWidth * k + (columns.size - 1) * 2 * gap
      layout(c.maxWidth, (tall * k).roundToInt()) {
        columns.forEachIndexed { n, col ->
          val x = (c.maxWidth - wide) / 2 + n * (c.maxWidth * k + 2 * gap)
          var y = 0f
          col.forEach { block ->
            block.placeWithLayer(x.roundToInt(), y.roundToInt()) {
              scaleX = k
              scaleY = k
              transformOrigin = TransformOrigin(0f, 0f)
            }
            y += (block.height + gap) * k
          }
        }
      }
    }
  }
}
