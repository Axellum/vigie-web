import SwiftUI

/// The map page: the base map and the place. The layers of the Android map (spots, wind, radar, towns) come one by one.
struct MapScreen: View {
  var place: Place

  var body: some View {
    ZStack(alignment: .bottomLeading) {
      MapLibreView(place: place).ignoresSafeArea(edges: .top)
      // The credit of the base map, always visible (rule 3 of AGENTS.md); MapLibre's own button repeats it.
      Text("© OpenStreetMap contributors · OpenFreeMap")
        .font(.caption2)
        .padding(.horizontal, 6)
        .padding(.vertical, 2)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 4))
        .padding(8)
    }
  }
}
