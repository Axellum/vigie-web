import Foundation

/// A place: a name and coordinates. Same idea as the Android app's `Place`; « Ici » (the place that follows the phone)
/// and the place search come later.
struct Place: Equatable, Hashable, Identifiable {
  var name: String
  var lat: Double
  var lon: Double

  /// The point at four decimals, « 47.7482,-3.3702 »: the same key as the Android app's `pointKey`.
  var pointKey: String { String(format: "%.4f,%.4f", lat, lon) }
  var id: String { pointKey }
}

/// What `/v1/point` says about a place, reduced to what the home page shows. A value the API did not give stays nil and
/// shows as « — »: nothing is invented (rule 1 of AGENTS.md). Every field is optional so that a field the API adds, drops
/// or leaves null never fails the whole read.
struct PointResponse: Decodable, Equatable {
  var serverUtc: Int?
  var utcOffsetS: Int?
  var localAlertLevel: String?
  var coordinates: Coordinates?
  var current: Current?
  var daily: [Day]?
  var hourly: [Hour]?
  var rainNowcast: RainNowcast?
  var weatherAttribution: String?

  enum CodingKeys: String, CodingKey {
    case serverUtc = "server_utc"
    case utcOffsetS = "utc_offset_s"
    case localAlertLevel = "local_alert_level"
    case coordinates
    case current
    case daily
    case hourly
    case rainNowcast = "rain_nowcast"
    case weatherAttribution = "weather_attribution"
  }

  struct Coordinates: Decodable, Equatable {
    var lat: Double?
    var lon: Double?
  }

  struct Current: Decodable, Equatable {
    var tempC: Double?
    var feelsLikeC: Double?
    var humidityPct: Double?
    var pressureHpa: Double?
    var windKmh: Double?
    var gustKmh: Double?
    var windDeg: Double?
    var rain1hMm: Double?
    var weatherCode: Int?
    var uvIndex: Double?

    enum CodingKeys: String, CodingKey {
      case tempC = "temp_c"
      case feelsLikeC = "feels_like_c"
      case humidityPct = "humidity_pct"
      case pressureHpa = "pressure_hpa"
      case windKmh = "wind_kmh"
      case gustKmh = "gust_kmh"
      case windDeg = "wind_deg"
      case rain1hMm = "rain_1h_mm"
      case weatherCode = "weather_code"
      case uvIndex = "uv_index"
    }
  }

  /// One day of `daily`: its date is the place's own calendar day, « 2026-10-20 ».
  struct Day: Decodable, Equatable, Identifiable {
    var date: String
    var code: Int?
    var tmin: Double?
    var tmax: Double?
    var rainMm: Double?
    var rainProbabilityPct: Double?
    var windMax: Double?

    var id: String { date }

    enum CodingKeys: String, CodingKey {
      case date, code, tmin, tmax
      case rainMm = "rain_mm"
      case rainProbabilityPct = "rain_probability_pct"
      case windMax = "wind_max"
    }
  }

  /// One hour of `hourly` (`compact=false`), from the start of the hour [timeUtc].
  struct Hour: Decodable, Equatable, Identifiable {
    var timeUtc: Int
    var tempC: Double?
    var precipitationMm: Double?
    var precipitationProbabilityPct: Double?
    var windKmh: Double?
    var windGustKmh: Double?
    var weatherCode: Int?
    var isDay: Bool?

    var id: Int { timeUtc }

    enum CodingKeys: String, CodingKey {
      case timeUtc = "time_utc"
      case tempC = "temp_c"
      case precipitationMm = "precipitation_mm"
      case precipitationProbabilityPct = "precipitation_probability_pct"
      case windKmh = "wind_kmh"
      case windGustKmh = "wind_gust_kmh"
      case weatherCode = "weather_code"
      case isDay = "is_day"
    }
  }

  /// `rain_nowcast`: the rain of the hour to come, by steps of [intervalMinutes].
  struct RainNowcast: Decodable, Equatable {
    var intervalMinutes: Int?
    var mmPerStep: [Double]?
    var rainExpected60m: Bool?

    enum CodingKeys: String, CodingKey {
      case intervalMinutes = "interval_minutes"
      case mmPerStep = "mm_per_step"
      case rainExpected60m = "rain_expected_60m"
    }
  }

  static func decode(_ data: Data) throws -> PointResponse {
    try JSONDecoder().decode(PointResponse.self, from: data)
  }
}
