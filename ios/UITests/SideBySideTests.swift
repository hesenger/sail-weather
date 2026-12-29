import XCTest

/// Puts the app beside Maps, which stands in for Navionics: the main way the app is used on the iPad.
@MainActor
final class SideBySideTests: XCTestCase {
    func testBesideMaps() throws {
        try XCTSkipIf(UIDevice.current.userInterfaceIdiom != .pad, "Only iPad shows two apps")
        XCUIDevice.shared.orientation = .landscapeLeft
        let maps = XCUIApplication(bundleIdentifier: "com.apple.Maps")
        maps.launch()
        Thread.sleep(forTimeInterval: 3)
        Self.shrink(maps)
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-databaseName", "side-\(UUID().uuidString).sqlite",
                               "-fakePosition", "-23.1,-44.25", "-fakeWeather", "ok"]
        app.launch()
        XCTAssertTrue(app.buttons["sync-badge"].waitForExistence(timeout: 10))
        Self.split(app)
        capture("side-by-side")
        let window = app.windows.firstMatch.frame
        print("WINDOW", window, "MAPS", maps.windows.firstMatch.frame)
        XCTAssertLessThan(window.width, 620)
        XCTAssertTrue(app.staticTexts["wind-now"].isHittable)
    }

    /// Tiles the app on one half and the app opened before it on the other. Holding the window buttons opens the menu.
    static func split(_ app: XCUIApplication) {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        shrink(app)
        app.windows.firstMatch.coordinate(withNormalizedOffset: .zero).withOffset(.init(dx: 40, dy: 50)).press(forDuration: 1.5)
        // The menu is in the language of the system.
        let names = ["Left and Right", "Left & Right", "Izquierda y derecha", "Esquerda e Direita"]
        let split = springboard.buttons.matching(NSPredicate(format: "label IN[c] %@", names)).firstMatch
        XCTAssertTrue(split.waitForExistence(timeout: 5), "Menu: \(springboard.buttons.allElementsBoundByIndex.map(\.label))")
        split.tap()
        Thread.sleep(forTimeInterval: 4)
    }

    /// A full screen window hides its buttons, and stays out when another app is tiled.
    static func shrink(_ app: XCUIApplication) {
        let screen = XCUIApplication(bundleIdentifier: "com.apple.springboard").coordinate(withNormalizedOffset: .zero)
        let full = app.windows.firstMatch.frame
        guard full.width > 1100 else { return }
        screen.withOffset(.init(dx: full.maxX - 6, dy: full.maxY - 6))
            .press(forDuration: 0.3, thenDragTo: screen.withOffset(.init(dx: 800, dy: 815)))
        Thread.sleep(forTimeInterval: 1)
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
