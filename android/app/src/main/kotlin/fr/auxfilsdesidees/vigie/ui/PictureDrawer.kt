package fr.auxfilsdesidees.vigie.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.PlacePicture
import fr.auxfilsdesidees.vigie.ui.board.HomeCover
import fr.auxfilsdesidees.vigie.ui.map.holdsTouches
import fr.auxfilsdesidees.vigie.ui.scene.PhotoCrop
import fr.auxfilsdesidees.vigie.ui.scene.PhotoState
import fr.auxfilsdesidees.vigie.ui.scene.PictureCatalog
import fr.auxfilsdesidees.vigie.ui.scene.PictureKind
import fr.auxfilsdesidees.vigie.ui.scene.keepPhoto
import fr.auxfilsdesidees.vigie.ui.scene.openPhoto
import fr.auxfilsdesidees.vigie.ui.scene.rememberPlacePhoto
import fr.auxfilsdesidees.vigie.ui.theme.StatusBarInk
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * « Image de Lyon » (sketch B, chosen by the author on 01/01/2027): a drawer at the foot of the Accueil of the place, whose picture changes at each
 * touch. Nothing is kept before « Garder ». One's own photo comes from Android's own window: the app asks for no access to the others.
 */

/** The picture being chosen, over the Accueil of the place [key]; and the place just added, whose picture may be changed at once. It outlives a turn of the phone. */
@Stable
internal class PictureChoice(key: String? = null, picture: PlacePicture? = null, photo: PlacePicture.Photo? = null, cutting: String? = null) {
  /** The place whose drawer is open; null, none is. */
  var key by mutableStateOf(key)
    private set

  /** What its Accueil shows meanwhile; null, the landscape the app finds. */
  var picture by mutableStateOf(picture)
    private set

  /** The last photo it had: still there to go back to once a drawing was touched. */
  var photo by mutableStateOf(photo)
    private set

  /** The photo being cut, as Android named it. */
  var cutting by mutableStateOf(cutting)

  /** How much of the foot of the screen the drawer takes (px): the page goes up by what it hides of the picture. */
  var hides by mutableIntStateOf(0)

  /** The place just added by its name; null once it was said. */
  var added by mutableStateOf<String?>(null)

  fun open(f: FollowedPlace) {
    key = f.key
    added = null
    photo = f.picture as? PlacePicture.Photo
    picture = f.picture
  }

  fun choose(picture: PlacePicture?) {
    this.picture = picture
    if (picture is PlacePicture.Photo) photo = picture
  }

  fun close() {
    key = null
    picture = null
    photo = null
    cutting = null
    hides = 0
  }

  /** What the Accueil of [f] shows: the picture being chosen for it, else the one it has. */
  fun of(f: FollowedPlace): PlacePicture? = if (key == f.key) picture else f.picture

  companion object {
    val Saver = listSaver<PictureChoice, String>({ listOf(it.key, it.picture?.wire, it.photo?.wire, it.cutting).map { v -> v.orEmpty() } }) { (key, picture, photo, cutting) ->
      PictureChoice(key.ifEmpty { null }, PlacePicture.of(picture), PlacePicture.of(photo) as? PlacePicture.Photo, cutting.ifEmpty { null })
    }
  }
}

@Composable internal fun rememberPictureChoice(): PictureChoice = rememberSaveable(saver = PictureChoice.Saver) { PictureChoice() }

/** The one of the app; null in a page drawn for itself. */
internal val LocalPictureChoice = staticCompositionLocalOf<PictureChoice?> { null }

private val TILE = RoundedCornerShape(10.dp)

/** A landscape in small ([PictureView.thumb][fr.auxfilsdesidees.vigie.ui.scene.PictureView.thumb]), or a photo; its room is the same before it is read. */
@Composable
private fun Thumb(file: String?, photo: ImageBitmap?, modifier: Modifier) {
  val context = LocalContext.current.applicationContext
  val read by
    produceState<ImageBitmap?>(null, file) {
      val view = file?.let(PictureCatalog::of)
      value =
        if (view == null) null
        else
          withContext(Dispatchers.IO) {
            try {
              context.assets.open(view.thumb).use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            } catch (_: IOException) {
              null
            }
          }
    }
  Box(modifier.clip(TILE).background(VigieColors.Ink.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
    val shown = photo ?: read
    if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
  }
}

/** A picture to touch: [content], its [label] under it, ticked when it is the one [on]. */
@Composable
private fun Tile(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
  Column(modifier.clip(TILE).selectable(selected = on, role = Role.RadioButton, onClick = onClick), verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Box(Modifier.fillMaxWidth().aspectRatio(1.6f).then(if (on) Modifier.border(2.dp, chosenEdge, TILE) else Modifier)) {
      content()
      if (on)
        Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(chosenEdge, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
          Icon(painterResource(R.drawable.ic_check), null, tint = Color(0xFF06281A), modifier = Modifier.size(14.dp))
        }
    }
    Text(label, color = if (on) chosenWords else VigieColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
  }
}

/** What a tile of the drawer is for. */
private sealed interface Offer {
  val id: String

  data object Found : Offer {
    override val id = "found"
  }

  data object Own : Offer {
    override val id = "own"
  }

  data class Drawn(val file: String, val label: String) : Offer {
    override val id
      get() = file
  }
}

/**
 * The drawer of the pictures of [place], over its Accueil, which shows the one touched ([PictureChoice.of]). Pulled up, or its title touched, it shows them all.
 * On a phone laid flat it stands on the right, the picture beside it. [onKeep]: with what was chosen.
 */
@Composable
internal fun PictureDrawer(choice: PictureChoice, place: FollowedPlace, readUtc: Long, sea: SeaReads, nearby: NearbyReads, onKeep: (PlacePicture?) -> Unit) {
  val context = LocalContext.current
  val photo = rememberPlacePhoto(choice.photo)
  val lost = photo == PhotoState.Missing
  val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) choice.cutting = uri.toString() }
  val ask = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
  BackHandler { choice.close() }

  val auto = rememberHomeDrawing(place, readUtc, sea, nearby)
  val found = (auto as? HomeCover.Drawing.Of)?.place?.file
  var kindName by rememberSaveable { mutableStateOf<String?>(null) }
  val kind = PictureKind.entries.find { it.name == kindName }
  var tall by rememberSaveable { mutableStateOf(false) }
  val offers = remember(kind) { listOfNotNull(Offer.Found, Offer.Own.takeIf { kind == null }) + PictureCatalog.of(kind).map { Offer.Drawn(it.file, it.label) } }
  val picture = choice.picture.takeUnless { it is PlacePicture.Photo && lost }
  fun isOn(o: Offer) =
    when (o) {
      Offer.Found -> picture == null
      Offer.Own -> picture is PlacePicture.Photo
      is Offer.Drawn -> (picture as? PlacePicture.Drawing)?.file == o.file
    }
  // Chosen among them all, it is shown: the drawer comes down from over it.
  val choose = { p: PlacePicture? ->
    choice.choose(p)
    tall = false
  }
  val tile: @Composable (Offer, Modifier) -> Unit = { o, m ->
    val on = isOn(o)
    when (o) {
      Offer.Found -> Tile(stringResource(if (auto == HomeCover.Drawing.None) R.string.picture_none else R.string.picture_auto), on, m, { choose(null) }) { Thumb(found, null, Modifier.fillMaxSize()) }
      Offer.Own -> {
        val own = choice.photo.takeUnless { lost }
        // Touched again, the photo is changed for another one.
        Tile(stringResource(if (own != null && on) R.string.picture_photo_change else R.string.picture_photo), on, m, { if (own == null || on) ask() else choose(own) }) {
          Thumb(null, (photo as? PhotoState.Shown)?.picture, Modifier.fillMaxSize())
          if (own == null) Box(Modifier.fillMaxSize().border(1.5.dp, VigieColors.Accent, TILE), contentAlignment = Alignment.Center) { Icon(painterResource(R.drawable.ic_add), null, tint = VigieColors.Accent, modifier = Modifier.size(28.dp)) }
        }
      }
      is Offer.Drawn -> Tile(o.label, on, m, { choose(PlacePicture.Drawing(o.file)) }) { Thumb(o.file, null, Modifier.fillMaxSize()) }
    }
  }

  val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.let { it.width.toDp() to it.height.toDp() } }
  val beside = window.first > window.second && window.second < 560.dp
  val all = tall || beside
  val side = if (beside) 12.dp else evenSide() + gapSide()
  Box(Modifier.fillMaxSize().holdsTouches(), contentAlignment = if (beside) Alignment.CenterEnd else Alignment.BottomCenter) {
    val shape = if (beside) RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp) else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    Column(
      Modifier.onSizeChanged { if (!all) choice.hides = it.height else if (beside) choice.hides = 0 }
        .then(if (beside) Modifier.fillMaxWidth(0.5f).fillMaxHeight() else Modifier.fillMaxWidth().then(if (all) Modifier.fillMaxHeight(0.76f) else Modifier))
        .background(VigieColors.Bar.copy(alpha = 1f), shape)
        .border(1.dp, VigieColors.GlassBorder, shape)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(if (beside) WindowInsetsSides.Vertical + WindowInsetsSides.End else WindowInsetsSides.Bottom))
        .padding(top = 8.dp, bottom = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      var pulled by remember { mutableFloatStateOf(0f) }
      val step = with(LocalDensity.current) { 24.dp.toPx() }
      val pullLabel = stringResource(if (tall) R.string.picture_less else R.string.picture_more)
      val head =
        if (beside) Modifier
        else
          Modifier.draggable(rememberDraggableState { pulled += it }, Orientation.Vertical, onDragStarted = { pulled = 0f }, onDragStopped = { if (pulled < -step) tall = true else if (pulled > step) tall = false })
            .clickable(onClickLabel = pullLabel, role = Role.Button) { tall = !tall }
      Column(Modifier.fillMaxWidth().then(head).padding(horizontal = side), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!beside) Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).background(VigieColors.Text3.copy(alpha = 0.6f), RoundedCornerShape(50)))
        Text(
          if (place.place.here) stringResource(R.string.picture_title_here) else stringResource(R.string.picture_title, Words.of(place.place.label)),
          color = VigieColors.Text,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.semantics { heading() },
        )
      }
      Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(stringResource(R.string.picture_all), kind == null) { kindName = null }
        Chip(stringResource(R.string.picture_beaches), kind == PictureKind.Beaches) { kindName = PictureKind.Beaches.name }
        Chip(stringResource(R.string.picture_mountains), kind == PictureKind.Mountains) { kindName = PictureKind.Mountains.name }
        Chip(stringResource(R.string.picture_towns), kind == PictureKind.Towns) { kindName = PictureKind.Towns.name }
      }
      if (all)
        LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.weight(1f).selectableGroup(), contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          items(offers, key = { it.id }) { tile(it, Modifier.fillMaxWidth()) }
        }
      else {
        val slide = rememberLazyListState()
        // The one the place has is in sight when the drawer opens, or its sort is chosen.
        LaunchedEffect(offers) { slide.scrollToItem((offers.indexOfFirst(::isOn) - 1).coerceAtLeast(0)) }
        LazyRow(Modifier.fillMaxWidth().selectableGroup(), slide, contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          itemsIndexed(offers, key = { _, o -> o.id }) { _, o -> tile(o, Modifier.width(126.dp)) }
        }
      }
      TwoButtons(stringResource(R.string.map_undo), stringResource(R.string.place_keep), Modifier.padding(horizontal = side), onFirst = choice::close) { onKeep(picture) }
    }
  }
  choice.cutting?.let { uri ->
    PhotoCutter(uri, onCancel = { choice.cutting = null }, onOther = ask) {
      choice.choose(it)
      choice.cutting = null
    }
  }
}

/** « Annuler » and what goes on, side by side. */
@Composable
private fun TwoButtons(first: String, second: String, modifier: Modifier = Modifier, ready: Boolean = true, onFirst: () -> Unit, onSecond: () -> Unit) {
  val shape = RoundedCornerShape(12.dp)
  Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(first, color = VigieColors.Text, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).clip(shape).border(1.dp, VigieColors.Rule, shape).clickable(role = Role.Button, onClick = onFirst).padding(vertical = 13.dp))
    Text(
      second,
      color = VigieColors.OnPill,
      fontWeight = FontWeight.Bold,
      textAlign = TextAlign.Center,
      modifier = Modifier.weight(1f).clip(shape).background(if (ready) VigieColors.Accent else VigieColors.Accent.copy(alpha = 0.35f)).clickable(enabled = ready, role = Role.Button, onClick = onSecond).padding(vertical = 13.dp),
    )
  }
}

/** The shape of the picture of the Accueil on an upright phone, its width over its height, for a phone laid flat: it is turned more often than not. */
private const val UPRIGHT = 412f / 594f

/** The photo at [uri] under a frame of the shape of the picture of the Accueil: the fingers move it and make it larger. [onUse]: with the copy the app keeps. */
@Composable
private fun PhotoCutter(uri: String, onCancel: () -> Unit, onOther: () -> Unit, onUse: (PlacePicture.Photo) -> Unit) {
  val context = LocalContext.current.applicationContext
  val scope = rememberCoroutineScope()
  BackHandler(onBack = onCancel)
  StatusBarInk(dark = false)
  var failed by remember(uri) { mutableStateOf(false) }
  val bitmap by produceState<Bitmap?>(null, uri) { value = null; value = withContext(Dispatchers.IO) { openPhoto(context, uri.toUri()) }.also { failed = it == null } }
  val cover = rememberCoverSize(mountain = false)
  val shape = (cover.w / cover.h).let { if (it > 1) UPRIGHT else it }
  var crop by remember(uri) { mutableStateOf<PhotoCrop?>(null) }
  var busy by remember(uri) { mutableStateOf(false) }
  Column(Modifier.fillMaxSize().holdsTouches().background(Color(0xFF070F1E)).windowInsetsPadding(WindowInsets.safeDrawing).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(stringResource(R.string.picture_cut), color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp).semantics { heading() })
    val said = stringResource(R.string.picture_cut_aria)
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds(), contentAlignment = Alignment.Center) {
      val w = constraints.maxWidth.toFloat()
      val h = constraints.maxHeight.toFloat()
      val margin = with(LocalDensity.current) { 20.dp.toPx() }
      val frameW = minOf(w - 2 * margin, (h - 2 * margin) * shape).coerceAtLeast(1f)
      val frame = Rect(Offset((w - frameW) / 2, (h - frameW / shape) / 2), Size(frameW, frameW / shape))
      val b = bitmap
      if (b == null) {
        if (failed)
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.picture_unread), color = Color.White)
            TextButton(onClick = onOther) { Text(stringResource(R.string.picture_other), color = CutAccent, fontWeight = FontWeight.Bold) }
          }
      } else {
        val image = remember(b) { b.asImageBitmap() }
        val at = crop?.takeIf { it.frameW == frame.width && it.frameH == frame.height } ?: PhotoCrop(b.width.toFloat(), b.height.toFloat(), frame.width, frame.height).also { crop = it }
        Canvas(
          Modifier.fillMaxSize().semantics { contentDescription = said }.pointerInput(b, frame) {
            detectTransformGestures { around, pan, zoom, _ -> crop = crop?.moved(pan.x, pan.y, zoom, around.x - frame.left, around.y - frame.top) }
          }
        ) {
          drawImage(image, dstOffset = IntOffset((frame.left + at.x).roundToInt(), (frame.top + at.y).roundToInt()), dstSize = IntSize((b.width * at.scale).roundToInt(), (b.height * at.scale).roundToInt()))
          clipRect(frame.left, frame.top, frame.right, frame.bottom, ClipOp.Difference) { drawRect(Color(0xFF070F1E).copy(alpha = 0.68f)) }
          drawRoundRect(Color.White, frame.topLeft, frame.size, CornerRadius(6.dp.toPx()), style = Stroke(2.dp.toPx()))
        }
      }
    }
    Text(stringResource(R.string.picture_cut_hint), color = Color(0xFFC6D2E4), fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
    val shapeOf = RoundedCornerShape(12.dp)
    val ready = bitmap != null && crop != null && !busy
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      Text(stringResource(R.string.map_undo), color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f).clip(shapeOf).border(1.dp, Color.White.copy(alpha = 0.35f), shapeOf).clickable(role = Role.Button, onClick = onCancel).padding(vertical = 13.dp))
      Text(
        stringResource(R.string.picture_use),
        color = Color(0xFF2A1C00),
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier =
          Modifier.weight(1f).clip(shapeOf).background(CutAccent.copy(alpha = if (ready) 1f else 0.35f)).clickable(enabled = ready, role = Role.Button) {
            val b = bitmap
            val at = crop
            if (b != null && at != null) {
              busy = true
              scope.launch {
                val kept = withContext(Dispatchers.IO) { keepPhoto(context, b, at) }
                busy = false
                if (kept != null) onUse(kept) else failed = true
              }
            }
          }.padding(vertical = 13.dp),
      )
    }
    if (failed && bitmap != null) Text(stringResource(R.string.picture_unkept), color = CutAccent, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
  }
}

/** The page where a photo is cut is dark whatever the theme: a photo is judged against the dark. */
private val CutAccent = Color(0xFFFFC857)

/** How long « Lyon est ajouté » stays. */
private const val ADDED_MS = 8_000L

/** « Lyon est ajouté · Changer l'image », for a few seconds. */
@Composable
internal fun AddedBar(f: FollowedPlace, onPicture: () -> Unit, onGone: () -> Unit) {
  LaunchedEffect(f.key) {
    delay(ADDED_MS)
    onGone()
  }
  // Gone with its page too: it is not said again when one comes back.
  DisposableEffect(f.key) { onDispose(onGone) }
  FootBar(R.drawable.ic_check, chosenWords, stringResource(R.string.picture_added, f.place.label), stringResource(R.string.picture_change_it), onPicture, null)
}

/** « Photo absente ici · En choisir une »: its cross goes back for good to the landscape the app finds. */
@Composable internal fun LostPhotoBar(onPicture: () -> Unit, onClose: () -> Unit) = FootBar(R.drawable.ic_info, VigieColors.Accent, stringResource(R.string.picture_lost), stringResource(R.string.picture_lost_choose), onPicture, onClose)

/** A line at the foot of the screen: nothing of the page moves for it. */
@Composable
private fun FootBar(icon: Int, tint: Color, text: String, action: String, onAction: () -> Unit, onClose: (() -> Unit)?) {
  Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = evenSide() + gapSide(), vertical = 10.dp), contentAlignment = Alignment.BottomCenter) {
    val shape = RoundedCornerShape(12.dp)
    Row(
      Modifier.widthIn(max = 600.dp).fillMaxWidth().holdsTouches().background(VigieColors.Bar.copy(alpha = 1f), shape).border(1.dp, VigieColors.GlassBorder, shape).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text(text, color = VigieColors.Text, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(vertical = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
      TextButton(onClick = onAction) { Text(action, color = VigieColors.Accent, fontWeight = FontWeight.Bold) }
      if (onClose != null) IconButton(onClick = onClose, modifier = Modifier.size(40.dp, 48.dp)) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.picture_lost_close), tint = VigieColors.Text3, modifier = Modifier.size(18.dp)) }
    }
  }
}

/** « Image » in the form of a place: what it has, and « Changer », which opens the drawer on its Accueil. [found]: the landscape the app finds for it, when it is known. */
@Composable
internal fun PictureLine(picture: PlacePicture?, found: String?, action: String, onChange: () -> Unit) {
  val photo = rememberPlacePhoto(picture as? PlacePicture.Photo)
  val drawn = (picture as? PlacePicture.Drawing)?.let { PictureCatalog.of(it.file) }
  val own = picture is PlacePicture.Photo && photo != PhotoState.Missing
  val shape = RoundedCornerShape(12.dp)
  Row(
    Modifier.fillMaxWidth().clip(shape).border(1.dp, VigieColors.Rule, shape).clickable(role = Role.Button, onClick = onChange).heightIn(min = 60.dp).padding(8.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    val file = drawn?.file ?: found.takeIf { !own }
    if (own || file != null) Thumb(file, (photo as? PhotoState.Shown)?.picture, Modifier.size(80.dp, 50.dp))
    Column(Modifier.weight(1f)) {
      Text(stringResource(R.string.picture_line), color = VigieColors.Text3, fontSize = 12.sp)
      Text(drawn?.label ?: stringResource(if (own) R.string.picture_photo else R.string.picture_auto), color = VigieColors.Text, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text(stringResource(if (drawn != null || own) R.string.picture_by_you else R.string.picture_by_place), color = VigieColors.Text3, fontSize = 12.sp)
    }
    Text(action, color = VigieColors.Accent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
  }
}
