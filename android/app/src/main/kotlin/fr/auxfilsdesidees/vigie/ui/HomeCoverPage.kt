package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GoMountain
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.PlaceAsks
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.CoverGo
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.HomeCover
import fr.auxfilsdesidees.vigie.ui.board.HomeThen
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.SeaScene
import fr.auxfilsdesidees.vigie.ui.board.SkiCover
import fr.auxfilsdesidees.vigie.ui.board.StaysNow
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.scene.BeachOfKind
import fr.auxfilsdesidees.vigie.ui.scene.DrawnMountain
import fr.auxfilsdesidees.vigie.ui.scene.DrawnPlace
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.DrawnTown
import fr.auxfilsdesidees.vigie.ui.scene.DrawnTowns
import fr.auxfilsdesidees.vigie.ui.scene.MountainKinds
import fr.auxfilsdesidees.vigie.ui.scene.MountainOfKind
import fr.auxfilsdesidees.vigie.ui.scene.PhotoState
import fr.auxfilsdesidees.vigie.ui.scene.PlaceElsewhere
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import fr.auxfilsdesidees.vigie.ui.scene.ScenePicture
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves
import fr.auxfilsdesidees.vigie.ui.scene.Still
import fr.auxfilsdesidees.vigie.ui.scene.StillPicture
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import fr.auxfilsdesidees.vigie.ui.board.ReadNotes
import fr.auxfilsdesidees.vigie.ui.board.PlaceBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.seaCredit

private const val MIN = 60L

/** The towns already looked for, by place: a page shown again has its landscape at once. */
private object KnownTowns {
  class Found(val town: DrawnTown?)

  val found = ConcurrentHashMap<String, Found>()
}

/**
 * The landscape over the Accueil of [place] ([HomeCover.drawing]). What it asks for has its copy on the phone: its first surf spot followed; where none is,
 * the beaches and the ski areas around it, once a day, as the fourth tab does. [readUtc]: when the place was read; what failed is asked again with it.
 */
@Composable
internal fun rememberHomeDrawing(place: FollowedPlace, readUtc: Long, sea: SeaReads, nearby: NearbyReads): HomeCover.Drawing {
  val at = place.place
  if (!NearbyParser.hasBathingSites(at.lat, at.lon)) return HomeCover.Drawing.None
  val context = LocalContext.current.applicationContext
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val beaches by sea.beaches.collectAsStateWithLifecycle()

  val spot = place.spots.firstOrNull()
  val read = spot?.let { beaches[it] }
  LaunchedEffect(spot, readUtc) { if (spot != null) sea.ask(spot, if (read?.failed == true) MIN else 10 * MIN) }
  val stands = read?.beach?.spot
  val lat = stands?.lat
  val lon = stands?.lon
  val followed =
    when {
      spot == null -> HomeCover.Around(emptyList(), reading = false)
      lat != null && lon != null -> HomeCover.Around(listOf(CatalogueSpot(spot, stands.name.orEmpty(), null, lat, lon)), reading = false)
      else -> HomeCover.Around<CatalogueSpot>(null, reading = read?.beach == null && read?.failed != true)
    }

  var town by remember(at.pointKey) { mutableStateOf(KnownTowns.found[at.pointKey]) }
  LaunchedEffect(at.pointKey) {
    if (town == null) town = withContext(Dispatchers.Default) { KnownTowns.Found(runCatching { DrawnTowns.at(context, at) }.getOrNull()) }.also { KnownTowns.found[at.pointKey] = it }
  }

  val beachesAsk = NearbyReader.beaches(base, at.lat, at.lon)
  val areasAsk = NearbyReader.areas(base, at.lat, at.lon)
  val beachesRead = reads[beachesAsk.first]
  val areasRead = reads[areasAsk.first]
  val drawing =
    remember(at, lat, lon, followed.reading, beachesRead, areasRead, kept, town) {
      HomeCover.drawing(
        at,
        followed,
        HomeCover.Around(beachesRead.of<Catalogue<NearBeach>>()?.items, beachesRead.waiting),
        HomeCover.Around(areasRead.of<Catalogue<SkiArea>>()?.items, areasRead.waiting),
        kept,
        town?.town,
        townKnown = town != null,
      )
    }
  // A spot followed there settles it: nothing of what is around is asked for it. One along the coast does not: the place may be at a beach of its own.
  val asks = !followed.reading && drawing.let { it !is HomeCover.Drawing.Of || it.shore?.spot == null || it.shore.afar }
  LaunchedEffect(at.pointKey, asks, readUtc) {
    if (!asks) return@LaunchedEffect
    nearby.ask(beachesAsk, 24 * 60 * MIN, NearbyParser::beaches)
    nearby.ask(areasAsk, 24 * 60 * MIN, NearbyParser::areas)
  }
  return drawing
}

/** Who the values of a picture are from: its [sea], or the [weather] of a [mountain] and its [snow]. */
internal class PictureCredits(val sea: String? = null, val mountain: Boolean = false, val snow: String? = null, val weather: String? = null)

/**
 * What the top of the Accueil shows of the hour: the picture asked for ([ask], null while a read it needs is awaited) and what is written on it and right under it;
 * the [credits] of what is not from the weather of the place.
 */
internal class HomePicture(val ask: SceneAsk?, val weather: CoverWeather, val figures: List<CoverFigure>, val said: List<String>, val under: List<String>, val label: String, val credits: PictureCredits = PictureCredits()) {
  /** The same under a photo, which shows neither the hour nor the sea: [said] right under it instead. */
  fun underPhoto(said: String) = HomePicture(null, weather, figures, this.said, listOf(said), label, credits)
}

/**
 * The weather and the sea of a [drawing] at the hour the Accueil shows, that [then] chosen or now: the weather of the place, that of the top where the place is
 * a ski area itself; the waves of the spot followed, else of the nearest one. [yesterday]: the line that compares with it is wanted.
 */
@Composable
internal fun homePicture(drawing: HomeCover.Drawing, place: FollowedPlace, p: PointNow, now: Long, then: HomeThen?, yesterday: Boolean, sea: SeaReads, nearby: NearbyReads): HomePicture {
  val ts = then?.at ?: now
  val off = p.utcOffsetS
  val of = drawing as? HomeCover.Drawing.Of
  val own = remember(p, now, then, Lang.en, Units.temp) { if (then == null) HomeCover.weather(p, now, now = true) else HomeCover.weather(then.point, then.at) }
  val figures = remember(p, now, then, Lang.en, Units.wind, Units.temp) { HomeCover.figures(p, now, then) }
  val fog = if (then == null) HomeBoard.fogLine(p, place.place, now) else null
  val before = if (then == null && yesterday) HomeBoard.yesterdayLine(p, now) else null
  val label = listOfNotNull(if (then == null) Lang.pick("maintenant", "now") else Words.readoutTitle(ts, off), own.sky).joinToString(" · ")
  val sky = SceneAsk(DrawnScenes.instant(ts, now), off, DrawnScenes.weatherAt(p, ts, now))
  val shore = of?.shore
  val area = of?.area
  if (of == null) return HomePicture(null, own, figures, listOfNotNull(before, fog), emptyList(), label)
  // A drawing of no real place says so right under it, as on the pages of the beach and of the mountain.
  val illustration = (of.chosen?.credit ?: DrawnScenes.reliefCredit(of.place)).takeIf { !picturedPlace(of.place) }
  if (shore != null) {
    val beaches by sea.beaches.collectAsStateWithLifecycle()
    val beach = shore.spot?.let { beaches[it]?.beach }
    val waves = if (beach == null && shore.openSea) wavesOf(shore.lat, shore.lon, nearby, p.serverUtc, now) else SpotWaves.None
    val seen = beach?.let { SeaScene.seaAt(it, ts) }
    val drawn = if (beach == null) DrawnScenes.wavesAt(p, ts, now, waves) else null
    val ask = sky.copy(waveM = seen?.waveM ?: drawn?.heightM, periodS = seen?.wavePeriodS ?: drawn?.periodS)
    val calm = if (ask.waveM == null) DrawnScenes.calmLine(waves) else null
    val credits = PictureCredits(sea = if (beach != null) SeaBoard.credits(beach) else NearbyBoard.beachPartCredit(seaCredit(p, waves), null, false).ifEmpty { null })
    return HomePicture(ask.takeIf { waves != SpotWaves.Reading || ask.waveM != null }, own, figures, listOfNotNull(before, fog), listOfNotNull(illustration, calm.takeIf { waves != SpotWaves.Reading }), label, credits)
  }
  if (area == null) return HomePicture(sky, own, figures, listOfNotNull(before, fog), listOfNotNull(illustration), label)

  val a = areaNow(area, p.serverUtc, nearby)
  val hours = remember(a.top, a.foot, now) { MountainSection.hours(a.top, a.foot, now) }
  // The hour under way is dated of now, the others of their start.
  val h = hours.firstOrNull { MountainSection.hourFrom(it.ts) == MountainSection.hourFrom(ts) }
  val top = a.top
  val footM = area.footM
  val topM = area.topM
  val told = top != null && h != null && footM != null && topM != null && MountainSection.draws(hours, footM, topM)
  val ask =
    if (a.waiting) null
    else if (told) SceneAsk(sky.t, off, DrawnScenes.mountainWeather(a.foot ?: top, h, a.foot != null, footM, topM, (of.place as? DrawnMountain)?.villageM, now), snowFromM = a.fromM).let { MountainKinds.onto(of.place, of.baseM, topM, it) }
    else MountainKinds.onto(of.place, of.baseM, topM, sky.copy(snowFromM = a.fromM))
  val station = HomeCover.isStation(place.place, area)
  val high = if (told) SkiCover.weather(h, top, a.foot, future = then != null) else null
  val weather =
    when {
      !station -> high?.temp?.let { HomeCover.withTop(own, it) } ?: own
      high != null -> high
      // Read in a moment: the weather of its middle would be another figure, then gone.
      a.topWaiting -> CoverWeather(null, null, null, emptyList())
      else -> own
    }
  val snows = GoMountain.inSnowSeason(now)
  val written =
    when {
      !told || !snows -> figures
      station -> HomeCover.mountainFigures(SkiCover.figures(h, top, a.snow, now, off), figures)
      else -> SkiCover.snowFigures(top, a.snow, now, off).takeIf { it.size == 2 }?.let { it + figures.take(1) } ?: figures
    }
  // An old copy of the weather up there does not pass for that of now, as on the page Pistes.
  val old = if (!told) emptyList() else ReadNotes.of(listOf(ReadNotes.Source(if (station) ReadNotes.weather() else Lang.pick("En haut", "At the top"), if (station) ReadNotes.worst(a.topRead, a.footRead) else a.topRead, missed = false)), now, off)
  val credits = PictureCredits(mountain = top != null || a.snow != null, snow = PlaceBoard.snowCredit(a.snow), weather = (top ?: a.foot)?.provider)
  return HomePicture(ask, weather, written, listOfNotNull(before.takeIf { !station || high == null }, fog) + old, listOfNotNull(illustration), label, credits)
}

/** Whether a landscape is that very place, and not one of its kind. */
internal fun picturedPlace(place: DrawnPlace): Boolean = place !is BeachOfKind && place !is MountainOfKind && place !is DrawnTown && place !is PlaceElsewhere

/** Whether a landscape is a mountain, whose village stands at its very foot. */
internal fun mountainous(place: DrawnPlace?): Boolean = place is DrawnMountain || place is MountainOfKind || place is PlaceElsewhere && place.of is DrawnMountain

/** What a picture of a ski area says and shows: its two ends and its snow, [waiting] until each has answered. */
private class AreaNow(val topRead: NearbyRead?, val footRead: NearbyRead?, val snow: SnowDepth?, below: SnowDepth?, val waiting: Boolean) {
  val top = topRead.of<PointNow>()
  val foot = footRead.of<PointNow>()
  val topWaiting = topRead.waiting
  val fromM = DrawnScenes.snowFromM(snow, below)
}

/** The reads of a ski area the picture of the Accueil needs, those of the page Pistes and as often; [placeReadUtc]: when the place was read ([AskAgain]). */
@Composable
private fun areaNow(a: SkiArea, placeReadUtc: Long, nearby: NearbyReads): AreaNow {
  val base = nearby.baseUrl
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val topRead = reads[NearbyReader.height(base, a, a.topM).first]
  val footRead = a.footM?.takeIf { a.topM != null && it < a.topM }?.let { reads[NearbyReader.height(base, a, it).first] ?: NearbyRead(reading = true) }
  val snowAsk = a.footM?.let { f -> a.topM?.takeIf { f in 0 until it }?.let { t -> PlaceAsks.snow(base, a, f, t) } }
  AskAgain(a.id, placeReadUtc, nearby) { pulled ->
    nearby.askEnds(a, 15 * MIN, pulled)
    snowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow, pulled) }
  }
  val snow = snowAsk?.let { reads[it.first].of<SnowDepth>() }
  val belowAsk = snowBelowAsk(base, a, snow)
  AskAgain(belowAsk?.first, placeReadUtc, nearby) { pulled -> belowAsk?.let { nearby.ask(it, 60 * MIN, PlaceParser::snow, pulled) } }
  val waiting = topRead.waiting || footRead != null && footRead.waiting || snowAsk != null && reads[snowAsk.first].waiting || belowAsk != null && reads[belowAsk.first].waiting
  return AreaNow(topRead, footRead, snow, belowAsk?.let { reads[it.first].of<SnowDepth>() }, waiting)
}

/**
 * The Accueil under its picture (sketch B, chosen by the author on 31/12/2026): the landscape of the place from edge to edge with the [head] over it, the warnings
 * in force ([alerts]), the weather, the answer ([go]) and three figures; then the [card], with the rest of the page. [place] null: which landscape it is
 * is not known yet, its room is kept. [photo]: that of the user is there instead. [onTemperature]: what a touch on the weather opens; [onGo]: on the answer;
 * [onHold]: a long one on the picture, to change it.
 */
@Composable
internal fun HomeCoverPage(
  size: CoverSize,
  place: DrawnPlace?,
  onFailed: () -> Unit,
  picture: HomePicture,
  lat: Double,
  lon: Double,
  go: CoverGo?,
  onGo: (() -> Unit)?,
  onTemperature: (() -> Unit)?,
  alerts: (@Composable () -> Unit)?,
  head: @Composable () -> Unit,
  photo: PhotoState? = null,
  onHold: (() -> Unit)? = null,
  card: @Composable ColumnScope.() -> Unit,
) {
  val pal = BoardPalette.current
  val mountain = mountainous(place)
  val hold by rememberUpdatedState(onHold)
  val holdLabel = stringResource(R.string.picture_change_it)
  val photoSaid = stringResource(R.string.picture_photo_aria)
  CoverPage(
    size,
    veil = (photo as? PhotoState.Shown)?.veil ?: picture.ask?.let { Cover.veil(it, lat, lon, mountain) } ?: Cover.WAITING_VEIL,
    picture = { high, room ->
      Box(
        if (onHold == null) Modifier
        else
          Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { hold?.invoke() }) }
            .semantics { onLongClick(holdLabel) { hold?.invoke(); true } }
      ) {
        if (photo is PhotoState.Shown) Image(photo.picture, photoSaid, Modifier.fillMaxWidth().height(high.dp), contentScale = ContentScale.Crop)
        else if (place != null && photo == null) ScenePicture(place, picture.ask, DrawnScenes.aria(place, picture.label), size.w, high, pal, RectangleShape, onFailed, room)
        else Box(Modifier.fillMaxWidth().height(high.dp).background(pal.text.copy(alpha = 0.05f)))
      }
    },
    words = { head() },
    weather = {
      Column {
        CoverWeatherView(picture.weather, stringResource(R.string.analysis_open).takeIf { onTemperature != null }, onTemperature)
        picture.said.forEach { Text(it, Modifier.padding(top = 2.dp), fontSize = fs(13f), lineHeight = fs(16f), fontWeight = FontWeight.Medium) }
      }
    },
    answer = go?.let { { CoverAnswer(it.words, it.spoken, onGo) } },
    figures = { CoverFigures(picture.figures) },
    alerts = alerts,
  ) {
    picture.under.forEach { Text(it, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
    card()
  }
}

/** The top of the Accueil in the small one of the settings: a still of its [place], the weather and the figures on it. */
@Composable
internal fun SmallCover(place: DrawnPlace?, picture: HomePicture, photo: PhotoState? = null) {
  val shape = RoundedCornerShape(16.dp)
  Box(Modifier.fillMaxWidth().height(260.dp).clip(shape).background(BoardPalette.current.text.copy(alpha = 0.05f))) {
    if (photo is PhotoState.Shown) Image(photo.picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else if (photo == null && place != null && picture.ask != null) StillPicture(Still(place, picture.ask), Modifier.fillMaxSize()) {}
    CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(color = Color.White)) {
      Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(CoverInk.Veil.copy(alpha = (photo as? PhotoState.Shown)?.veil ?: 0.5f), CoverInk.Veil.copy(alpha = 0f)))).padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
        CoverWeatherView(picture.weather)
        CoverFigures(picture.figures)
      }
    }
  }
}

/** Under this much width for each, two warnings stand one under the other. */
private const val PAIR = 150

/** « sam. 0 h » is not cut between its day and its hour. */
private val LAST_SPACE = Regex(" (?=[^ ]*$)")

/** The words on the colour of a level. */
private val OnLevel = Color(0xFF161006)

/**
 * The warnings of the head on a picture, always over the weather: that of the place and that of the beach side by side, each on the colour of its level, then
 * what is watched around. What cannot be read says so. Each opens what its banner opens elsewhere ([WarningBanner]). [away]: the page shows another hour than now.
 * [beachName]: the beach the second one is for, null where the page shows that very beach.
 */
@Composable
internal fun CoverWarnings(said: HeadWarnings, nowUtc: Long, offsetS: Int, readUtc: Long, beachUtc: Long, beachName: String?, away: Boolean, onWarnings: () -> Unit, onBeach: (() -> Unit)?) {
  fun time(ref: Long) = if (ref > 0L) Words.readTime(ref, nowUtc, offsetS) else null
  val place = said.place?.let { r -> r to @Composable { m: Modifier -> StaysNow(away, m) { WarningPlate(r, null, nowUtc, offsetS, time(Vigil.toldUtc(r, readUtc)), onWarnings) } } }
  val beach = said.beach?.let { r -> r to @Composable { m: Modifier -> StaysNow(away, m) { WarningPlate(r, beachName, nowUtc, offsetS, time(beachUtc), onBeach) } } }
  val shown = listOfNotNull(place, beach)
  CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(shadow = if (shown.any { Vigil.oneLine(it.first.status) }) LocalTextStyle.current.shadow else null)) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
      val pair = shown.size == 2 && shown.all { it.first.status == Vigil.Status.Warnings } && maxWidth >= (2 * PAIR + 8).dp
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (pair)
          Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) { shown.forEach { (_, draw) -> draw(Modifier.weight(1f).fillMaxHeight()) } }
        else shown.forEach { (_, draw) -> draw(Modifier.fillMaxWidth()) }
        said.hazards?.let { report ->
          val view = hazardPresentation(report)
          StaysNow(away) { DarkPlate(view.icon, view.text, null, onWarnings) }
        }
      }
    }
  }
}

/** One warning of [CoverWarnings]: « Orange : pluie » over « dès demain 12 h · +3 »; [where]: « La nord · jusqu'à sam. 0 h ». */
@Composable
private fun WarningPlate(report: Vigil.Report, where: String?, nowUtc: Long, offsetS: Int, readTime: String?, onOpen: (() -> Unit)?) {
  val view = report.view
  when (report.status) {
    Vigil.Status.None -> return
    Vigil.Status.NoSource,
    Vigil.Status.Unread -> {
      Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(if (report.status == Vigil.Status.NoSource) R.drawable.ic_check else R.drawable.ic_warning), contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(stringResource(if (report.status == Vigil.Status.NoSource) R.string.vigil_nosource else R.string.vigil_unread), color = Color.White, fontSize = fs(13f), lineHeight = fs(16f), fontWeight = FontWeight.Medium)
      }
      return
    }
    Vigil.Status.ExpiredUnknown,
    Vigil.Status.StatusUnknown -> {
      val text =
        when {
          readTime == null -> stringResource(R.string.vigil_unknown_short)
          report.status == Vigil.Status.ExpiredUnknown -> stringResource(R.string.vigil_expired_unknown, readTime)
          else -> stringResource(R.string.vigil_stale_unknown, readTime)
        }
      DarkPlate(R.drawable.ic_warning, text, (listOfNotNull(where) + report.expired.map(Vigil::bannerLabel).distinct()).joinToString(" · ").ifEmpty { null }, onOpen)
      return
    }
    Vigil.Status.Warnings,
    Vigil.Status.LastKnownWarnings -> Unit
  }
  val until = Vigil.momentShort(view, nowUtc, offsetS)?.replace(LAST_SPACE, "\u00A0") ?: stringResource(R.string.vigil_no_end)
  val known = if (report.status == Vigil.Status.Warnings) null else if (readTime != null) stringResource(R.string.vigil_last_known, readTime) else stringResource(R.string.vigil_last_known_short)
  Plate(
    CoverInk.level(view.level),
    OnLevel,
    R.drawable.ic_warning,
    HomeCover.warningTitle(view.level, view.labels),
    listOfNotNull(where, until, "+${view.more}".takeIf { view.more > 0 }).joinToString(" · "),
    known,
    onOpen,
  )
}

@Composable
private fun DarkPlate(icon: Int, text: String, more: String?, onOpen: (() -> Unit)?) = Plate(CoverInk.Plate.copy(alpha = 0.86f), Color.White, icon, null, text, more, onOpen)

/** The plate of a warning, on [ground] in [ink]: its [title], a line under it, and [more]. */
@Composable
private fun Plate(ground: Color, ink: Color, icon: Int, title: String?, line: String, more: String?, onOpen: (() -> Unit)?) {
  val label = stringResource(R.string.vigil_open)
  Row(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(12.dp))
      .background(ground)
      .then(if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = label, onClick = onOpen))
      .padding(start = 9.dp, end = 5.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Icon(painterResource(icon), contentDescription = null, tint = ink, modifier = Modifier.size(17.dp))
    Column(Modifier.weight(1f)) {
      if (title != null) Text(title, color = ink, fontSize = fs(14f), lineHeight = fs(16.5f), fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
      Text(line, color = ink, fontSize = fs(12.5f), lineHeight = fs(15f), fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
      if (more != null) Text(more, color = ink, fontSize = fs(12f), lineHeight = fs(14.5f), maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
    if (onOpen != null) Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = ink, modifier = Modifier.size(15.dp))
  }
}
