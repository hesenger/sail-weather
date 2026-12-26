import Foundation
import SailCore

/// Launch arguments used by UI tests and simulator runs. Ignored in release builds.
struct LaunchOptions {
    var databaseName = "sail.sqlite"
    var resetsDatabase = false
    var fakePosition: Coordinate?
    var deniesPosition = false
    var provider: any WeatherProvider = TileProvider()
    var isOffline = false

    init(arguments: [String] = ProcessInfo.processInfo.arguments) {
        #if DEBUG
        func value(_ name: String) -> String? {
            arguments.firstIndex(of: name).flatMap { arguments.indices.contains($0 + 1) ? arguments[$0 + 1] : nil }
        }
        if let name = value("-databaseName") { databaseName = name }
        resetsDatabase = arguments.contains("-resetDatabase")
        deniesPosition = value("-fakePosition") == "denied"
        if let position = value("-fakePosition")?.split(separator: ",").compactMap({ Double($0) }), position.count == 2 {
            fakePosition = Coordinate(latitude: position[0], longitude: position[1])
        }
        if let scenario = value("-fakeWeather").flatMap(FakeWeatherProvider.Scenario.init(rawValue:)) {
            provider = FakeWeatherProvider(scenario)
            isOffline = scenario == .offline
        }
        #endif
    }
}
