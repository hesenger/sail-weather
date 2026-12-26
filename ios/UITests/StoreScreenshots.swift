import XCTest

/// Pictures for the App Store and the site, with the real forecast. Runs only from tools/store-screenshots.sh.
@MainActor
final class StoreScreenshots: XCTestCase {
    func testCapture() throws {
        try XCTSkipIf(ProcessInfo.processInfo.environment["STORE"] == nil, "Only for the store pictures")
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        XCUIDevice.shared.orientation = isPad ? .landscapeLeft : .portrait
        for (language, locale, place) in [("en", "en_US", "25.7,-80.1"), ("es", "es_ES", "39.5,2.5"), ("pt-BR", "pt_BR", "-22.78,-41.85")] {
            for appearance in ["light", "dark"] {
                let app = XCUIApplication()
                app.launchArguments = ["-AppleLanguages", "(\(language))", "-AppleLocale", locale, "-language", "automatic",
                                       "-databaseName", "store-\(UUID().uuidString).sqlite", "-fakePosition", place, "-appearance", appearance, "-knowsLongPress", "YES"]
                app.launch()
                XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 20))
                capture("\(language)-\(appearance)")
                let handle = app.descendants(matching: .any)["panel-handle"]
                if handle.exists, appearance == "light" {
                    let grip = handle.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.5))
                    grip.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.08)))
                    capture("\(language)-hours")
                }
                app.terminate()
            }
        }
    }

    private func capture(_ name: String) {
        Thread.sleep(forTimeInterval: 2) // Lets the map finish drawing.
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
