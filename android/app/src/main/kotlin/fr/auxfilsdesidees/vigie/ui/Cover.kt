package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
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
import fr.auxfilsdesidees.vigie.ui.board.StripEdge
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.board.toneOf
import fr.auxfilsdesidees.vigie.ui.scene.Room
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.momentOf
import fr.auxfilsdesidees.vigie.ui.theme.StatusBarInk
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/*
 * The cover of a page (chosen by the author on 31/12/2026, « le léger »): the landscape of the place, of the beach or of the ski area at the top of its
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
  /** Under the buttons of the head and the chips; under the figures and the answer. */
  val Button = Color(0xFF0A1C3A).copy(alpha = 0.5f)
  val Chosen = Color(0xFF0C5A45).copy(alpha = 0.85f)
  val ChosenEdge = Color(0xFF5FF0B0)
  val Edge = Color.White.copy(alpha = 0.3f)

  /** Under the bar of the pages. */
  val Track = Color(0xFF0A1C3A).copy(alpha = 0.66f)
  val Plate = Color(0xFF0A1A36)
  val Quiet = Color(0xFFE3EBF5)
  val Veil = Color(0xFF06142E)

  /** The colour of a warning, that of the dark theme whatever the theme is. */
  fun level(level: String?): Color = when (level) { "RED" -> BoardPalette.Dark.red; "ORANGE" -> BoardPalette.Dark.orange; "YELLOW" -> BoardPalette.Dark.yellow; else -> Color.White }

  /** The mark of the warnings on its button, dark whatever the theme. */
  fun mark(status: Vigil.Status, level: String?): Color =
    when (status) {
      Vigil.Status.None -> BoardPalette.Dark.green
      Vigil.Status.Warnings,
      Vigil.Status.LastKnownWarnings -> level(level)
      else -> Color.White
    }

  /** The least light ground a figure of the strip may have: its plate over white snow. */
  val PLATE_GROUNDS = listOf(Plate, TempScale.over(Plate.copy(alpha = PLATE), Color.White))
}

/** How opaque the plate of the figures is, and that of the answer. */
private const val PLATE = 0.86f
private const val ANSWER_PLATE = 0.72f

/**
 * The size of a cover in dp, and the height ([bar]) the status bar of the phone takes of it. [scale]: the dp of a point of its drawing, which has [foot]
 * points of ground under it; [beside]: its words are in two columns, on a phone laid flat.
 */
internal class CoverSize(val w: Float, val h: Float, val bar: Float, private val scale: Float, private val foot: Float, val beside: Boolean = false) {
  /** The room of a picture [high] dp high beyond its drawing: one that had to grow for its words has as much more sky. */
  fun roomFor(high: Float): Room {
    val more = high / scale - Cover.DRAWING
    val under = foot.coerceAtMost(maxOf(0f, more))
    return Room(maxOf(0f, more - under).toDouble(), under.toDouble())
  }

  /** How high the picture is painted (dp): past the [high] it shows where the page is so wide that its drawing would not reach both sides. */
  fun painted(high: Float): Float = maxOf(high, Cover.DRAWING * scale)

  /** How much of what is painted is cut off over what is shown (dp), the rest under it. */
  fun cut(high: Float): Float = (painted(high) - high) * Cover.CUT
}

internal object Cover {
  /** The cover as sketched: 560 points of picture, on a phone 892 high. */
  private const val HEIGHT = 560f
  private const val SHARE = 0.63f
  private const val LEAST = 440f

  /** The sketch had this much of the status bar in it: a higher one, for its camera, gives as much more sky. */
  private const val BAR = 34f

  /** In a window lower than this, a phone laid flat or half of a screen, the picture leaves room for the page under it. */
  private const val LOWEST = 560f
  private const val LOW_SHARE = 0.72f
  private val LOW = 230f..320f

  /** There, words from this width on stand in two columns. */
  private const val BESIDE = 560f

  /** The points of a drawing: its height, and the width past which its land would end inside the picture. */
  const val DRAWING = 400f
  private const val WIDEST = 700f

  /** Of a drawing cut to a lower picture, how much goes over it: the sky more than the ground. */
  const val CUT = 0.6f

  /** Points of ground under the drawing of a mountain, whose village is at its very foot: the figures stand there. */
  private const val FOOT = 50f

  /** Before the hour of the picture is known, over the empty sky of the page. */
  const val WAITING_VEIL = 0.25f

  /** The corner of the card over the foot of the picture. */
  const val CORNER = 18f

  fun size(w: Float, window: Float, bar: Float, mountain: Boolean): CoverSize {
    val foot = if (mountain) FOOT else 0f
    val low = window < LOWEST
    val base = if (low) (window * LOW_SHARE).coerceIn(LOW) else (window * SHARE).coerceIn(LEAST, HEIGHT)
    return CoverSize(w, if (low) base else base + maxOf(0f, bar - BAR), bar, maxOf(base / HEIGHT, w / WIDEST), foot, beside = low && w >= BESIDE)
  }

  /** How dark the veil under the words is, by the light of the scene: the most in full sun, next to nothing at night. */
  fun veil(ask: SceneAsk, lat: Double, lon: Double, mountain: Boolean): Float {
    val light = momentOf(lat, lon, ask.t, ask.offsetS, ask.weather).light
    val sun = if (mountain) 0.60 else 0.54
    val lit = sun * light.day + 0.42 * light.gold + 0.25 * light.night
    val grey = 0.48 * (1 - light.night) + 0.25 * light.night
    return (lit + (grey - lit) * light.grey).toFloat()
  }
}

/** The size of the cover of this page. */
@Composable
internal fun rememberCoverSize(mountain: Boolean): CoverSize {
  val density = LocalDensity.current
  val window = LocalWindowInfo.current.containerSize
  val bar = with(density) { WindowInsets.statusBars.getTop(this).toDp().value }
  return with(density) { remember(window, bar, density.density, mountain) { Cover.size(window.width.toDp().value, window.height.toDp().value, bar, mountain) } }
}

/**
 * A page with its cover: [picture] in the size it is given, a veil of [veil] under the [words] and the [weather] at its top, the [figures] at its foot, then the [card],
 * whose top covers the last points of the picture. The words that need more room than the sketch has make the picture higher, never cut. [alerts]: the
 * warnings in force, over the weather. On a phone laid flat the weather and its [answer] are on the left, the warnings and the figures beside them.
 */
@Composable
internal fun CoverPage(
  size: CoverSize,
  veil: Float,
  picture: @Composable (h: Float, room: Room) -> Unit,
  words: @Composable ColumnScope.() -> Unit,
  weather: @Composable () -> Unit,
  answer: (@Composable () -> Unit)?,
  figures: @Composable () -> Unit,
  alerts: (@Composable () -> Unit)? = null,
  card: @Composable ColumnScope.() -> Unit,
) {
  val density = LocalDensity.current
  val slot = LocalCoverSlot.current
  val scroll = LocalPageScroll.current
  val side = evenSide() + gapSide()
  var h by remember(size.w, size.h, density) { mutableFloatStateOf(size.h) }
  if (slot != null) {
    SideEffect { slot.on = true }
    DisposableEffect(slot) { onDispose { slot.on = false } }
    val past by remember(scroll, density, size) { derivedStateOf { scroll != null && scroll.value > with(density) { (h - Cover.CORNER - size.bar / 2).dp.toPx() } } }
    SideEffect { slot.past = past }
    // The clock and the icons of the phone are white over the picture, as its words; those of the theme again over the card.
    // Those of the page on show, not of one made ready beside it.
    if (LocalPageShown.current) StatusBarInk(dark = past && VigieColors.light)
  }
  Box(Modifier.fillMaxWidth()) {
    Box(Modifier.fillMaxWidth().height(h.dp).clipToBounds()) {
      Box(Modifier.offset(y = -size.cut(h).dp).wrapContentHeight(Alignment.Top, unbounded = true)) { picture(size.painted(h), size.roomFor(h)) }
    }
    var worded by remember { mutableFloatStateOf(0f) }
    val shade = remember { with(density) { 84.dp.toPx() } }
    Box(
      Modifier.fillMaxWidth().height(h.dp).drawBehind {
        val ink = CoverInk.Veil.copy(alpha = veil)
        drawRect(Brush.verticalGradient(listOf(ink, ink.copy(alpha = 0f)), startY = worded, endY = worded + shade))
        // Beside the figures the weather goes down to the foot of the picture: the veil stays on its left half, coming as the other one goes, without an edge.
        if (size.beside)
          drawIntoCanvas {
            it.saveLayer(this.size.toRect(), Paint())
            drawRect(Brush.horizontalGradient(listOf(ink, ink.copy(alpha = 0f)), endX = this.size.width * 0.6f))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = worded, endY = worded + shade), blendMode = BlendMode.DstIn)
            it.restore()
          }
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
          Column(Modifier.onSizeChanged { worded = it.height.toFloat() }.padding(top = headTop(size.bar).dp, start = side, end = side)) {
            words()
            if (!size.beside) {
              if (alerts != null) Box(Modifier.padding(top = 8.dp)) { alerts() }
              weather()
            }
          }
          if (size.beside) {
            Row(Modifier.fillMaxWidth().padding(start = side, end = side, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
              Column(Modifier.weight(1f)) {
                weather()
                answer?.invoke()
              }
              Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                alerts?.invoke()
                figures()
              }
            }
            Spacer(Modifier.height(8.dp))
          } else {
            if (answer != null) Box(Modifier.padding(horizontal = side)) { answer() }
            // Some of the drawing is always free, however large the words are.
            Spacer(Modifier.height(60.dp))
            Spacer(Modifier.weight(1f))
            Box(Modifier.padding(start = side, end = side, bottom = 8.dp)) { figures() }
          }
        }
      }
      val shape = RoundedCornerShape(topStart = Cover.CORNER.dp, topEnd = Cover.CORNER.dp)
      Column(
        Modifier.fillMaxWidth()
          .clip(shape)
          .background(Brush.verticalGradient(VigieColors.palette.grounds))
          .padding(start = side, end = side, top = 10.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = card,
      )
    }
  }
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
  // At its end the row keeps what is left of the gesture, as the strips do: one more swipe on it does not change the place.
  val edge = remember(slide) { StripEdge { slide.maxValue > 0 } }
  val back = LocalOutingsBack.current
  Row(Modifier.nestedScroll(edge).horizontalScroll(slide), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    if (back != null) OutingsBackChip(CoverInk.Button, CoverInk.Edge, Color.White, back)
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

/** The weather in large on a cover: « 11° », the icon and the words of the sky, then [under], where a part may be bold; [spoken]: those for a screen reader, where they have signs in them. */
internal data class CoverWeather(val temp: String?, val kind: String?, val sky: String?, val under: List<Pair<String, Boolean>>, val spoken: String? = null)

/** [onOpen]: what a touch on it opens, said [openLabel] to a screen reader; nothing when null. */
@Composable
internal fun CoverWeatherView(weather: CoverWeather, openLabel: String? = null, onOpen: (() -> Unit)? = null) {
  val touched = if (onOpen == null) Modifier else Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpen)
  Row(Modifier.padding(top = 4.dp).then(touched).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
          modifier = weather.spoken?.let { said -> Modifier.clearAndSetSemantics { contentDescription = said } } ?: Modifier,
        )
    }
  }
}

/** The answer of « J'y vais ou pas ? » on a cover: « Plutôt non  Orages prévus ». [spoken]: the same in one sentence, for a screen reader; [onOpen]: what a touch opens. */
@Composable
internal fun CoverAnswer(words: GoWords, spoken: String, onOpen: (() -> Unit)? = null) {
  val shape = RoundedCornerShape(12.dp)
  Box(
    Modifier.padding(top = 4.dp)
      .clip(shape)
      .background(CoverInk.Plate.copy(alpha = ANSWER_PLATE))
      .then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onOpen))
      .padding(horizontal = 12.dp, vertical = 7.dp)
      .clearAndSetSemantics {
        contentDescription = spoken
        if (onOpen != null) {
          role = Role.Button
          onClick { onOpen(); true }
        }
      }
  ) {
    val rest = listOfNotNull(words.line, words.more?.replaceFirstChar { it.lowercase() }).joinToString(", ")
    // The reason beside the answer, or whole under it.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), itemVerticalAlignment = Alignment.CenterVertically) {
      if (words.head.isNotEmpty()) Text(words.head, fontSize = fs(18f), lineHeight = fs(21f), fontWeight = FontWeight.Bold)
      if (rest.isNotEmpty()) Text(rest, fontSize = fs(13.5f), lineHeight = fs(17f), fontWeight = FontWeight.Medium)
    }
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
          if (f.detail != null) Text(f.detail, color = CoverInk.Quiet, fontSize = fs(12f), lineHeight = fs(14f), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
      }
    }
  }
}
