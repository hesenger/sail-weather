import XCTest

/// Captures each layout for visual review. Every check of behavior is in SailWeatherUITests.
@MainActor
final class ScreenshotTests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws { launch(appearance: "light") }

    private func launch(appearance: String) {
        app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-language", "automatic", "-databaseName", "screens-\(UUID().uuidString).sqlite", "-fakePosition", "-23.1,-44.25", "-fakeWeather", "ok",
                               "-appearance", appearance]
        app.launch()
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 15))
    }

    override func tearDown() async throws {
        XCUIDevice.shared.orientation = .portrait
    }

    private func capture(_ name: String) {
        Thread.sleep(forTimeInterval: 1.5) // Lets the map finish drawing.
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func testOrientations() { captureOrientations("light") }

    func testDarkOrientations() {
        launch(appearance: "dark")
        captureOrientations("dark")
    }

    private func captureOrientations(_ suffix: String) {
        capture("portrait-\(suffix)")
        XCUIDevice.shared.orientation = .landscapeLeft
        if UIDevice.current.userInterfaceIdiom == .pad {
            Thread.sleep(forTimeInterval: 1)
            resize(toWidth: 1.0) // iPadOS keeps the window size of the last run.
        }
        capture("landscape-\(suffix)")
    }

    func testPanelAndDetails() {
        let handle = app.descendants(matching: .any)["panel-handle"]
        if handle.exists {
            let grip = handle.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.5))
            grip.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.08)))
            capture("panel-full")
            handle.tap()
            capture("panel-middle")
            handle.tap()
            capture("panel-peek")
        }
        app.buttons["open-details"].tap()
        XCTAssertTrue(app.buttons["close-details"].waitForExistence(timeout: 5))
        capture("details")
    }

    /// iPad windows can be resized by dragging the bottom corner. Runs last: the size is kept.
    func testWindowSizes() throws {
        try XCTSkipIf(UIDevice.current.userInterfaceIdiom != .pad, "Only iPad has resizable windows")
        XCUIApplication(bundleIdentifier: "com.apple.Maps").terminate() // May still share the screen after SideBySideTests.
        app.activate()
        XCUIDevice.shared.orientation = .landscapeLeft
        Thread.sleep(forTimeInterval: 1)
        resize(toWidth: 0.35)
        capture("window-narrow")
        // The window grows from its centre, so approach half of the screen in steps.
        for _ in 0..<5 {
            let window = app.windows.firstMatch.frame
            guard abs(window.width - 590) > 20 else { break }
            drag(from: window, to: window.maxX - 6 + (590 - window.width) / 2)
        }
        capture("window-half")
    }

    /// Drags the bottom corner of the window to a fraction of the screen width.
    private func resize(toWidth fraction: Double) {
        let window = app.windows.firstMatch.frame
        drag(from: window, to: window.minX + 1180 * fraction)
    }

    private func drag(from window: CGRect, to x: CGFloat) {
        let screen = XCUIApplication(bundleIdentifier: "com.apple.springboard").coordinate(withNormalizedOffset: .zero)
        let corner = screen.withOffset(.init(dx: window.maxX - 6, dy: window.maxY - 6))
        corner.press(forDuration: 0.3, thenDragTo: screen.withOffset(.init(dx: x, dy: 815)))
        Thread.sleep(forTimeInterval: 1)
        print("WINDOW \(window) -> \(app.windows.firstMatch.frame)")
    }
}
