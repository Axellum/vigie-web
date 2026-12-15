import Foundation

/// What the app is told at its start. The API is the public one the site and the Android app read.
enum Config {
  /// The public Vigie API, the same as the Android app's `VigieRepository.BASE_URL`.
  static let apiBase = URL(string: "https://vigie.auxfilsdesidees.fr")!

  /// The base map: OpenFreeMap's light style, which the site's own maps draw too (`docs/basemap.md`). The site's copy of its
  /// low zooms speaks a protocol (`vigie-base://`) that MapLibre Native does not know; the Android app rewrites it to
  /// `https`, the iOS app does not do it yet and reads OpenFreeMap alone.
  static let baseMapStyle = URL(string: "https://tiles.openfreemap.org/styles/positron")!

  /// Sent with every read, so that the server can tell the apps apart in its journal.
  static let userAgent = "vigie-ios (+https://github.com/Axellum/vigie-web)"

  /// The place shown until the user picks one. A town's centre, not a position of the user's.
  static let defaultPlace = Place(name: "Lorient", lat: 47.7482, lon: -3.3702)
}

/// Switches for the tests and the screenshots of the CI (`-vigieTab map`, `-vigieFixturePoint <file>` on the command
/// line). The fixture reader is compiled in debug builds only: a release build never reads a file in place of the API.
enum LaunchOptions {
  /// `home` or `map`: the tab shown first.
  static var startTab: String? { UserDefaults.standard.string(forKey: "vigieTab") }

  /// A recorded answer of `/v1/point` to show instead of reading the API (debug builds only).
  static var fixturePoint: URL? {
    #if DEBUG
      guard let path = UserDefaults.standard.string(forKey: "vigieFixturePoint") else { return nil }
      return URL(fileURLWithPath: path)
    #else
      return nil
    #endif
  }
}
