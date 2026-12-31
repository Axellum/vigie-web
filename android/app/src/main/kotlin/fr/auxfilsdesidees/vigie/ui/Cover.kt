package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.ui.board.BeachStar
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.FamilyIcon
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.board.toneOf
import fr.auxfilsdesidees.vigie.ui.scene.Room
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.momentOf
import fr.auxfilsdesidees.vigie.ui.theme.StatusBarInk
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/*
 * The cover of a page (chosen by the author on 31/12/2026, « le léger »): the landscape of the beach or of the ski area at the top of its
 * page, under the bars of the phone, with the head of the page, the weather, the answer of « J'y vais ou pas ? » and three figures laid
 * on it; then the rest of the page, over the foot of the picture. Everything on the picture is white on a dark veil, whatever the theme.
 */

/** Tells the page around ([LocalCoverSlot]) that its content has a cover: it gives it the room under the bars and beside the card. */
internal class CoverSlot {
  var on by mutableStateOf(false)

  /** The page has scrolled past the picture: the bars of the phone are over the card. */
  var past by mutableStateOf(false)
}

internal val LocalCoverSlot = staticCompositionLocalOf<CoverSlot?> { null }

internal object CoverInk {
  /** The side of the round buttons of the head. */
  const val BUTTON = 38

  /** Under the buttons of the head and the chips; under the figures and the answer. */
  val Button = Color(0xFF0A1C3A).copy(alpha = 0.5f)
  val Chosen = Color(0xFF0C5A45).copy(alpha = 0.85f)
  val ChosenEdge = Color(0xFF5FF0B0)
  val Edge = Color.White.copy(alpha = 0.3f)
  val Plate = Color(0xFF0A1A36)
  val Quiet = Color(0xFFE3EBF5)
  val Veil = Color(0xFF06142E)

  /** The mark of the warnings on its button, dark whatever the theme. */
  fun mark(status: Vigil.Status, level: String?): Color =
    when (status) {
      Vigil.Status.None -> BoardPalette.Dark.green
      Vigil.Status.Warnings,
      Vigil.Status.LastKnownWarnings ->
        when (level) { "RED" -> BoardPalette.Dark.red; "ORANGE" -> BoardPalette.Dark.orange; "YELLOW" -> BoardPalette.Dark.yellow; else -> Color.White }
      else -> Color.White
    }

  /** The least light ground a figure of the strip may have: its plate over white snow. */
  val PLATE_GROUNDS = listOf(Plate, TempScale.over(Plate.copy(alpha = PLATE), Color.White))
}

/** How opaque the plate of the figures is, and that of the answer. */
private const val PLATE = 0.86f
private const val ANSWER_PLATE = 0.72f

/** The size of a cover in dp, the picture's [room] beyond its drawing, and the height ([bar]) the status bar of the phone takes of it. */
internal class CoverSize(val w: Float, val h: Float, val bar: Float, private val room: Room) {
  /** The room of a picture [high] dp high: one that had to grow for its words has as much more sky. */
  fun roomFor(high: Float): Room = if (high <= h) room else room.copy(sky = room.sky + (high - h) * room.height / h)
}

internal object Cover {
  /** The cover as sketched: 560 points of picture, on a phone 892 high. */
  private const val HEIGHT = 560f
  private const val SHARE = 0.63f
  private const val LEAST = 440f

  /** The sketch had this much of the status bar in it: a higher one, for its camera, gives as much more sky. */
  private const val BAR = 34f

  /** Wider, or lower, than this a page keeps its drawing in the card: a tablet, a phone laid flat, a small half of a split screen. */
  private const val WIDEST = 600f
  private const val LOWEST = 560f

  /** Points of ground under the drawing of a mountain, whose village is at its very foot: the figures stand there. */
  private const val FOOT = 50f

  /** Before the hour of the picture is known, over the empty sky of the page. */
  const val WAITING_VEIL = 0.25f

  /** The corner of the card over the foot of the picture. */
  const val CORNER = 18f

  fun size(w: Float, window: Float, bar: Float, mountain: Boolean): CoverSize? {
    if (w >= WIDEST || window < LOWEST) return null
    val base = (window * SHARE).coerceIn(LEAST, HEIGHT)
    val more = maxOf(0f, bar - BAR)
    val foot = if (mountain) FOOT else 0f
    val points = HEIGHT - DRAWING - foot + more / (base / HEIGHT)
    return CoverSize(w, base + more, bar, Room(points.toDouble(), foot.toDouble()))
  }

  private const val DRAWING = 400f

  /** How dark the veil under the words is, by the light of the scene: the most in full sun, next to nothing at night. */
  fun veil(ask: SceneAsk, lat: Double, lon: Double, mountain: Boolean): Float {
    val light = momentOf(lat, lon, ask.t, ask.offsetS, ask.weather).light
    val sun = if (mountain) 0.60 else 0.54
    val lit = sun * light.day + 0.42 * light.gold + 0.25 * light.night
    val grey = 0.48 * (1 - light.night) + 0.25 * light.night
    return (lit + (grey - lit) * light.grey).toFloat()
  }
}

/** The size of the cover of this page; null where there is no room for one. */
@Composable
internal fun rememberCoverSize(mountain: Boolean): CoverSize? {
  val density = LocalDensity.current
  val window = LocalWindowInfo.current.containerSize
  val bar = with(density) { WindowInsets.statusBars.getTop(this).toDp().value }
  return with(density) { remember(window, bar, density.density, mountain) { Cover.size(window.width.toDp().value, window.height.toDp().value, bar, mountain) } }
}

/**
 * A page with its cover: [picture] in the size it is given, a veil of [veil] under the [words] at its top, the [figures] at its foot, then the [card],
 * whose top covers the last points of the picture. The words that need more room than the sketch has make the picture higher, never cut.
 */
@Composable
internal fun CoverPage(
  size: CoverSize,
  veil: Float,
  picture: @Composable (h: Float) -> Unit,
  words: @Composable ColumnScope.() -> Unit,
  answer: (@Composable () -> Unit)?,
  figures: @Composable () -> Unit,
  card: @Composable ColumnScope.() -> Unit,
) {
  val density = LocalDensity.current
  val slot = LocalCoverSlot.current
  val scroll = LocalPageScroll.current
  var h by remember(size.h, density) { mutableFloatStateOf(size.h) }
  if (slot != null) {
    SideEffect { slot.on = true }
    DisposableEffect(slot) { onDispose { slot.on = false } }
    val past by remember(scroll, density, size) { derivedStateOf { scroll != null && scroll.value > with(density) { (h - Cover.CORNER - size.bar / 2).dp.toPx() } } }
    SideEffect { slot.past = past }
    // The clock and the icons of the phone are white over the picture, as its words; those of the theme again over the card.
    StatusBarInk(dark = past && VigieColors.light)
  }
  Box(Modifier.fillMaxWidth()) {
    picture(h)
    var worded by remember { mutableFloatStateOf(0f) }
    val shade = remember { with(density) { 84.dp.toPx() } }
    Box(
      Modifier.fillMaxWidth().height(h.dp).drawBehind {
        val ink = CoverInk.Veil.copy(alpha = veil)
        drawRect(Brush.verticalGradient(listOf(ink, ink.copy(alpha = 0f)), startY = worded, endY = worded + shade))
      }
    )
    Column {
      ProvideTextStyle(LocalTextStyle.current.copy(color = Color.White, shadow = with(density) { Shadow(Color.Black.copy(alpha = 0.66f), Offset(0f, 1.dp.toPx()), 2.dp.toPx()) })) {
        Column(
          Modifier.fillMaxWidth()
            .onSizeChanged {
              val need = with(density) { it.height.toDp().value } + Cover.CORNER
              if (need > h + 0.5f) h = need
            }
            .heightIn(min = (size.h - Cover.CORNER).dp)
        ) {
          Column(Modifier.onSizeChanged { worded = it.height.toFloat() }.padding(top = (maxOf(size.bar, 24f) + 2).dp, start = 14.dp, end = 14.dp)) { words() }
          if (answer != null) Box(Modifier.padding(horizontal = 14.dp)) { answer() }
          // Some of the drawing is always free, however large the words are.
          Spacer(Modifier.height(60.dp))
          Spacer(Modifier.weight(1f))
          Box(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) { figures() }
        }
      }
      val shape = RoundedCornerShape(topStart = Cover.CORNER.dp, topEnd = Cover.CORNER.dp)
      Column(
        Modifier.fillMaxWidth()
          .clip(shape)
          .background(Brush.verticalGradient(VigieColors.palette.grounds))
          .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = card,
      )
    }
  }
}

/** What stands behind the clock and the icons of the phone once the page moves under them: two small plates, never a band across the screen. */
@Composable
internal fun BoxScope.CoverPlates(slot: CoverSlot) {
  val scroll = LocalPageScroll.current ?: return
  val density = LocalDensity.current
  val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
  if (!slot.on || top < 20.dp) return
  val ground = if (slot.past) VigieColors.Sheet.copy(alpha = 0.78f) else CoverInk.Veil.copy(alpha = 0.6f)
  val shown = Modifier.graphicsLayer { alpha = (scroll.value / (24 * density.density)).coerceIn(0f, 1f) }
  val y = (top - 26.dp) / 2 + 1.dp
  Box(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = maxOf(y, 0.dp)).size(62.dp, 26.dp).then(shown).background(ground, RoundedCornerShape(50)))
  Box(Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = maxOf(y, 0.dp)).size(88.dp, 26.dp).then(shown).background(ground, RoundedCornerShape(50)))
}

/** The beaches or the ski areas of the page, one chip each on one row that slides; the one shown carries its [star], and is brought in sight: nothing else names it. */
@Composable
internal fun CoverChips(tabs: List<String>, selected: Int, star: BeachStar?, onSelect: (Int) -> Unit) {
  val shape = RoundedCornerShape(50)
  val slide = rememberScrollState()
  var chosen by remember { mutableStateOf<IntRange?>(null) }
  LaunchedEffect(chosen, slide.viewportSize) {
    val at = chosen ?: return@LaunchedEffect
    val seen = slide.viewportSize
    if (seen > 0) if (at.first < slide.value || at.last - at.first > seen) slide.scrollTo(at.first) else if (at.last > slide.value + seen) slide.scrollTo(at.last - seen)
  }
  Row(Modifier.horizontalScroll(slide), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    tabs.forEachIndexed { i, label ->
      val on = i == selected
      Row(
        Modifier.then(if (on) Modifier.onPlaced { val x = it.positionInParent().x.toInt(); chosen = x..x + it.size.width } else Modifier).height(33.dp).clip(shape).background(if (on) CoverInk.Chosen else CoverInk.Button).border(1.dp, if (on) CoverInk.ChosenEdge else CoverInk.Edge, shape),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        val starred = star?.takeIf { on }
        Box(
          Modifier.fillMaxHeight()
            .clickable { onSelect(i) }
            .semantics {
              role = Role.Tab
              this.selected = on
            }
            .padding(start = 11.dp, end = if (starred != null) 2.dp else 11.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(label, fontSize = fs(13f), fontWeight = FontWeight.Medium, maxLines = 1)
        }
        if (starred != null)
          Box(
            Modifier.width(36.dp).fillMaxHeight().clickable(role = Role.Button, onClickLabel = starred.label, onClick = starred.onClick).semantics { contentDescription = starred.label },
            contentAlignment = Alignment.Center,
          ) {
            Icon(painterResource(if (starred.on) R.drawable.ic_star else R.drawable.ic_star_outline), null, tint = Color.White, modifier = Modifier.size(16.dp))
          }
      }
    }
  }
}

/** The weather in large on a cover: « 11° », the icon and the words of the sky, then [under], where a part may be bold. */
internal data class CoverWeather(val temp: String?, val kind: String?, val sky: String?, val under: List<Pair<String, Boolean>>)

@Composable
internal fun CoverWeatherView(weather: CoverWeather) {
  Row(Modifier.padding(top = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    if (weather.temp != null) Text(weather.temp, fontSize = fs(72f), lineHeight = fs(78f), letterSpacing = fs(-3f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
      if (weather.sky != null)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          if (weather.kind != null) FamilyIcon(weather.kind, 34.dp, BoardPalette.Dark)
          Text(weather.sky, fontSize = fs(19f), lineHeight = fs(22f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
      if (weather.under.isNotEmpty())
        Text(
          buildAnnotatedString { weather.under.forEach { (words, bold) -> if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(words) } else append(words) } },
          fontSize = fs(15f),
          lineHeight = fs(19f),
          fontWeight = FontWeight.Medium,
          maxLines = 2,
        )
    }
  }
}

/** The answer of « J'y vais ou pas ? » on a cover: « Plutôt non  Orages prévus ». [spoken]: the same in one sentence, for a screen reader. */
@Composable
internal fun CoverAnswer(words: GoWords, spoken: String) {
  Box(
    Modifier.padding(top = 4.dp)
      .background(CoverInk.Plate.copy(alpha = ANSWER_PLATE), RoundedCornerShape(12.dp))
      .padding(horizontal = 12.dp, vertical = 7.dp)
      .clearAndSetSemantics { contentDescription = spoken }
  ) {
    val rest = listOfNotNull(words.line, words.more?.replaceFirstChar { it.lowercase() }).joinToString(", ")
    Text(
      buildAnnotatedString {
        append(words.head)
        if (rest.isNotEmpty()) withStyle(SpanStyle(fontSize = fs(13.5f), fontWeight = FontWeight.Medium)) { append(if (words.head.isEmpty()) rest else "  $rest") }
      },
      fontSize = fs(18f),
      lineHeight = fs(21f),
      fontWeight = FontWeight.Bold,
    )
  }
}

/** One of the three figures at the foot of a cover: « Vent de mer », « 26 km/h » in its [tone] with the arrow of [deg], « rafales 55 ». */
internal data class CoverFigure(val key: String, val value: String, val detail: String?, val tone: String = "text", val deg: Double? = null)

@Composable
internal fun CoverFigures(figures: List<CoverFigure>) {
  if (figures.isEmpty()) return
  val shape = RoundedCornerShape(14.dp)
  CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(shadow = null)) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(CoverInk.Plate.copy(alpha = PLATE))) {
      figures.forEachIndexed { i, f ->
        if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.18f)))
        val ink = TempScale.readableOn(BoardPalette.Dark.toneOf(f.tone), CoverInk.PLATE_GROUNDS)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}.padding(start = 9.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
          Text(f.key, color = CoverInk.Quiet, fontSize = fs(12f), lineHeight = fs(14f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (f.deg != null) Canvas(Modifier.size(13.dp)) { windArrow(size.width / 2, size.height / 2, size.width / 1.1f, f.deg, ink) }
            Text(f.value, color = ink, fontSize = fs(17f), lineHeight = fs(20f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
          if (f.detail != null) Text(f.detail, color = CoverInk.Quiet, fontSize = fs(12f), lineHeight = fs(14f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
    }
  }
}
