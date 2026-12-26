import XCTest

@MainActor
final class SailWeatherUITests: XCTestCase {
    private let database = "uitest-\(UUID().uuidString).sqlite"

    override func setUp() async throws { continueAfterFailure = false }

    private func launch(_ scenario: String, position: String = "-23.1,-44.25") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-language", "automatic", "-databaseName", database, "-fakePosition", position, "-fakeWeather", scenario]
        app.launch()
        return app
    }

    private func badge(_ app: XCUIApplication) -> XCUIElement { app.buttons["sync-badge"] }

    private func waitForLabel(_ element: XCUIElement, containing text: String, timeout: TimeInterval = 10) {
        let predicate = NSPredicate(format: "label CONTAINS[c] %@", text)
        let expectation = XCTNSPredicateExpectation(predicate: predicate, object: element)
        XCTAssertEqual(XCTWaiter().wait(for: [expectation], timeout: timeout), .completed,
                       "Expected '\(text)' in '\(element.label)'")
    }

    func testSyncThenOpenOfflineWithSavedData() {
        var app = launch("ok")
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        let wind = app.staticTexts["wind-now"].label
        XCTAssertNotNil(Int(wind))
        app.terminate()

        app = launch("offline")
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.staticTexts["wind-now"].label, wind)
        waitForLabel(badge(app), containing: "Sem internet")
    }

    func testFailedSyncKeepsDataAndExplains() {
        var app = launch("ok")
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        app.terminate()

        // The stale scenario offers no new run, so force a download by moving far away with a broken answer.
        app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-language", "automatic", "-databaseName", database, "-fakePosition", "-23.4,-44.25", "-fakeWeather", "invalid"]
        app.launch()
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 5))
        badge(app).tap()
        app.buttons["sync-now"].tap()
        XCTAssertTrue(app.staticTexts["A previsão veio incompleta e foi recusada. Os dados salvos foram mantidos."].waitForExistence(timeout: 10))
        app.buttons["close-details"].tap()
        waitForLabel(badge(app), containing: "Falha")
        XCTAssertTrue(app.staticTexts["wind-now"].exists)
    }

    func testEmptyStateWithoutInternet() {
        let app = launch("offline")
        XCTAssertTrue(app.buttons["sync-now-empty"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Ainda sem previsão salva"].exists)
        XCTAssertFalse(app.staticTexts["wind-now"].exists)
    }

    func testSlowNetworkShowsProgressThenUpdatesTheBadge() {
        let app = launch("slow")
        waitForLabel(badge(app), containing: "Sincronizando", timeout: 4)
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 20))
        waitForLabel(badge(app), containing: "agora")
    }

    func testOneTapSwitchesBetweenSunAndNight() {
        let app = launch("ok")
        let button = app.buttons["toggle-appearance"]
        XCTAssertTrue(button.waitForExistence(timeout: 10))
        let before = button.label
        let after = before == "Mudar para o modo sol" ? "Mudar para o modo noite" : "Mudar para o modo sol"
        for _ in 0..<3 {
            button.tap()
            waitForLabel(button, containing: after, timeout: 3)
            button.tap()
            waitForLabel(button, containing: before, timeout: 3)
        }
    }

    func testWithoutPositionAsksForTheGPS() {
        let app = launch("ok", position: "denied")
        XCTAssertTrue(app.staticTexts["no-position"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["open-settings"].exists)
        XCTAssertFalse(app.staticTexts["wind-now"].waitForExistence(timeout: 3))
    }

    func testStaleForecastIsFlagged() {
        let app = launch("stale")
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        waitForLabel(badge(app), containing: "Desatualizado")
    }

    func testEveryLicenseOpens() {
        let app = launch("ok")
        app.buttons["open-details"].tap()
        let licenses = app.buttons["licenses"]
        for _ in 0..<8 where !(licenses.exists && licenses.isHittable) { app.swipeUp() }
        licenses.tap()
        for (name, words) in [("MapLibre Native", "MapLibre contributors"), ("GRDB.swift", "Gwendal"), ("OpenStreetMap (ODbL)", "Open Database License"),
                              ("Open-Meteo, ECMWF (CC BY 4.0)", "Attribution 4.0"), ("Protomaps", "Protomaps LLC"), ("Archivo", "Archivo Project"),
                              ("Noto Sans", "Noto Project"), ("Phosphor Icons", "Phosphor")] {
            app.buttons[name].firstMatch.tap()
            let text = app.staticTexts.containing(NSPredicate(format: "label CONTAINS %@", words)).firstMatch
            XCTAssertTrue(text.waitForExistence(timeout: 5), name)
            app.navigationBars.buttons.firstMatch.tap()
        }
    }

    func testLanguageChangesAtOnce() {
        let app = launch("ok")
        XCTAssertTrue(app.staticTexts["Vento (nós)"].firstMatch.waitForExistence(timeout: 10))
        for (language, wind, close, sync) in [("English", "Wind (kn)", "Close", "Updated"), ("Español", "Viento (nudos)", "Cerrar", "Actualizado"),
                                             ("Português", "Vento (nós)", "Fechar", "Atualizado")] {
            badge(app).tap()
            let picker = app.buttons["language"].firstMatch
            for _ in 0..<4 where !picker.exists || !picker.isHittable { app.swipeUp() }
            picker.tap()
            app.buttons[language].firstMatch.tap()
            let done = app.buttons["close-details"]
            waitForLabel(done, containing: close, timeout: 4)
            done.tap()
            XCTAssertTrue(app.staticTexts[wind].firstMatch.waitForExistence(timeout: 4))
            waitForLabel(badge(app), containing: sync, timeout: 4)
            let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            attachment.name = "language-\(language)"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
    }

    func testPlaceWithoutForecastIsExplained() {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-language", "automatic",
                               "-databaseName", database, "-fakePosition", "10,100", "-fakeWeather", "ok"]
        app.launch()
        XCTAssertTrue(app.staticTexts["Sem previsão para esta região"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["wind-now"].exists)
    }
}
