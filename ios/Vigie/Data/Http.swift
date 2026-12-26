import Foundation

/// A read that did not succeed: the server's status, or a body that is not what the app reads.
enum ApiError: Error, Equatable {
  case status(Int)
  case unreadable
}

/// The app's one HTTP client: URLSession with the timeouts of the Android app's (`Http.kt`: 15 s to connect, 25 s in all) and
/// the app's `User-Agent`. The disk cache is URLCache's, which keeps an answer as long as the server's `Cache-Control`
/// allows; nothing is shown from it once stale.
struct Http {
  let session: URLSession

  init(session: URLSession? = nil) {
    if let session {
      self.session = session
    } else {
      let configuration = URLSessionConfiguration.default
      configuration.timeoutIntervalForRequest = 15
      configuration.timeoutIntervalForResource = 25
      configuration.httpAdditionalHeaders = ["User-Agent": Config.userAgent]
      self.session = URLSession(configuration: configuration)
    }
  }

  /// The bytes of [url], asked with [accept]; an `ApiError.status` for an answer that is not a success.
  func get(_ url: URL, accept: String = "application/json") async throws -> Data {
    var request = URLRequest(url: url)
    request.setValue(accept, forHTTPHeaderField: "Accept")
    let (data, response) = try await session.data(for: request)
    guard let http = response as? HTTPURLResponse else { throw ApiError.unreadable }
    guard (200..<300).contains(http.statusCode) else { throw ApiError.status(http.statusCode) }
    return data
  }
}
