import XCTest

/// Pictures for the App Store and the site, with the real forecast. Runs only from tools/store-screenshots.sh,
/// which also sets the language of the simulator: the status bar of the iPad shows the date and the name of the app.
@MainActor
final class StoreScreenshots: XCTestCase {
    /// Places where the real forecast had all three wind colors in the next hours. Choose again before new pictures.
    private static let places = ["en": ("en_US", "41.2,-72.9", "Sail Weather"), "es": ("es_ES", "42.6,3.2", "Vela y Tiempo"),
                                 "pt-BR": ("pt_BR", "-23.0,-43.7", "Vela e Tempo")]
    private var language = ""

    override func setUp() async throws {
        continueAfterFailure = false
        language = ProcessInfo.processInfo.environment["STORE"] ?? ""
        try XCTSkipIf(language.isEmpty, "Only for the store pictures")
    }

    func testCapture() throws {
        let (_, place, _) = try XCTUnwrap(Self.places[language])
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        XCUIDevice.shared.orientation = isPad ? .landscapeLeft : .portrait
        for appearance in ["light", "dark"] {
            let app = XCUIApplication()
            app.launchArguments = arguments(place, appearance)
            app.launch()
            XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 20))
            fillScreen(app)
            capture("\(language)-\(appearance)", of: app)
            let handle = app.descendants(matching: .any)["panel-handle"]
            if handle.exists, appearance == "light" {
                let closed = app.staticTexts["wind-now"].frame.minY
                let grip = handle.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.5))
                grip.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.08)))
                Thread.sleep(forTimeInterval: 1)
                XCTAssertLessThan(app.staticTexts["wind-now"].frame.minY, closed - 100, "The panel did not open")
                capture("\(language)-hours", of: app)
            }
            app.terminate()
        }
    }

    /// Beside Maps, which stands in for the navigation app.
    func testBesideMaps() throws {
        try XCTSkipIf(UIDevice.current.userInterfaceIdiom != .pad, "Only iPad shows two apps")
        let (_, place, _) = try XCTUnwrap(Self.places[language])
        XCUIDevice.shared.orientation = .landscapeLeft
        let maps = XCUIApplication(bundleIdentifier: "com.apple.Maps")
        maps.launch()
        Thread.sleep(forTimeInterval: 3) // Otherwise it returns to the place of the last time.
        maps.open(URL(string: "maps://?ll=\(place)&z=10")!)
        Thread.sleep(forTimeInterval: 6)
        SideBySideTests.shrink(maps)
        let app = XCUIApplication()
        app.launchArguments = arguments(place, "light")
        app.launch()
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 20))
        SideBySideTests.split(app)
        XCTAssertLessThan(app.windows.firstMatch.frame.width, 620)
        XCTAssertLessThan(maps.windows.firstMatch.frame.width, 620, "Maps is not beside the app")
        // The list of places covers half of the map.
        let window = maps.windows.firstMatch
        let search = maps.searchFields.firstMatch
        for _ in 0..<3 where !search.exists || search.frame.midY < window.frame.maxY * 0.85 {
            window.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.49))
                .press(forDuration: 0.1, thenDragTo: window.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.97)))
            Thread.sleep(forTimeInterval: 1)
        }
        capture("\(language)-maps", of: app)
    }

    /// Runs after testCapture, which leaves the real forecast saved. The script makes that download 3 hours old and takes the signal out of the status bar.
    func testOffline() throws {
        let (_, place, _) = try XCTUnwrap(Self.places[language])
        XCUIDevice.shared.orientation = UIDevice.current.userInterfaceIdiom == .pad ? .landscapeLeft : .portrait
        let app = XCUIApplication()
        app.launchArguments = arguments(place, "light") + ["-fakeWeather", "offline"]
        app.launch()
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        fillScreen(app)
        capture("\(language)-offline", of: app)
    }

    /// The iPad keeps the size of the window from the last time. Two taps on its top make it fill the screen.
    private func fillScreen(_ app: XCUIApplication) {
        let screen = XCUIApplication(bundleIdentifier: "com.apple.springboard").windows.firstMatch.frame
        let window = app.windows.firstMatch
        if window.frame.width < screen.width {
            window.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0)).withOffset(.init(dx: 0, dy: 12)).doubleTap()
            Thread.sleep(forTimeInterval: 2)
            // The taps also open the menu bar, which stays until the app opens again.
            app.terminate()
            app.launch()
            XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 20))
        }
        XCTAssertEqual(window.frame.width, screen.width, "The app does not fill the screen")
    }

    private func arguments(_ place: String, _ appearance: String) -> [String] {
        ["-language", "automatic", "-databaseName", "store.sqlite", "-fakePosition", place, "-appearance", appearance, "-knowsLongPress", "YES"]
    }

    /// The name under the icon. The label is always complete, so the picture shows whether it is cut.
    func testNameUnderTheIcon() throws {
        let (_, _, name) = try XCTUnwrap(Self.places[language])
        XCUIDevice.shared.orientation = .portrait
        let home = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        XCUIDevice.shared.press(.home)
        // Icons of the other pages exist too, outside the screen.
        let screen = home.windows.firstMatch.frame, icons = home.icons.matching(identifier: name)
        func isOnScreen() -> Bool { icons.allElementsBoundByIndex.contains { !$0.frame.isEmpty && screen.contains($0.frame) } }
        for _ in 0..<8 where !isOnScreen() {
            home.swipeLeft()
            Thread.sleep(forTimeInterval: 1)
        }
        XCTAssertTrue(isOnScreen(), "No icon named \(name)")
        attach("home-\(language)")
    }

    /// The simulator is a window anyone can touch, so the forecast must be on screen before and after the picture.
    private func capture(_ name: String, of app: XCUIApplication) {
        Thread.sleep(forTimeInterval: 2) // Lets the map finish drawing.
        assertForecast(on: app, name)
        attach(name)
        assertForecast(on: app, name)
    }

    private func assertForecast(on app: XCUIApplication, _ name: String) {
        XCTAssertFalse(app.buttons["close-details"].exists, "\(name): another screen covers the forecast")
        XCTAssertTrue(app.staticTexts["wind-now"].isHittable, "\(name): the forecast is not on screen")
    }

    private func attach(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
