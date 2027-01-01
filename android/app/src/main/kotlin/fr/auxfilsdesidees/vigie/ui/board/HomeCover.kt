package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.GoMountain
import fr.auxfilsdesidees.vigie.data.GoOrNot
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacePicture
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.ui.CoverFigure
import fr.auxfilsdesidees.vigie.ui.CoverWeather
import fr.auxfilsdesidees.vigie.ui.GoBlock
import fr.auxfilsdesidees.vigie.ui.GoSubject
import fr.auxfilsdesidees.vigie.ui.GoWords
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Vigil
import fr.auxfilsdesidees.vigie.ui.scene.AerialPlaces
import fr.auxfilsdesidees.vigie.ui.scene.BeachKinds
import fr.auxfilsdesidees.vigie.ui.scene.DrawnMountain
import fr.auxfilsdesidees.vigie.ui.scene.DrawnPlace
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.DrawnTown
import fr.auxfilsdesidees.vigie.ui.scene.MountainKinds
import fr.auxfilsdesidees.vigie.ui.scene.PictureCatalog
import fr.auxfilsdesidees.vigie.ui.scene.PictureView
import fr.auxfilsdesidees.vigie.data.WindScale

/**
 * The picture over the Accueil (sketch B, chosen by the author on 31/12/2026): which landscape a place has, and what is written on it. Every
 * figure is the one the board under it has always said, at the hour the page shows. Pure.
 */
internal object HomeCover {
  private const val NBSP = '\u00A0'

  /** A beach followed is that of the place up to here (km); so is the nearest one, nearer. */
  private const val FOLLOWED_KM = 15.0
  private const val SHORE_KM = 4.0

  /** A place this near the point of a ski area is that area (km): its picture says the weather up there, as on the page Pistes. */
  private const val STATION_KM = 0.5

  /** The shore whose waves the picture has: its point, whether it is on the open sea, and the surf spot followed there; [afar]: one the place is not at itself. */
  data class Shore(val lat: Double, val lon: Double, val openSea: Boolean, val spot: String? = null, val afar: Boolean = false)

  /** What a page has over it. */
  sealed interface Drawing {
    /** No landscape for this place: the page goes without a picture. */
    data object None : Drawing

    /** What is around the place is still being read. */
    data object Reading : Drawing

    /** The landscape of [place]: of a beach, with the waves of its [shore]; of the ski [area] it is at; or of a town, neither. [chosen]: the user chose it, whatever the place is, instead of its [own]; its shore and its area are still those of the place. */
    data class Of(val place: DrawnPlace, val shore: Shore? = null, val area: SkiArea? = null, val chosen: PictureView? = null, val own: DrawnPlace? = null) : Drawing {
      /** Where the snow of the area is counted from on a picture chosen: the village of the view the place has of its own, else the foot of the area. */
      val baseM: Int?
        get() = if (chosen == null) area?.footM else (own as? DrawnMountain)?.villageM ?: area?.footM
    }
  }

  /** What is around a place, as far as it is read: null once it could not be, or while it is [reading]. */
  class Around<T>(val items: List<T>?, val reading: Boolean)

  /**
   * The landscape of [place]: its own view from the air, its own beach, with the surf spot [followed] there, else that of a spot followed a little further, its ski area, the beach beside
   * it, else the city, the village or the countryside it is in ([town]). None outside France, whose shores and mountains nobody drew. One that a read still awaited could change waits for it: the picture
   * does not become another one under the eyes of the reader.
   */
  fun drawing(place: Place, followed: Around<CatalogueSpot>, beaches: Around<NearBeach>, areas: Around<SkiArea>, kept: List<String>, town: DrawnTown?, townKnown: Boolean): Drawing {
    val lat = place.lat
    val lon = place.lon
    if (!NearbyParser.hasBathingSites(lat, lon)) return Drawing.None
    AerialPlaces.at(lat, lon)?.let { a -> return Drawing.Of(a, if (a.sea) Shore(a.at.lat, a.at.lon, openSea = false) else null) }
    val spot = followed.items?.firstOrNull()?.takeIf { Geo.km(lat, lon, it.lat, it.lon) <= FOLLOWED_KM }
    val here = spot?.takeIf { GoOrNot.sameShore(place, it.lat, it.lon) }
    DrawnScenes.beachSeen(lat, lon)?.let { b -> return Drawing.Of(b, here?.let { Shore(it.lat, it.lon, openSea = true, it.id) } ?: Shore(b.sites.first().lat, b.sites.first().lon, b.openSea)) }
    if (followed.reading) return Drawing.Reading
    fun at(s: CatalogueSpot, afar: Boolean) = Drawing.Of(DrawnScenes.beachAt(s.lat, s.lon) ?: BeachKinds.of(s.name, s.lat, s.lon), Shore(s.lat, s.lon, openSea = true, s.id, afar))
    if (here != null) return at(here, afar = false)

    if (beaches.reading) return Drawing.Reading
    val list = beaches.items.orEmpty().filter { it.sea && it.french }.sortedBy { Geo.km(lat, lon, it.lat, it.lon) }
    fun shore(within: Double): Drawing? =
      list.firstOrNull()?.takeIf { Geo.km(lat, lon, it.lat, it.lon) <= within }?.let { b ->
        (DrawnScenes.beachListed(b.lat, b.lon) ?: BeachKinds.of(b))?.let { Drawing.Of(it, Shore(b.lat, b.lon, b.tellsSea)) }
      }
    if (GoOrNot.atBeach(place, list)) shore(SHORE_KM)?.let { return it }
    if (spot != null) return at(spot, afar = true)

    if (areas.reading) return Drawing.Reading
    GoMountain.areaAt(place, areas.items.orEmpty(), kept)?.let { a -> (DrawnScenes.mountainOf(a.id) ?: MountainKinds.of(a))?.let { return Drawing.Of(it, area = a) } }
    shore(SHORE_KM)?.let { return it }
    return town?.let { Drawing.Of(it) } ?: if (townKnown) Drawing.None else Drawing.Reading
  }

  /**
   * The [drawing] of a [place] with the [picture] the user chose over it. Only what is seen changes: the answer, the weather of the top of a ski area and the
   * waves stay those of the place. One the app no longer has leaves the place its own.
   */
  fun chosen(drawing: Drawing, picture: PlacePicture?, place: Place): Drawing {
    val view = (picture as? PlacePicture.Drawing)?.let { PictureCatalog.of(it.file) } ?: return drawing
    if (drawing == Drawing.Reading || (drawing as? Drawing.Of)?.place?.file == view.file) return drawing
    val at = view.at(place.lat, place.lon) ?: return drawing
    return if (drawing is Drawing.Of) drawing.copy(place = at, chosen = view, own = drawing.place) else Drawing.Of(at, chosen = view)
  }

  /** Whether [place] is the [area] itself: its page opens on the weather of the top. */
  fun isStation(place: Place, area: SkiArea): Boolean = Geo.km(place.lat, place.lon, area.lat, area.lon) <= STATION_KM

  /** « 11° », « Couvert », « ressenti 5° · ↑ 13° ↓ 10° »: the weather of the place at [at], now or the hour chosen, of which [p] is the read. [now]: the sky is that of the sun as it stands, « lever demain » being said beside it. */
  fun weather(p: PointNow, at: Long, now: Boolean = false): CoverWeather {
    val m = HomeBoard.now(p, at, sun = now)
    val today = HomeBoard.localDay(at, p.utcOffsetS)
    val day = p.days.firstOrNull { HomeBoard.dayOf(it.date) == today }
    val feels = m.feels?.let { HomeBoard.feelsLike(it) }
    val high = day?.highC?.let { Units.deg(it) }
    val low = day?.lowC?.let { Units.deg(it) }
    val ends = listOfNotNull(high?.let { "↑$NBSP$it" }, low?.let { "↓$NBSP$it" }).joinToString(" ")
    return CoverWeather(
      m.temp?.let { Units.deg(it) },
      m.kind,
      m.label,
      listOfNotNull(feels?.let { it to false }, (" · " to false).takeIf { feels != null && ends.isNotEmpty() }, (ends to true).takeIf { ends.isNotEmpty() }),
      spoken = listOfNotNull(feels, high?.let { Lang.pick("maximum $it", "high $it") }, low?.let { Lang.pick("minimum $it", "low $it") }).joinToString(", ").takeIf { it.isNotEmpty() },
    )
  }

  /** The [weather] of a village under its runs, with the temperature [top] of the top of its ski area on a line of its own. */
  fun withTop(weather: CoverWeather, top: String): CoverWeather {
    val high = Lang.pick("en haut ", "at the top ")
    return weather.copy(under = weather.under + listOf((if (weather.under.isEmpty()) high else "\n$high") to false, top to true), spoken = listOfNotNull(weather.spoken, high + top).joinToString(", "))
  }

  /** « Orange : pluie · vent »: a level and what it is for. */
  fun warningTitle(level: String?, labels: List<String>): String = Vigil.levelShort(level) + Lang.pick("$NBSP: ", ": ") + labels.joinToString(" · ") { it.replaceFirstChar(Char::lowercase) }

  /** The three figures of a place: its wind, its rain, its sun; at the hour [then] when one is chosen. One that is not known leaves its room to the others. */
  fun figures(p: PointNow, now: Long, then: HomeThen?): List<CoverFigure> =
    if (then == null) listOfNotNull(wind(p, HomeBoard.gustAhead(p, now)), rain(p, now), sun(p, now))
    else listOfNotNull(wind(then.point, if (then.windOfDay) Lang.pick("max du jour", "day’s highest") else null), rainThen(then.point), sun(p, then.at))

  /** « 28 km/h », « raf. 99 à 12 h »: a gust to come goes before the one of now ([instead]). */
  private fun wind(p: PointNow, instead: String?): CoverFigure? {
    val v = p.windKmh ?: return null
    return CoverFigure(
      Lang.pick("Vent", "Wind"),
      Units.speed(v),
      instead ?: p.gustKmh?.let { Lang.pick("rafales ${Units.windFigure(it)}", "gusts ${Units.windFigure(it)}") },
      tone = WindScale.tileTone(v),
      deg = p.windDeg,
    )
  }

  private fun rainKey(snow: Boolean) = if (snow) Lang.pick("Neige", "Snow") else Lang.pick("Pluie", "Rain")

  private fun none() = Lang.pick("aucune", "none")

  /**
   * The rain, that of the tile of the board ([HomeBoard.rainTile]): the one under way and its strength, the wait for the one the radar sees coming, else the hour
   * of the next one and its amount, else until when it stays dry.
   */
  private fun rain(p: PointNow, now: Long): CoverFigure? {
    val off = p.utcOffsetS
    fun snows(ts: Long) = HomeBoard.kindAt(p, now, ts) in HomeBoard.SNOWY
    val first = if (HomeBoard.nowcastStale(p, now)) null else HomeBoard.nowcastFirst(p, now)
    val bars = if (first == null) emptyList() else HomeBoard.nowcastBars(p, now).filter { it.r > 0 }
    if (first == 0) {
      val rate = bars.firstOrNull()?.r ?: p.rainSoon?.radarRate
      return CoverFigure(rainKey(snows(now)), Lang.pick("en cours", "now"), rate?.let(HomeBoard::intensity))
    }
    val said = if (first == null) null else HomeBoard.rainSaid(p, now)
    if (said != null) {
      val snow = snows(said.at)
      if (said.light) return CoverFigure(rainKey(snow), if (snow) Lang.pick("flocons", "flakes") else Lang.pick("gouttes", "drops"), Lang.pick("possibles", "possible"))
      val strength = bars.firstOrNull { it.at >= said.at }?.r?.let(HomeBoard::intensity)
      return CoverFigure(rainKey(snow), "${said.minutes}${NBSP}min", listOfNotNull(strength, HomeBoard.hm(said.at, off)).joinToString(", "))
    }
    val after = if (first == null) now else HomeBoard.nowcastEnd(p) ?: (now + 3600)
    val next = HomeBoard.nextRainAt(p, now, after) ?: return null
    if (!next.wet) return CoverFigure(rainKey(false), none(), Lang.pick("jusqu’à ${next.day}${next.time}", "until ${next.day}${next.time}"))
    val at = HomeBoard.rainSlots(p, now).firstOrNull { it.wet && it.to > after }?.let { maxOf(it.from, after) } ?: after
    val mm = HomeBoard.nextShower(p, now, after)?.takeIf { it.from <= at && it.to > at }?.mm ?: p.hours.firstOrNull { at in it.timeUtc until it.timeUtc + 3600 }?.rainMm
    return CoverFigure(rainKey(snows(at)), next.time, listOfNotNull(next.day.trim().ifEmpty { null }, mm?.takeIf { it >= 0.05 }?.let(HomeBoard::mmText)).joinToString(" · ").ifEmpty { Lang.pick("prévue", "forecast") })
  }

  /** The rain of the hour chosen. */
  private fun rainThen(p: PointNow): CoverFigure? {
    val h = p.hours.firstOrNull() ?: return null
    val mm = h.rainMm ?: return null
    return CoverFigure(rainKey(HomeBoard.wmoPrecip(h.weatherCode) in HomeBoard.SNOWY && mm >= 0.05), if (mm < 0.05) none() else HomeBoard.mmText(mm), Lang.pick("dans l’heure", "in the hour"))
  }

  /** The next time the sun crosses the horizon: « 17 h 38 », « coucher ». None where it does not that day. */
  private fun sun(p: PointNow, at: Long): CoverFigure? {
    val day = HomeBoard.sunDay(p, at) ?: return null
    val key = Lang.pick("Soleil", "Sun")
    val rise = day.rise ?: return null
    val set = day.set ?: return null
    if (at < rise) return CoverFigure(key, HomeBoard.hm(rise, p.utcOffsetS), Lang.pick("lever", "sunrise"))
    if (at < set) return CoverFigure(key, HomeBoard.hm(set, p.utcOffsetS), Lang.pick("coucher", "sunset"))
    return HomeBoard.sunDay(p, at, back = -1)?.rise?.let { CoverFigure(key, HomeBoard.hm(it, p.utcOffsetS), Lang.pick("lever demain", "sunrise tomorrow")) }
  }

  /** The [figures] of the top of the [area][Drawing.Of.area] where at least two of them are known, else those of the place ([own]). */
  fun mountainFigures(figures: List<CoverFigure>, own: List<CoverFigure>): List<CoverFigure> = figures.takeIf { it.size >= 2 } ?: own

  /**
   * Whether the answer of [card] is that of what the page has over it: the beach the place is at, or the one followed there and drawn, the ski area it is at. It
   * is said on the picture then, and its card would only say it again with the same drawing.
   */
  fun answers(drawing: Drawing, card: GoBlock.Card): Boolean {
    val of = drawing as? Drawing.Of ?: return false
    val shore = of.shore
    val beach = card.followed
    return when {
      card.trip != null -> false
      card.area != null -> of.area?.id == card.area.area.id
      beach != null -> shore != null && Geo.km(shore.lat, shore.lon, beach.at.lat, beach.at.lon) <= DrawnScenes.HERE_KM
      else -> shore != null && !shore.afar
    }
  }

  /** « La plage : plutôt non  Orages prévus »; a beach followed that the place is not at has its name. */
  fun answer(card: GoBlock.Card, offsetS: Int): CoverGo {
    val words = GoWords.of(card.answer, offsetS)
    val what = card.followed?.let { SeaBoard.shortName(it.at.name) } ?: if (card.subject == GoSubject.Mountain) Lang.pick("La montagne", "The mountain") else Lang.pick("La plage", "The beach")
    val about = if (card.tomorrow) "$what, ${GoWords.TOMORROW()}" else what
    return CoverGo(words.copy(head = about + Lang.pick("$NBSP: ", ": ") + words.head.replaceFirstChar { it.lowercase() }), words.spoken(card.subject, card.name, card.tomorrow))
  }
}
