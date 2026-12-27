package fr.auxfilsdesidees.vigie.widget

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.auxfilsdesidees.vigie.R

/**
 * Shared Technical adaptive widget engine used by [FriseWidget] and [PlaceWidget]:
 * - Uses the app's modern `HomeStrips` graphs (3-level clouds, temperature curves, light curve in W/m²,
 *   logarithmic radar-colored rain columns, lightning bolts, wind arrows & colored gusts).
 * - Fills 100% of available width & height at every size (1, 2, 3, 4+ rows), surfacing progressively richer
 *   blocks on each added row without shrinking text to 0.7x.
 * - Vertical finger scrolling (`LazyColumn`) gives full access to all upcoming hours (up to 72h) and days (up to 14d).
 */
@Composable
internal fun TechnicalAdaptiveBody(
  content: Content,
  appWidgetId: Int,
  appearance: WidgetAppearance,
  forecast: BoardWidget.Forecast,
  preferFullCard: Boolean,
  pictures: WidgetPictures,
) {
  val context = LocalContext.current
  val size = LocalSize.current
  val tier = WidgetLayout.tier(size.height.value)
  val colors = remember(appearance, context.resources.configuration.uiMode) { WidgetColors.resolve(context, appearance) }
  val fallbackClick =
    when (content) {
      is Content.Ready -> null
      is Content.Waiting -> WidgetIntents.placeIntent(context, content.key)
      else -> WidgetIntents.chooseIntent(context, appWidgetId)
    }

  val padH = if (tier == WidgetLayout.HeightTier.OneRow) 10.dp else 12.dp
  val padV = if (tier == WidgetLayout.HeightTier.OneRow) 6.dp else 10.dp
  val corner = if (tier == WidgetLayout.HeightTier.OneRow) 20.dp else 24.dp

  TranslucentShell(
    colors = colors,
    cornerDp = corner,
    paddingH = padH,
    // On one row the content goes up by 3 dp: under it, when the data was read.
    paddingV = if (tier == WidgetLayout.HeightTier.OneRow) padV - 3.dp else padV,
    // Taller, it is the margin that grows: the words stood on the edge.
    paddingBottom = padV + 3.dp,
    wholeClick = fallbackClick,
    view = (content as? Content.Ready)?.view,
  ) {
    when (content) {
      is Content.Waiting -> WidgetFallbackMessage(content.name, context.getString(R.string.loading), colors)
      is Content.Gone -> WidgetFallbackMessage(content.name, context.getString(R.string.widget_gone), colors)
      is Content.NoPlace -> WidgetFallbackMessage(null, context.getString(R.string.widget_no_place), colors)
      is Content.Ready ->
        TechnicalAdaptiveReady(
          ready = content,
          colors = colors,
          tier = tier,
          forecast = forecast,
          preferFullCard = preferFullCard,
          roomW = (size.width.value - padH.value * 2).coerceAtLeast(140f),
          roomH = (size.height.value - padV.value * 2 - (if (tier == WidgetLayout.HeightTier.OneRow) 0f else 3f)).coerceAtLeast(48f),
          pictures = pictures,
        )
    }
  }
}

@Composable
private fun TechnicalAdaptiveReady(
  ready: Content.Ready,
  colors: WidgetColors,
  tier: WidgetLayout.HeightTier,
  forecast: BoardWidget.Forecast,
  preferFullCard: Boolean,
  roomW: Float,
  roomH: Float,
  pictures: WidgetPictures,
) {
  val context = LocalContext.current
  val french = isFrenchLocale(context)
  val view = ready.view
  val hourChunks = remember(view, roomW) { WidgetLayout.hourStripChunks(view.point, view.now, roomW, maxChunks = 4) }
  val dayChunks = remember(view, roomW) { WidgetLayout.dayStripChunks(view.point, view.now, roomW, maxChunks = 3) }
  val daysFirst = forecast == BoardWidget.Forecast.Days && dayChunks.isNotEmpty()

  val hourBlocks =
    remember(view, hourChunks, roomW, colors.isLight, french) {
      // The blocks hang on the width only: the sizes of the same width share them ([WidgetPictures]).
      pictures.of(view, listOf("hours", roomW, colors, french)) {
        hourChunks.mapIndexed { idx, slice ->
          BoardArt.hourStripBitmap(context, view, slice, roomW, colors, french, highlightFirst = idx == 0)
        }
      }
    }
  val dayBlocks =
    remember(view, dayChunks, roomW, colors.isLight, french) {
      pictures.of(view, listOf("days", roomW, colors, french)) {
        dayChunks.map { days ->
          BoardArt.dayStripBitmap(context, view, days, roomW, colors, highlightFirst = days.firstOrNull()?.today == true)
        }
      }
    }
  val rainBlock =
    remember(view, roomW, colors.isLight, french) {
      pictures.of(view, listOf("rain", roomW, colors, french)) { BoardArt.rainTileBitmap(context, view, roomW, colors) }
    }
  val seasonBlock =
    remember(view, roomW, colors.isLight, french) {
      pictures.of(view, listOf("season", roomW, colors, french)) { BoardArt.seasonPillBitmap(context, view, roomW, colors) }
    }

  // What the card shows without scrolling ([WidgetLayout.fold]).
  val tall = tier == WidgetLayout.HeightTier.ThreeRows || tier == WidgetLayout.HeightTier.FourPlusRows
  val rowForecast =
    remember(view, daysFirst) {
      BoardWidget.drawable(view.point, view.now, if (daysFirst) BoardWidget.Forecast.Days else BoardWidget.Forecast.Hours, afterBox = view.rain != null)
    }
  val fold =
    remember(view, roomW, roomH, rainBlock, seasonBlock, hourBlocks, dayBlocks, daysFirst) {
      val (now, facts) = BoardArt.nowHeights(view, roomW)
      val first = (if (daysFirst) dayBlocks + hourBlocks else hourBlocks + dayBlocks).firstOrNull()
      WidgetLayout.fold(
        room = roomH,
        now = now,
        facts = facts,
        rain = rainBlock?.let { it.heightDp + BLOCK_GAP } ?: 0f,
        season = seasonBlock?.let { it.heightDp + SEASON_GAP } ?: 0f,
        strip = first?.let { it.heightDp + STRIP_WORDS },
        row = rowForecast != null,
      )
    }
  // The frise is there for the forecast: it keeps its own drawing as long as the card has no room for any.
  val useFriseHero =
    tier == WidgetLayout.HeightTier.OneRow ||
      (!preferFullCard && (tier == WidgetLayout.HeightTier.TwoRows || !fold.forecast))
  val showFacts = tall && fold.facts
  val seasonFirst = !tall || fold.season
  val rowBlock =
    fold.rowDp?.takeIf { tall }?.let { h ->
      remember(view, roomW, h, rowForecast, colors.isLight, french) {
        rowForecast?.let { f -> pictures.of(view, listOf("row", roomW, h, f, colors, french)) { BoardArt.forecastRowBitmap(context, view, roomW, h, f, colors) } }
      }
    }

  // The first title of the strips, not alone at the foot: the frise fills the height by itself.
  val lead =
    remember(view, roomW, roomH, fold, useFriseHero, showFacts, seasonFirst, rainBlock, seasonBlock, rowBlock) {
      if (useFriseHero) 0f
      else {
        val (now, facts) = BoardArt.nowHeights(view, roomW)
        val rain = rainBlock?.let { it.heightDp + BLOCK_GAP } ?: 0f
        val season = seasonBlock?.takeIf { seasonFirst }?.let { it.heightDp + SEASON_GAP } ?: 0f
        val row = rowBlock?.let { it.heightDp + WidgetLayout.ROW_GAP } ?: 0f
        WidgetLayout.underFold(roomH - now - (if (showFacts) facts else 0f) - rain - season - row)
      }
    }

  LazyColumn(GlanceModifier.fillMaxSize()) {
    if (useFriseHero) {
      // 1-row (both widgets), or a Frise too low for a card with its forecast: crisp full-bleed frise filling 100% of the initial viewport.
      item(itemId = 10L) {
        val heroBmp =
          remember(view, roomW, roomH, tier, forecast, colors.isLight, french) {
            pictures.of(view, listOf("frise", roomW, roomH, tier, forecast, colors, french)) {
              BoardArt.friseFittedBitmap(
                context = context,
                v = view,
                wDp = roomW,
                hDp = roomH,
                oneRow = tier == WidgetLayout.HeightTier.OneRow,
                forecast = forecast,
                colors = colors,
              )
            }
          }
        Image(
          ImageProvider(heroBmp),
          contentDescription = BoardWidget.describe(view),
          modifier =
            GlanceModifier.fillMaxWidth()
              .height(roomH.dp)
              .clickable(actionStartActivity(WidgetIntents.placeIntent(context, ready.key))),
          contentScale = ContentScale.FillBounds,
        )
      }
      // Below the fold: full technical facts + season pill + modern app strips (all hours & days).
      if (seasonBlock != null) {
        item(itemId = 25L) {
          TechnicalImageBlock(seasonBlock, WidgetIntents.placeIntent(context, ready.key), topPad = 8.dp)
        }
      }
    } else {
      // 2-row PlaceWidget, or 3+/4+ rows (both widgets): modular technical dashboard filling 100% width,
      // with full weather facts surfaced automatically from 3 rows upwards.
      item(itemId = 10L) {
        val nowBlock =
          remember(view, roomW, showFacts, colors.isLight, french) {
            pictures.of(view, listOf("now", roomW, showFacts, colors, french)) {
              BoardArt.nowBlockBitmap(context, view, roomW, showFacts, colors)
            }
          }
        TechnicalImageBlock(nowBlock, WidgetIntents.placeIntent(context, ready.key), topPad = 0.dp)
      }
      if (rainBlock != null) {
        item(itemId = 20L) {
          TechnicalImageBlock(rainBlock, WidgetIntents.rainIntent(context, ready.key), topPad = BLOCK_GAP.dp)
        }
      }
      if (seasonBlock != null && seasonFirst) {
        item(itemId = 25L) {
          TechnicalImageBlock(seasonBlock, WidgetIntents.placeIntent(context, ready.key), topPad = SEASON_GAP.dp)
        }
      }
      if (rowBlock != null) {
        item(itemId = 27L) {
          val tap = if (rowForecast == BoardWidget.Forecast.Hours) WidgetIntents.hoursIntent(context, ready.key) else WidgetIntents.placeIntent(context, ready.key)
          TechnicalImageBlock(rowBlock, tap, topPad = WidgetLayout.ROW_GAP.dp)
        }
      }
    }

    // Modern HomeStrips slices: respect the widget's preferred forecast order (Hours first or Days first).
    if (daysFirst) {
      if (dayBlocks.isNotEmpty()) {
        item(itemId = 30L) {
          TechnicalSectionHeader(context.getString(R.string.widget_page_days), colors, lead)
        }
        itemsIndexed(dayBlocks, itemId = { i, _ -> 200L + i }) { _, block ->
          TechnicalStripBlock(block, colors, WidgetIntents.placeIntent(context, ready.key))
        }
      }
      if (hourBlocks.isNotEmpty()) {
        item(itemId = 40L) {
          TechnicalSectionHeader(context.getString(R.string.widget_page_hours), colors)
        }
        itemsIndexed(hourBlocks, itemId = { i, _ -> 100L + i }) { _, block ->
          TechnicalStripBlock(block, colors, WidgetIntents.hoursIntent(context, ready.key))
        }
      }
    } else {
      if (hourBlocks.isNotEmpty()) {
        item(itemId = 40L) {
          TechnicalSectionHeader(context.getString(R.string.widget_page_hours), colors, lead)
        }
        itemsIndexed(hourBlocks, itemId = { i, _ -> 100L + i }) { _, block ->
          TechnicalStripBlock(block, colors, WidgetIntents.hoursIntent(context, ready.key))
        }
      }
      if (dayBlocks.isNotEmpty()) {
        item(itemId = 30L) {
          TechnicalSectionHeader(context.getString(R.string.widget_page_days), colors)
        }
        itemsIndexed(dayBlocks, itemId = { i, _ -> 200L + i }) { _, block ->
          TechnicalStripBlock(block, colors, WidgetIntents.placeIntent(context, ready.key))
        }
      }
    }

    // What left its room to the row of the forecast is under the strips.
    if (!useFriseHero && tall && !showFacts) {
      item(itemId = 300L) {
        val fullNow =
          remember(view, roomW, colors.isLight, french) {
            pictures.of(view, listOf("now", roomW, true, colors, french)) { BoardArt.nowBlockBitmap(context, view, roomW, facts = true, colors = colors) }
          }
        TechnicalImageBlock(fullNow, WidgetIntents.placeIntent(context, ready.key), topPad = 10.dp)
      }
    }
    if (!useFriseHero && seasonBlock != null && !seasonFirst) {
      item(itemId = 320L) {
        TechnicalImageBlock(seasonBlock, WidgetIntents.placeIntent(context, ready.key), topPad = SEASON_GAP.dp)
      }
    }

    // For compact hero modes, also surface full Now + facts at the bottom of the scroll deck.
    if (useFriseHero) {
      item(itemId = 300L) {
        val fullNow =
          remember(view, roomW, colors.isLight, french) {
            pictures.of(view, listOf("now", roomW, true, colors, french)) {
              BoardArt.nowBlockBitmap(context, view, roomW, facts = true, colors = colors)
            }
          }
        TechnicalImageBlock(fullNow, WidgetIntents.placeIntent(context, ready.key), topPad = 10.dp)
      }
      if (rainBlock != null) {
        item(itemId = 310L) {
          TechnicalImageBlock(rainBlock, WidgetIntents.rainIntent(context, ready.key), topPad = 7.dp)
        }
      }
    }
  }
}

/** The gaps (dp) over the rain tile and the season, and the height of a strip's heading and title. */
private const val BLOCK_GAP = 8f
private const val SEASON_GAP = 7f
private const val STRIP_WORDS = 42f

@Composable
private fun TechnicalSectionHeader(title: String, colors: WidgetColors, lead: Float = 0f) {
  Text(
    title,
    style = TextStyle(color = ColorProvider(colors.textMuted), fontSize = 10.sp, fontWeight = FontWeight.Bold),
    modifier = GlanceModifier.fillMaxWidth().padding(top = (8f + lead).dp, bottom = 3.dp),
    maxLines = 1,
  )
}

@Composable
private fun TechnicalImageBlock(
  block: BoardArt.DrawnBlock,
  intent: android.content.Intent,
  topPad: androidx.compose.ui.unit.Dp,
) {
  Column(GlanceModifier.fillMaxWidth().padding(top = topPad)) {
    Image(
      ImageProvider(block.bitmap),
      contentDescription = block.title.ifEmpty { null },
      modifier = GlanceModifier.fillMaxWidth().height(block.heightDp.dp).clickable(actionStartActivity(intent)),
      contentScale = ContentScale.FillBounds,
    )
  }
}

@Composable
private fun TechnicalStripBlock(
  block: BoardArt.DrawnBlock,
  colors: WidgetColors,
  intent: android.content.Intent,
) {
  Column(GlanceModifier.fillMaxWidth().padding(bottom = 7.dp).clickable(actionStartActivity(intent))) {
    if (block.title.isNotEmpty()) {
      Text(
        block.title,
        style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 10.sp, fontWeight = FontWeight.Medium),
        modifier = GlanceModifier.padding(bottom = 3.dp),
        maxLines = 1,
      )
    }
    Image(
      ImageProvider(block.bitmap),
      contentDescription = block.title.ifEmpty { null },
      modifier = GlanceModifier.fillMaxWidth().height(block.heightDp.dp),
      contentScale = ContentScale.FillBounds,
    )
  }
}
