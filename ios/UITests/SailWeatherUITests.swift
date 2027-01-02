import XCTest

@MainActor
final class SailWeatherUITests: XCTestCase {
    private let database = "uitest-\(UUID().uuidString).sqlite"

    override func setUp() async throws { continueAfterFailure = false }

    private func launch(_ scenario: String, position: String = "-23.1,-44.25") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-language", "automatic", "-knowsLongPress", "NO", "-databaseName", database, "-fakePosition", position, "-fakeWeather", scenario]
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

    private func onMap(_ app: XCUIApplication, _ x: Double, _ y: Double) -> XCUICoordinate {
        app.descendants(matching: .any)["map"].firstMatch.coordinate(withNormalizedOffset: .init(dx: x, dy: y))
    }

    private func attach(_ name: String) {
        Thread.sleep(forTimeInterval: 1) // Lets the map finish drawing.
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func testHoldingTheMapShowsAPlaceNearby() {
        let app = launch("ok")
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["map-hint"].exists)
        attach("hint")
        onMap(app, 0.3, 0.25).press(forDuration: 1)
        let place = app.staticTexts["chosen-place"]
        XCTAssertTrue(place.waitForExistence(timeout: 5))
        waitForLabel(place, containing: "MN de você", timeout: 3)
        XCTAssertTrue(app.staticTexts["wind-now"].exists)
        XCTAssertFalse(app.buttons["map-hint"].exists)
        attach("chosen-near")
        app.buttons["toggle-appearance"].tap()
        attach("chosen-other-appearance")
        // The name of the place stays with the numbers while the panel opens.
        app.buttons["sync-badge"].swipeUp()
        XCTAssertTrue(place.isHittable)
        attach("chosen-expanded")
        app.buttons["sync-badge"].swipeDown() // The open panel covers the buttons of the map.
        app.buttons["recenter"].tap()
        XCTAssertTrue(place.waitForNonExistence(timeout: 3))
        XCTAssertTrue(app.staticTexts["wind-now"].exists)
    }

    /// The whole panel is its own handle: up opens it, down closes it, and the content never scrolls inside.
    func testDraggingTheContentMovesThePanel() throws {
        let app = launch("ok")
        let wind = app.staticTexts["wind-now"]
        XCTAssertTrue(wind.waitForExistence(timeout: 10))
        let handle = app.descendants(matching: .any)["panel-handle"]
        try XCTSkipUnless(handle.exists, "Only the compact layout has the bottom panel")
        let gap = wind.frame.minY - handle.frame.minY
        let middle = handle.frame.minY

        func drag(_ element: XCUIElement, by y: Double) {
            let start = element.coordinate(withNormalizedOffset: .init(dx: 0.5, dy: 0.5))
            start.press(forDuration: 0.05, thenDragTo: start.withOffset(.init(dx: 0, dy: y)))
            RunLoop.current.run(until: .now + 0.6)
            XCTAssertEqual(wind.frame.minY - handle.frame.minY, gap, accuracy: 1, "The content scrolled")
        }

        let hours = app.scrollViews["hour-table"]
        drag(hours, by: -300)
        let full = handle.frame.minY
        XCTAssertLessThan(full, middle - 100)
        attach("panel-dragged-full")
        // Sideways still belongs to the hours.
        hours.swipeLeft()
        XCTAssertEqual(handle.frame.minY, full, accuracy: 1)
        drag(wind, by: 250)
        XCTAssertEqual(handle.frame.minY, middle, accuracy: 1)
        drag(wind, by: 300)
        XCTAssertGreaterThan(handle.frame.minY, middle + 100)
        attach("panel-dragged-peek")
    }

    /// The largest size without the accessibility ones, chosen by many people.
    func testLargerTextLooksRight() {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-language", "automatic", "-databaseName", database,
                               "-fakePosition", "-23.1,-44.25", "-fakeWeather", "ok",
                               "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryXXXL"]
        app.launch()
        let wind = app.staticTexts["wind-now"]
        XCTAssertTrue(wind.waitForExistence(timeout: 10))
        attach("larger-text-middle")
        wind.swipeUp()
        RunLoop.current.run(until: .now + 0.6)
        attach("larger-text-full")
        XCTAssertTrue(app.scrollViews["hour-table"].isHittable)
    }

    /// With very large text the content does not fit even in the open panel, so there it scrolls.
    func testLargeTextIsStillReachable() throws {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-language", "automatic", "-databaseName", database,
                               "-fakePosition", "-23.1,-44.25", "-fakeWeather", "ok",
                               "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        let wind = app.staticTexts["wind-now"]
        XCTAssertTrue(wind.waitForExistence(timeout: 10))
        let handle = app.descendants(matching: .any)["panel-handle"]
        try XCTSkipUnless(handle.exists, "Only the compact layout has the bottom panel")
        let middle = handle.frame.minY
        wind.swipeUp()
        RunLoop.current.run(until: .now + 0.6)
        let full = handle.frame.minY
        XCTAssertLessThan(full, middle - 100)
        let gap = wind.frame.minY - full
        app.swipeUp()
        attach("large-text-scrolled")
        XCTAssertLessThan(wind.frame.minY - handle.frame.minY, gap - 50)
        XCTAssertEqual(handle.frame.minY, full, accuracy: 1)
        app.swipeDown()
        app.swipeDown()
        RunLoop.current.run(until: .now + 0.6)
        XCTAssertGreaterThan(handle.frame.minY, full + 100)
    }

    /// A distant place has its own saved forecast, and the one of the boat stays saved.
    func testDistantPlaceIsKeptWithoutInternetAndSoIsTheBoat() {
        var app = launch("ok")
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        for _ in 0..<3 { onMap(app, 0.3, 0.1).press(forDuration: 0.05, thenDragTo: onMap(app, 0.3, 0.4)) }
        onMap(app, 0.3, 0.25).press(forDuration: 1)
        XCTAssertTrue(app.staticTexts["chosen-place"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        let label = app.staticTexts["chosen-place"].label
        attach("chosen-far")
        app.terminate()

        app = launch("offline")
        XCTAssertTrue(app.staticTexts["chosen-place"].waitForExistence(timeout: 5))
        XCTAssertEqual(app.staticTexts["chosen-place"].label, label)
        XCTAssertTrue(app.staticTexts["wind-now"].exists)
        app.buttons["leave-chosen"].tap()
        XCTAssertTrue(app.staticTexts["chosen-place"].waitForNonExistence(timeout: 3))
        XCTAssertTrue(app.staticTexts["wind-now"].exists)
        app.terminate()

        app = launch("offline")
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["chosen-place"].exists)
    }

    /// Found by any part of the name, without internet for the search, and still named after opening the app again.
    func testSearchFindsAPlaceByName() {
        var app = launch("ok")
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        attach("search-button")
        app.buttons["open-search"].tap()
        let field = app.textFields["search-text"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5))
        field.typeText("arat")
        let results = app.buttons.matching(identifier: "search-result")
        let paraty = results.matching(NSPredicate(format: "label BEGINSWITH 'Paraty'")).firstMatch
        XCTAssertTrue(paraty.waitForExistence(timeout: 5))
        XCTAssertTrue(paraty.label.contains("MN de você"))
        attach("search-results")
        paraty.tap()
        XCTAssertTrue(field.waitForNonExistence(timeout: 5))
        let place = app.staticTexts["chosen-place"]
        waitForLabel(place, containing: "Paraty", timeout: 5)
        XCTAssertTrue(app.staticTexts["wind-now"].waitForExistence(timeout: 10))
        attach("search-chosen")
        app.terminate()

        app = launch("offline")
        waitForLabel(app.staticTexts["chosen-place"], containing: "Paraty", timeout: 5)
        // A point touched on the map has no name.
        onMap(app, 0.3, 0.2).press(forDuration: 1)
        waitForLabel(app.staticTexts["chosen-place"], containing: "Ponto no mapa", timeout: 5)
        app.buttons["recenter"].tap()
        XCTAssertTrue(app.staticTexts["chosen-place"].waitForNonExistence(timeout: 3))
    }

    func testSearchWithoutResultsWithoutGPSAndWithLargeText() {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(pt-BR)", "-AppleLocale", "pt_BR", "-language", "automatic", "-databaseName", database,
                               "-fakePosition", "denied", "-fakeWeather", "ok",
                               "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXL"]
        app.launch()
        XCTAssertTrue(app.staticTexts["no-position"].waitForExistence(timeout: 10))
        app.buttons["open-search"].tap()
        let field = app.textFields["search-text"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.typeText("xqz")
        XCTAssertTrue(app.staticTexts["search-none"].waitForExistence(timeout: 5))
        attach("search-none")
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3) + "venice")
        let venice = app.buttons.matching(identifier: "search-result").matching(NSPredicate(format: "label CONTAINS 'Venezia'")).firstMatch
        XCTAssertTrue(venice.waitForExistence(timeout: 5))
        attach("search-large-text")
        app.buttons["close-search"].tap()
        XCTAssertTrue(field.waitForNonExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["no-position"].exists)
    }

    func testPlaceCanBeChosenWithoutGPS() {
        let app = launch("ok", position: "denied")
        XCTAssertTrue(app.staticTexts["no-position"].waitForExistence(timeout: 10))
        attach("overview")
        onMap(app, 0.4, 0.3).press(forDuration: 1)
        let place = app.staticTexts["chosen-place"]
        XCTAssertTrue(place.waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["no-position"].exists)
        attach("chosen-without-gps")
        app.buttons["leave-chosen"].tap()
        XCTAssertTrue(app.staticTexts["no-position"].waitForExistence(timeout: 3))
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

    func testTemperatureUnitChangesAtOnce() {
        let app = launch("ok")
        let now = app.descendants(matching: .any)["temperature-now"].firstMatch
        XCTAssertTrue(now.waitForExistence(timeout: 10))
        for symbol in ["°F", "°C"] {
            badge(app).tap()
            let choice = app.buttons[symbol].firstMatch
            for _ in 0..<4 where !choice.exists || !choice.isHittable { app.swipeUp() }
            let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            attachment.name = "unit-\(symbol)"
            attachment.lifetime = .keepAlways
            add(attachment)
            choice.tap()
            app.buttons["close-details"].tap()
            waitForLabel(now, containing: symbol, timeout: 4)
            XCTAssertTrue(app.staticTexts["Temp. (\(symbol))"].firstMatch.waitForExistence(timeout: 4))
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
