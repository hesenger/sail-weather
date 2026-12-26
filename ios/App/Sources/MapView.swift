import MapLibre
import SailCore
import SwiftUI

/// Offline map with the boat, the point chosen by a long press and the forecast area.
struct MapView: UIViewRepresentable {
    var boat: Coordinate?
    var chosen: Coordinate?
    var area: ForecastGrid?
    var isDark: Bool
    var language: String
    var insets: EdgeInsets
    /// Changes when the user asks to go back to the boat.
    var recenterCount: Int
    var onLongPress: (Coordinate) -> Void

    private var target: Coordinate? { chosen ?? boat }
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
        show(target, on: map, zoom: Self.boatZoom, animated: false)
        map.addGestureRecognizer(UILongPressGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.longPressed)))
        map.isAccessibilityElement = true
        map.accessibilityIdentifier = "map"
        map.accessibilityLabel = tr("map.title")
        context.coordinator.isDark = isDark
        context.coordinator.language = language
        context.coordinator.recenterCount = recenterCount
        context.coordinator.hadTarget = target != nil
        return map
    }

    func updateUIView(_ map: MLNMapView, context: Context) {
        let coordinator = context.coordinator
        coordinator.onLongPress = onLongPress
        coordinator.boat = boat
        coordinator.chosen = chosen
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
        // From far away the finger is not precise, so a point chosen there is brought closer.
        let firstTarget = !coordinator.hadTarget && target != nil
        let chosenFromAfar = chosen != nil && chosen != coordinator.lastChosen && map.zoomLevel < 5.5
        coordinator.hadTarget = target != nil
        coordinator.lastChosen = chosen
        if coordinator.recenterCount != recenterCount || firstTarget || chosenFromAfar {
            coordinator.recenterCount = recenterCount
            show(target, on: map, zoom: chosenFromAfar && !firstTarget ? 6 : Self.boatZoom, animated: !firstTarget)
        }
        coordinator.draw(on: map)
    }

    private func show(_ target: Coordinate?, on map: MLNMapView, zoom: Double, animated: Bool) {
        // Wide enough to go from one coast to another.
        map.minimumZoomLevel = target == nil ? 0 : 2
        map.maximumZoomLevel = 11
        map.setCenter(target?.location ?? Self.overviewCenter, zoomLevel: target == nil ? 0.6 : zoom, animated: animated)
    }

    private var uiInsets: UIEdgeInsets {
        UIEdgeInsets(top: insets.top, left: insets.leading, bottom: insets.bottom, right: insets.trailing)
    }

    @MainActor
    final class Coordinator: NSObject, @preconcurrency MLNMapViewDelegate {
        var isDark = false
        var language = ""
        var recenterCount = 0
        var hadTarget = false
        var lastChosen: Coordinate?
        var onLongPress: ((Coordinate) -> Void)?
        var boat: Coordinate?
        var chosen: Coordinate?
        var area: ForecastGrid?
        private var drawnBoat: Coordinate?
        private var drawnChosen: Coordinate?
        private var drawnArea: ForecastGrid?

        @objc func longPressed(_ gesture: UILongPressGestureRecognizer) {
            guard gesture.state == .began, let map = gesture.view as? MLNMapView else { return }
            let point = map.convert(gesture.location(in: map), toCoordinateFrom: map)
            UIImpactFeedbackGenerator(style: .medium, view: map).impactOccurred()
            onLongPress?(Coordinate(latitude: point.latitude, longitude: point.longitude))
        }

        func mapView(_ mapView: MLNMapView, didFinishLoading style: MLNStyle) {
            drawnBoat = nil
            drawnChosen = nil
            drawnArea = nil
            let areaSource = MLNShapeSource(identifier: BasemapStyle.areaSource, shape: nil)
            style.addSource(areaSource)
            let outline = MLNLineStyleLayer(identifier: "area-outline", source: areaSource)
            outline.lineColor = NSExpression(forConstantValue: isDark ? UIColor.systemTeal : UIColor.systemBlue)
            outline.lineWidth = NSExpression(forConstantValue: 1.5)
            outline.lineDashPattern = NSExpression(forConstantValue: [4, 3])
            style.addLayer(outline)

            for (source, color) in [(BasemapStyle.positionSource, UIColor.systemRed), (BasemapStyle.chosenSource, UIColor(Palette.action))] {
                let shape = MLNShapeSource(identifier: source, shape: nil)
                style.addSource(shape)
                let dot = MLNCircleStyleLayer(identifier: source, source: shape)
                // A ring for the chosen point, so it is not mistaken for the boat even without colors.
                let isBoat = source == BasemapStyle.positionSource
                let resolved = color.resolvedColor(with: UITraitCollection(userInterfaceStyle: isDark ? .dark : .light))
                dot.circleRadius = NSExpression(forConstantValue: isBoat ? 9 : 10)
                dot.circleColor = NSExpression(forConstantValue: isBoat ? resolved : UIColor.white)
                dot.circleStrokeColor = NSExpression(forConstantValue: isBoat ? UIColor.white : resolved)
                dot.circleStrokeWidth = NSExpression(forConstantValue: isBoat ? 3 : 6)
                style.addLayer(dot)
            }
            draw(on: mapView)
        }

        func draw(on map: MLNMapView) {
            guard let style = map.style else { return }
            if drawnBoat != boat { drawnBoat = boat; mark(boat, BasemapStyle.positionSource, style) }
            if drawnChosen != chosen { drawnChosen = chosen; mark(chosen, BasemapStyle.chosenSource, style) }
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

        private func mark(_ place: Coordinate?, _ source: String, _ style: MLNStyle) {
            (style.source(withIdentifier: source) as? MLNShapeSource)?.shape = place.map { place in
                let point = MLNPointFeature()
                point.coordinate = place.location
                return point
            }
        }
    }
}

extension Coordinate {
    var location: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: latitude, longitude: longitude) }
}
