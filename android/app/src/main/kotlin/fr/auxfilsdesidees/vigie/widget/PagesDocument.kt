package fr.auxfilsdesidees.vigie.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.graphics.Bitmap
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.compose.remote.core.operations.TouchExpression
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation
import androidx.compose.remote.core.semantics.AccessibleComponent
import androidx.compose.remote.core.semantics.CoreSemantics
import androidx.compose.remote.creation.CreationDisplayInfo
import androidx.compose.remote.creation.Rc
import androidx.compose.remote.creation.RemoteComposeContext
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.actions.HostAction
import androidx.compose.remote.creation.actions.ValueFloatExpressionChange
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.SemanticsModifier
import androidx.compose.remote.creation.profile.RcPlatformProfiles
import fr.auxfilsdesidees.vigie.R

/**
 * Pages one above the other, as tall as the widget each, that the finger moves one at a time and that never rest between
 * two: a Remote Compose document, which the launcher plays itself on Android 17.
 *
 * Glance 1.3 has such a list (`VerticalScrollMode.SnapScrollMatchHeight`), and it was used first. Tried on a phone on
 * 2026-12-22, it stops between two pages, and stays so: when the launcher takes a slow finger for a long press, it cancels the
 * gesture, nothing brings the page back, and the next gestures count their page from there. Here the rest is a whole number of pages by construction: at each touch the page under the
 * finger is rounded and gives the two ends of the gesture, one page before and one after, and a cancelled gesture ends as
 * one whose finger is lifted, on the nearest page.
 *
 * The launcher of Android 17 keeps a vertical swipe for itself (the list of apps, the notifications) unless the widget is one
 * document and nothing else, or holds a list (`LauncherAppWidgetHostView.onLayout`): ours stands inside a layout of Glance, so
 * [R.layout.widget_pages] holds an empty list beside it. Without it no page moves, which only a launcher shows.
 */
@RequiresApi(37)
@SuppressLint("RestrictedApi")
internal object PagesDocument {
  /** A page: its [picture], what a screen reader says of it, and where a tap goes; or [tiles] side by side, a tap each. */
  class Page(val picture: Bitmap, val spoken: String?, val tap: PendingIntent?, val tiles: List<Tile> = emptyList())

  /** A part of a page with its own tap, from [left] to [right] in pixels. */
  class Tile(val left: Int, val right: Int, val spoken: String, val tap: PendingIntent)

  /** [pages] on a widget of [width] × [height] pixels, over [ground], which does not move; [app] is the package of the app. */
  fun remoteViews(app: String, width: Int, height: Int, density: Float, ground: Bitmap?, pages: List<Page>): RemoteViews {
    val taps = LinkedHashMap<Int, PendingIntent>()
    val bytes = bytes(width, height, density, ground, pages, taps)
    val document =
      RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(bytes)).build()).apply {
        for ((id, tap) in taps) setOnClickPendingIntent(id, tap)
      }
    // An update is played on the views already there: without the removal, each one would add its document over the last.
    return RemoteViews(app, R.layout.widget_pages).apply {
      removeAllViews(R.id.widget_pages_document)
      addView(R.id.widget_pages_document, document)
    }
  }

  private fun bytes(width: Int, height: Int, density: Float, ground: Bitmap?, pages: List<Page>, taps: MutableMap<Int, PendingIntent>): ByteArray {
    fun on(modifier: RecordingModifier, tap: PendingIntent?, spoken: String?, context: RemoteComposeContext): RecordingModifier {
      if (spoken != null) modifier.then(SemanticsModifier(CoreSemantics(context.writer.textCreateId(spoken), if (tap != null) AccessibleComponent.Role.BUTTON.ordinal.toByte() else AccessibleComponent.Role.IMAGE.ordinal.toByte(), 0, 0, 0, true, tap != null)))
      if (tap != null) {
        val id = FIRST_TAP + taps.size
        taps[id] = tap
        modifier.onClick(HostAction(id))
      }
      return modifier
    }
    val document =
      RemoteComposeContext(CreationDisplayInfo(width, height, density.toInt()), "", RcPlatformProfiles.WIDGETS_V7) {
        val pictures = pages.map { addBitmap(it.picture) }
        val list = RecordingModifier().fillMaxSize()
        if (pages.size > 1) snap(list, this, pages.size - 1, height.toFloat())
        val under = ground?.let { addBitmap(it) }
        root {
          box(RecordingModifier().fillMaxSize(), BoxLayout.START, BoxLayout.TOP) {
            if (under != null) image(RecordingModifier().fillMaxSize(), under, Rc.ImageScale.FILL_BOUNDS, 1f)
            column(list, ColumnLayout.START, ColumnLayout.TOP) {
              pages.forEachIndexed { i, page ->
                box(on(RecordingModifier().width(width).height(height), page.tap, page.spoken, this), BoxLayout.START, BoxLayout.TOP) {
                  image(RecordingModifier().fillMaxSize(), pictures[i], Rc.ImageScale.FIT, 1f)
                  if (page.tiles.isNotEmpty())
                    row(RecordingModifier().fillMaxSize(), RowLayout.START, RowLayout.TOP) {
                      var x = 0
                      for (tile in page.tiles) {
                        // The room before it: a box moved by an offset is drawn there, and still answers where it was.
                        box(RecordingModifier().width(tile.left - x).height(height))
                        box(on(RecordingModifier().width(tile.right - tile.left).height(height), tile.tap, tile.spoken, this))
                        x = tile.right
                      }
                    }
                }
              }
            }
          }
        }
      }
    val buffer = document.buffer.buffer
    return buffer.buffer.copyOf(buffer.size)
  }

  /** The finger on [modifier]: [last] is the number of the last page, [height] the height of one. */
  private fun snap(modifier: RecordingModifier, context: RemoteComposeContext, last: Int, height: Float) {
    val round = Rc.FloatExpression.ROUND
    val add = Rc.FloatExpression.ADD
    val sub = Rc.FloatExpression.SUB
    val mul = Rc.FloatExpression.MUL
    val div = Rc.FloatExpression.DIV
    val min = Rc.FloatExpression.MIN
    val max = Rc.FloatExpression.MAX
    with(context) {
      // The page shown, 1.5 half-way between the second and the third.
      val at = reserveFloatVariable()
      val lo = addFloatConstant(0f)
      val hi = addFloatConstant(1f)
      val steps = addFloatConstant(1f)
      val before = floatExpression(at, round, 1f, sub, 0f, max)
      val after = floatExpression(at, round, 1f, add, last.toFloat(), min)
      val between = floatExpression(at, round, 1f, add, last.toFloat(), min, at, round, 1f, sub, 0f, max, sub)
      val shown = floatExpression(at, height, mul)
      modifier.then(
        object : RecordingModifier.Element {
          override fun write(writer: RemoteComposeWriter) {
            ScrollModifierOperation.apply(writer.buffer.buffer, 0, shown, writer.reserveFloatVariable(), writer.reserveFloatVariable())
            // Moves nothing: a scroll without an expression of its own is not drawn where [shown] says.
            writer.buffer.addTouchExpression(Utils.idFromNan(writer.reserveFloatVariable()), 0f, 0f, 0f, 0f, 0, floatArrayOf(0f), TouchExpression.STOP_INSTANTLY, null, null)
            writer.buffer.addContainerEnd()
            // The one that moves the pages is on the column itself and not within its scroll, where Glance has it: a cancelled
            // gesture ends an expression of the first kind as a finger lifted there, and forgets one of the second.
            writer.buffer.addTouchExpression(
              Utils.idFromNan(at),
              0f,
              lo,
              hi,
              0f,
              0,
              floatArrayOf(0f, Rc.Touch.POSITION_Y, height, div, sub),
              TouchExpression.STOP_NOTCHES_EVEN,
              floatArrayOf(steps),
              writer.easing(SETTLE_S, MAX_ACCELERATION, MAX_VELOCITY),
            )
          }
        }
      )
      fun set(name: Float, value: Float) = ValueFloatExpressionChange(Utils.idFromNan(name), Utils.idFromNan(value))
      modifier.onTouchDown(set(steps, between), set(lo, before), set(hi, after))
    }
  }

  private const val FIRST_TAP = 0x5601

  // How a page settles once the finger is up: the figures of Glance's own list, whose pace was good on a phone.
  private const val SETTLE_S = 0.6f
  private const val MAX_ACCELERATION = 1f
  private const val MAX_VELOCITY = 0.5f
}
