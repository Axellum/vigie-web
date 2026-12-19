import SwiftUI

@main
struct VigieApp: App {
  var body: some Scene {
    WindowGroup { RootView() }
  }
}

struct RootView: View {
  enum Tab: String {
    case home, map
  }

  @State private var model = Self.firstModel()
  @State private var tab: Tab = Tab(rawValue: LaunchOptions.startTab ?? "") ?? .home

  var body: some View {
    TabView(selection: $tab) {
      HomeView(model: model)
        .tabItem { Label("Accueil", systemImage: "house") }
        .tag(Tab.home)
      MapScreen(place: model.place)
        .tabItem { Label("Carte", systemImage: "map") }
        .tag(Tab.map)
    }
    .tint(Palette.accent)
    .preferredColorScheme(.dark)
  }

  /// The place of the first page: the default one, or, with a recorded answer (debug builds), the place that answer is about.
  private static func firstModel() -> HomeViewModel {
    #if DEBUG
      if let file = LaunchOptions.fixturePoint,
        let data = try? Data(contentsOf: file),
        let point = try? PointResponse.decode(data),
        let lat = point.coordinates?.lat,
        let lon = point.coordinates?.lon
      {
        return HomeViewModel(place: Place(name: "Réponse enregistrée", lat: lat, lon: lon))
      }
    #endif
    return HomeViewModel()
  }
}
