import Foundation

/// The French words of the screens, the same as the Android app's `Words.kt` and the site's. Pure functions, tested without
/// a device (`VigieTests/WordsTests.swift`). Times are in UTC seconds; the offset is the place's, from `/v1/point`.
enum Words {
  static let nbsp = "\u{00A0}"
  static let none = "—"

  /// WMO weather code to words (the Android app's `Words.weather`).
  static func weather(_ code: Int?) -> String {
    guard let code else { return none }
    switch code {
    case 0: return "Ciel clair"
    case 1: return "Peu nuageux"
    case 2: return "Éclaircies"
    case 3: return "Couvert"
    case 45, 48: return "Brouillard"
    case 51...55: return "Bruine"
    case 56, 57: return "Bruine verglaçante"
    case 61: return "Pluie faible"
    case 63: return "Pluie"
    case 65: return "Forte pluie"
    case 66, 67: return "Pluie verglaçante"
    case 71...77, 85, 86: return "Neige"
    case 80, 81: return "Averses"
    case 82: return "Fortes averses"
    case 95...: return "Orage"
    default: return "Nuageux"
    }
  }

  /// A clear sky at night is « Nuit claire » (the Android app's `weatherAt`).
  static func weather(_ code: Int?, day: Bool?) -> String {
    day == false && code == 0 ? "Nuit claire" : weather(code)
  }

  private static let directions = ["nord", "nord-est", "est", "sud-est", "sud", "sud-ouest", "ouest", "nord-ouest"]

  /// « du nord », « d'ouest », « de sud-ouest »: where the wind comes from.
  static func windFrom(_ degrees: Double?) -> String {
    guard let degrees else { return "" }
    let turn = (degrees.truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360)
    let name = directions[Int((turn / 45).rounded()) % 8]
    switch name {
    case "nord", "sud": return "du \(name)"
    case "est", "ouest": return "d'\(name)"
    default: return "de \(name)"
    }
  }

  /// « 14° », « −3° » (typographic minus), never « −0° ».
  static func degrees(_ celsius: Double?) -> String {
    guard let celsius else { return none }
    let n = Int(celsius.rounded())
    return n < 0 ? "−\(-n)°" : "\(n)°"
  }

  static func kmh(_ value: Double?) -> String {
    guard let value else { return none }
    return "\(Int(value.rounded()))\(nbsp)km/h"
  }

  static func percent(_ value: Double?) -> String {
    guard let value else { return none }
    return "\(Int(value.rounded()))\(nbsp)%"
  }

  /// Millimetres of rain with one decimal under 10 (« 0,4 mm », « 12 mm »), a comma as French writes it.
  static func millimetres(_ value: Double?) -> String {
    guard let value else { return none }
    if value >= 9.95 { return "\(Int(value.rounded()))\(nbsp)mm" }
    let tenths = Int((value * 10).rounded())
    return tenths % 10 == 0 ? "\(tenths / 10)\(nbsp)mm" : "\(tenths / 10),\(tenths % 10)\(nbsp)mm"
  }

  /// « 14 h » for the hour that starts at [utc] in a place [offsetS] seconds from UTC.
  static func hour(_ utc: Int, offsetS: Int) -> String {
    let local = ((utc + offsetS) % 86_400 + 86_400) % 86_400
    return "\(local / 3600)\(nbsp)h"
  }

  private static let weekdays = ["dim.", "lun.", "mar.", "mer.", "jeu.", "ven.", "sam."]

  /// « lun. 19 » for the day « 2026-10-19 » (the place's own calendar day); the date as given when it is not one.
  static func day(_ date: String) -> String {
    let parts = date.split(separator: "-").compactMap { Int($0) }
    guard parts.count == 3 else { return date }
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(secondsFromGMT: 0)!
    guard let day = calendar.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2])) else { return date }
    let weekday = calendar.component(.weekday, from: day) - 1
    return "\(weekdays[weekday])\(nbsp)\(parts[2])"
  }
}
