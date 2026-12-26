import CoreLocation
import Observation
import SailCore

/// GPS position while the app is open. Works without internet.
@MainActor @Observable
final class LocationSource: NSObject {
    private(set) var isDenied: Bool
    @ObservationIgnored var onUpdate: ((StoredPosition) -> Void)?
    @ObservationIgnored private let manager = CLLocationManager()
    @ObservationIgnored private let fake: Coordinate?
    @ObservationIgnored private let alwaysDenied: Bool

    init(fake: Coordinate?, isDenied: Bool = false) {
        self.fake = fake
        self.isDenied = isDenied
        alwaysDenied = isDenied
        super.init()
        manager.delegate = self
        manager.activityType = .otherNavigation
        // The forecast changes over miles, so save battery.
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
        manager.distanceFilter = 50
    }

    func start() {
        if alwaysDenied { return }
        if let fake {
            onUpdate?(StoredPosition(coordinate: fake, recordedAt: Date()))
            return
        }
        if manager.authorizationStatus == .notDetermined { manager.requestWhenInUseAuthorization() }
        manager.startUpdatingLocation()
    }

    func stop() { if fake == nil { manager.stopUpdatingLocation() } }
}

extension LocationSource: @preconcurrency CLLocationManagerDelegate {
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        if alwaysDenied { return }
        isDenied = fake == nil && [.denied, .restricted].contains(manager.authorizationStatus)
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let last = locations.last, last.horizontalAccuracy >= 0 else { return }
        onUpdate?(StoredPosition(
            coordinate: Coordinate(latitude: last.coordinate.latitude, longitude: last.coordinate.longitude),
            recordedAt: last.timestamp))
    }

    /// Without a fix the last saved position stays on screen, with its age.
    func locationManager(_ manager: CLLocationManager, didFailWithError error: any Error) {}
}
