import Foundation

/// Reads `/v1/point`, the weather of a place. The API is the one the Android app reads (`VigieRepository.kt`); the home
/// page of the app asks the point first, the warnings and the activities come with their pages.
struct PointRepository {
  var baseURL: URL = Config.apiBase
  var http = Http()

  /// The URL of the point of [place], at four decimals as the Android app asks it.
  func url(for place: Place) -> URL {
    var components = URLComponents(url: baseURL.appendingPathComponent("v1/point"), resolvingAgainstBaseURL: false)!
    components.queryItems = [
      URLQueryItem(name: "lat", value: String(format: "%.4f", place.lat)),
      URLQueryItem(name: "lon", value: String(format: "%.4f", place.lon)),
      URLQueryItem(name: "compact", value: "false"),
    ]
    return components.url!
  }

  func point(for place: Place) async throws -> PointResponse {
    // A recorded answer, in a debug build started with `-vigieFixturePoint` (the CI's screenshots): no network.
    if let file = LaunchOptions.fixturePoint {
      return try PointResponse.decode(Data(contentsOf: file))
    }
    let data = try await http.get(url(for: place))
    do {
      return try PointResponse.decode(data)
    } catch {
      throw ApiError.unreadable
    }
  }
}
