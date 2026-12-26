import MapLibre
import SwiftUI
import UIKit

/// MapLibre Native on iOS, the engine the Android app's map uses (`maplibre-android`): the same style language, so the layers
/// of the Android map (`MapLayers.kt`) can be written here layer by layer. For now: the base map and one dot on the place.
struct MapLibreView: UIViewRepresentable {
  var place: Place
  var zoom: Double = 8

  func makeCoordinator() -> Coordinator { Coordinator() }

  func makeUIView(context: Context) -> MLNMapView {
    let map = MLNMapView(frame: .zero, styleURL: Config.baseMapStyle)
    map.delegate = context.coordinator
    map.automaticallyAdjustsContentInset = false
    map.setCenter(CLLocationCoordinate2D(latitude: place.lat, longitude: place.lon), zoomLevel: zoom, animated: false)
    context.coordinator.place = place
    return map
  }

  func updateUIView(_ map: MLNMapView, context: Context) {
    guard context.coordinator.place != place else { return }
    context.coordinator.place = place
    context.coordinator.showPlace(on: map)
    map.setCenter(CLLocationCoordinate2D(latitude: place.lat, longitude: place.lon), zoomLevel: zoom, animated: true)
  }

  final class Coordinator: NSObject, MLNMapViewDelegate {
    var place: Place?
    private static let sourceId = "vigie-place"
    private static let layerId = "vigie-place-dot"

    func mapView(_ mapView: MLNMapView, didFinishLoading style: MLNStyle) {
      let source = MLNShapeSource(identifier: Self.sourceId, shape: feature(), options: nil)
      style.addSource(source)
      let dot = MLNCircleStyleLayer(identifier: Self.layerId, source: source)
      dot.circleRadius = NSExpression(forConstantValue: 8)
      dot.circleColor = NSExpression(forConstantValue: UIColor(red: 0.30, green: 0.80, blue: 0.55, alpha: 1))
      dot.circleStrokeWidth = NSExpression(forConstantValue: 3)
      dot.circleStrokeColor = NSExpression(forConstantValue: UIColor.white)
      style.addLayer(dot)
    }

    func showPlace(on mapView: MLNMapView) {
      (mapView.style?.source(withIdentifier: Self.sourceId) as? MLNShapeSource)?.shape = feature()
    }

    private func feature() -> MLNPointFeature {
      let point = MLNPointFeature()
      if let place { point.coordinate = CLLocationCoordinate2D(latitude: place.lat, longitude: place.lon) }
      return point
    }
  }
}
