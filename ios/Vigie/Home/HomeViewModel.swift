import Foundation
import Observation

/// The state of the home page: one place and the last read of its point.
@Observable
@MainActor
final class HomeViewModel {
  enum Phase: Equatable {
    case loading
    case loaded(PointResponse)
    case failed(String)
  }

  private(set) var place: Place
  private(set) var phase: Phase = .loading
  private let repository: PointRepository

  init(place: Place = Config.defaultPlace, repository: PointRepository = PointRepository()) {
    self.place = place
    self.repository = repository
  }

  func load() async {
    // The last good read stays on screen while a new one is under way (never an empty page after the first read).
    if case .loaded = phase {} else { phase = .loading }
    do {
      phase = .loaded(try await repository.point(for: place))
    } catch is CancellationError {
      return
    } catch {
      if case .loaded = phase { return }
      phase = .failed(Self.words(for: error))
    }
  }

  func select(_ newPlace: Place) async {
    guard newPlace != place else { return }
    place = newPlace
    phase = .loading
    await load()
  }

  static func words(for error: Error) -> String {
    switch error {
    case ApiError.status(429): return "Trop de lectures à la suite : réessayez dans une minute."
    case ApiError.status: return "Le serveur de Vigie ne répond pas comme prévu."
    case ApiError.unreadable: return "La réponse du serveur n'a pas pu être lue."
    default: return "Pas de réseau, ou le serveur est injoignable."
    }
  }
}
