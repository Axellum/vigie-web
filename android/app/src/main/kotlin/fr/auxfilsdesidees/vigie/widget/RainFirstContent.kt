package fr.auxfilsdesidees.vigie.widget

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.VerticalScrollMode
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.auxfilsdesidees.vigie.R

/**
 * The rain-first widget ([ExpressWidget]): one page at a time, each as tall as the widget ([RainFirst], [RainArt]). Where the
 * launcher can (Android 17), the finger moves one whole page and the list never rests between two; before, the system
 * has only a free list, and the pages follow each other in it. [still]: the first page alone, for the picture of the widget
 * list, which nobody scrolls.
 */
@Composable
internal fun RainFirstBody(content: Content, appWidgetId: Int, appearance: WidgetAppearance, shortcutCfg: ShortcutConfig, pictures: WidgetPictures, still: Boolean = false) {
  val context = LocalContext.current
  val size = LocalSize.current
  val colors = remember(appearance, context.resources.configuration.uiMode) { WidgetColors.resolve(context, appearance) }
  val ready = content as? Content.Ready
  val whole =
    when (content) {
      is Content.Ready -> null
      is Content.Waiting -> WidgetIntents.placeIntent(context, content.key)
      else -> WidgetIntents.chooseIntent(context, appWidgetId)
    }
  val pad = if (ready != null) 0.dp else 10.dp
  TranslucentShell(colors = colors, cornerDp = 24.dp, paddingH = pad, paddingV = pad, wholeClick = whole, surfaceSide = if (canSnap()) 640f else RainArt.GROUND) {
    when (content) {
      is Content.Waiting -> WidgetFallbackMessage(content.name, context.getString(R.string.loading), colors)
      is Content.Gone -> WidgetFallbackMessage(content.name, context.getString(R.string.widget_gone), colors)
      is Content.NoPlace -> WidgetFallbackMessage(null, context.getString(R.string.widget_no_place), colors)
      is Content.Ready -> RainFirstPages(content, colors, shortcutCfg, size.width.value, size.height.value, pictures, still)
    }
  }
}

/** Whether the launcher can move a list one whole page at a time: Android 17 (Glance's snap scrolling, tried on it only). */
internal fun canSnap(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= 37

@Composable
private fun RainFirstPages(ready: Content.Ready, colors: WidgetColors, shortcutCfg: ShortcutConfig, w: Float, h: Float, pictures: WidgetPictures, still: Boolean) {
  val context = LocalContext.current
  val french = isFrenchLocale(context)
  // The pages are chosen for the size they are painted at: at another one a page could be missing, or say the hours twice.
  val (pw, ph) = pictures.size(w, h)
  val shortcuts =
    remember(shortcutCfg, ready.ctx, pw) {
      with(ready.ctx) { shortcutCfg.resolve(((pw - 28) / 36).toInt().coerceIn(1, 4), hasSpots, hasNearBeach, hasNearSki, hasSavedRoutes, hasAlerts) }
    }
  val pages =
    remember(ready, pw, ph, shortcuts.size, french) {
      RainFirst.pages(ready.view, RainFirst.width(pw), RainFirst.stacked(ready.view, ph), ready.ctx.activeRoute, shortcuts.size, french)
    }
  if (still) {
    val picture = remember(ready, colors) { RainArt.page(context, ready.view, pages, 0, pw, ph, colors) }
    Image(ImageProvider(picture), RainArt.spoken(context, ready.view, pages.first()), GlanceModifier.fillMaxSize(), contentScale = ContentScale.Fit)
    return
  }
  val snap = canSnap()
  val mode = if (snap) VerticalScrollMode.SnapScrollMatchHeight(LocalSize.current.height) else VerticalScrollMode.Normal
  // Under the finger Glance draws dots of its own at the right end of a snapping list, whatever colour they are given: the
  // list goes past the edge of the widget, and they with it. The pages carry theirs, there at rest too.
  LazyColumn(mode, if (snap) GlanceModifier.width((w + PAST_EDGE).dp).fillMaxHeight() else GlanceModifier.fillMaxSize()) {
    pages.forEachIndexed { i, page ->
      item(itemId = i + 1L) {
        val tap = intent(context, page, ready.key)
        Box((if (snap) GlanceModifier.width(w.dp) else GlanceModifier.fillMaxWidth()).height(h.dp).let { if (tap != null) it.clickable(actionStartActivity(tap)) else it }, contentAlignment = Alignment.Center) {
          if (page == RainFirst.Page.Shortcuts) {
            ShortcutsPage(ready, shortcuts, colors, h)
            val dots = pictures.of(ready.view, listOf("dots", pages.size, i, ph, colors)) { RainArt.dotsOnly(context, pages.size, i, ph, colors) }
            Row(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.End) { Image(ImageProvider(dots), null, GlanceModifier.width(RainArt.DOTS_WIDTH.dp).fillMaxHeight()) }
          } else {
            val picture = pictures.of(ready.view, listOf(page, pages.size, i, pw, ph, colors, french)) { RainArt.page(context, ready.view, pages, i, pw, ph, colors) }
            Image(ImageProvider(picture), RainArt.spoken(context, ready.view, page), GlanceModifier.fillMaxSize(), contentScale = ContentScale.Fit)
          }
        }
      }
    }
  }
}

/** How far (dp) a snapping list goes past the right edge of the widget. */
private const val PAST_EDGE = 40f

private fun intent(context: Context, page: RainFirst.Page, key: String): Intent? =
  when (page) {
    is RainFirst.Page.Rain -> WidgetIntents.rainIntent(context, key)
    is RainFirst.Page.Notice -> page.headline.tap?.let { WidgetIntents.flashIntent(context, it, key) } ?: WidgetIntents.placeIntent(context, key)
    RainFirst.Page.Hours -> WidgetIntents.hoursIntent(context, key)
    RainFirst.Page.Now, RainFirst.Page.Days -> WidgetIntents.placeIntent(context, key)
    RainFirst.Page.Shortcuts -> null
  }

/** The last page: the pages of the app chosen for this widget, a tile each. */
@Composable
private fun ShortcutsPage(ready: Content.Ready, shortcuts: List<WidgetShortcut>, colors: WidgetColors, h: Float) {
  val context = LocalContext.current
  val route = ready.ctx.activeRoute
  val routeId = route?.first?.id ?: ready.ctx.firstRoute?.id
  val tall = minOf(h - 20, 92f)
  Row(GlanceModifier.fillMaxWidth().height(tall.dp).padding(start = 12.dp, end = 22.dp), verticalAlignment = Alignment.CenterVertically) {
    shortcuts.forEachIndexed { i, s ->
      if (i > 0) Spacer(GlanceModifier.width(6.dp))
      Column(
        GlanceModifier.defaultWeight()
          .height(tall.dp)
          .cornerRadius(16.dp)
          .background(ColorProvider(colors.chipBg))
          .clickable(actionStartActivity(WidgetIntents.shortcutIntent(context, s, ready.key, routeId, route?.second?.direction))),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Its name is read once: from the words under it, or from the icon where there is no room for them.
        Image(ImageProvider(shortcutIconRes(s)), if (tall >= 58) null else shortcutLabel(context, s), GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(ColorProvider(colors.accent)))
        if (tall >= 58) {
          Spacer(GlanceModifier.height(4.dp))
          Text(shortcutLabel(context, s), style = TextStyle(color = ColorProvider(colors.text), fontSize = 11.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center), maxLines = 1)
        }
      }
    }
  }
}
