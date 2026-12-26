import MapLibre
import SailCore
import SwiftUI

/// Offline map with the boat and the forecast area.
struct MapView: UIViewRepresentable {
    var boat: Coordinate?
    var area: ForecastGrid?
    var isDark: Bool
    var language: String
    var insets: EdgeInsets
    /// Changes when the user asks to go back to the boat.
    var recenterCount: Int

    private static let boatZoom = 8.3
    /// Before the first fix: the Atlantic, with the three coasts that have a forecast.
    private static let overviewCenter = CLLocationCoordinate2D(latitude: 20, longitude: -45)

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> MLNMapView {
        let map = MLNMapView(frame: .zero, styleURL: BasemapStyle.url(dark: isDark, language: language))
        map.delegate = context.coordinator
        map.automaticallyAdjustsContentInset = false
        map.contentInset = uiInsets
        map.allowsRotating = false
        map.allowsTilting = false
        map.compassView.isHidden = true
        map.logoView.isHidden = true
        map.attributionButton.isHidden = true // Credits are in the sync details screen.
        show(boat, on: map, animated: false)
        map.isAccessibilityElement = true
        map.accessibilityIdentifier = "map"
        map.accessibilityLabel = tr("map.title")
        context.coordinator.isDark = isDark
        context.coordinator.language = language
        context.coordinator.recenterCount = recenterCount
        context.coordinator.hadBoat = boat != nil
        return map
    }

    func updateUIView(_ map: MLNMapView, context: Context) {
        let coordinator = context.coordinator
        coordinator.boat = boat
        coordinator.area = area
        if coordinator.isDark != isDark || coordinator.language != language {
            coordinator.isDark = isDark
            coordinator.language = language
            map.styleURL = BasemapStyle.url(dark: isDark, language: language)
        }
        if map.contentInset != uiInsets {
            let kept = map.centerCoordinate
            map.contentInset = uiInsets
            map.setCenter(kept, animated: false)
        }
        // The first fix may arrive after the map is on screen. Later ones never move a map the user is reading.
        let firstFix = !coordinator.hadBoat && boat != nil
        coordinator.hadBoat = coordinator.hadBoat || boat != nil
        if coordinator.recenterCount != recenterCount || firstFix {
            coordinator.recenterCount = recenterCount
            show(boat, on: map, animated: !firstFix)
        }
        coordinator.draw(on: map)
    }

    private func show(_ boat: Coordinate?, on map: MLNMapView, animated: Bool) {
        // Without a position only the overview is useful, and the app has the whole world only up to zoom 2.
        map.minimumZoomLevel = boat == nil ? 0 : 5
        map.maximumZoomLevel = boat == nil ? 2.9 : 11
        map.setCenter(boat?.location ?? Self.overviewCenter, zoomLevel: boat == nil ? 0.6 : Self.boatZoom, animated: animated)
    }

    private var uiInsets: UIEdgeInsets {
        UIEdgeInsets(top: insets.top, left: insets.leading, bottom: insets.bottom, right: insets.trailing)
    }

    @MainActor
    final class Coordinator: NSObject, @preconcurrency MLNMapViewDelegate {
        var isDark = false
        var language = ""
        var recenterCount = 0
        var hadBoat = false
        var boat: Coordinate?
        var area: ForecastGrid?
        private var drawnBoat: Coordinate?
        private var drawnArea: ForecastGrid?

        func mapView(_ mapView: MLNMapView, didFinishLoading style: MLNStyle) {
            drawnBoat = nil
            drawnArea = nil
            let areaSource = MLNShapeSource(identifier: BasemapStyle.areaSource, shape: nil)
            style.addSource(areaSource)
            let outline = MLNLineStyleLayer(identifier: "area-outline", source: areaSource)
            outline.lineColor = NSExpression(forConstantValue: isDark ? UIColor.systemTeal : UIColor.systemBlue)
            outline.lineWidth = NSExpression(forConstantValue: 1.5)
            outline.lineDashPattern = NSExpression(forConstantValue: [4, 3])
            style.addLayer(outline)

            let boatSource = MLNShapeSource(identifier: BasemapStyle.positionSource, shape: nil)
            style.addSource(boatSource)
            let dot = MLNCircleStyleLayer(identifier: "boat", source: boatSource)
            dot.circleRadius = NSExpression(forConstantValue: 9)
            dot.circleColor = NSExpression(forConstantValue: UIColor.systemRed)
            dot.circleStrokeColor = NSExpression(forConstantValue: UIColor.white)
            dot.circleStrokeWidth = NSExpression(forConstantValue: 3)
            style.addLayer(dot)
            draw(on: mapView)
        }

        func draw(on map: MLNMapView) {
            guard let style = map.style else { return }
            if drawnBoat != boat, let source = style.source(withIdentifier: BasemapStyle.positionSource) as? MLNShapeSource {
                source.shape = boat.map { boat in
                    let point = MLNPointFeature()
                    point.coordinate = boat.location
                    return point
                }
                drawnBoat = boat
            }
            if drawnArea != area, let source = style.source(withIdentifier: BasemapStyle.areaSource) as? MLNShapeSource {
                source.shape = area.map { grid in
                    let last = grid.side - 1
                    var corners = [(0, 0), (0, last), (last, last), (last, 0), (0, 0)]
                        .map { grid.point(row: $0.0, column: $0.1).location }
                    return MLNPolylineFeature(coordinates: &corners, count: UInt(corners.count))
                }
                drawnArea = area
            }
        }
    }
}

extension Coordinate {
    var location: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: latitude, longitude: longitude) }
}
