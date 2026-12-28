import XCTest

/// Goes through the app as someone without a watch would, in French, and keeps a picture of every screen.
@MainActor
final class WearSyncUITests: XCTestCase {
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    private func launch(_ arguments: String...) -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(fr)", "-AppleLocale", "fr_FR", "-hasSeenWelcome", "YES"] + arguments
        app.launch()
        return app
    }

    private func picture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    /// A feature, whose label also says its state.
    private func row(_ name: String, in app: XCUIApplication) -> XCUIElement {
        let found = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
        if !found.waitForExistence(timeout: 5) || !found.isHittable { app.swipeUp() }
        return found
    }

    func testWelcome() {
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(fr)", "-AppleLocale", "fr_FR", "-hasSeenWelcome", "NO"]
        app.launch()
        for page in 1...3 {
            XCTAssertTrue(app.buttons["Continuer"].waitForExistence(timeout: 30))
            picture("30-welcome-\(page)")
            app.buttons["Continuer"].tap()
        }
        XCTAssertTrue(app.buttons["Commencer"].waitForExistence(timeout: 10))
        picture("30-welcome-4")
        app.buttons["Commencer"].tap()
        XCTAssertTrue(app.tabBars.buttons["Accueil"].waitForExistence(timeout: 10))
    }

    private func open(_ tab: String, in app: XCUIApplication) {
        app.tabBars.buttons[tab].tap()
        XCTAssertTrue(app.navigationBars.firstMatch.waitForExistence(timeout: 5), "\(tab) did not open")
    }

    func testEveryScreenOpens() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Accueil"].waitForExistence(timeout: 30))
        picture("01-home")
        app.buttons["Connecter l’app Santé"].tap()
        XCTAssertTrue(app.navigationBars["Santé"].waitForExistence(timeout: 5))
        for (number, tab) in ["Fonctions", "Notifications", "Santé", "Réglages"].enumerated() {
            open(tab, in: app)
            picture("0\(number + 2)-\(tab)")
            app.swipeUp()
            picture("0\(number + 2)-\(tab)-more")
        }
        app.swipeUp()
        app.buttons["Montre"].tap()
        XCTAssertTrue(app.buttons["Rechercher des montres"].waitForExistence(timeout: 5))
        picture("06-watch")
        app.navigationBars.buttons.firstMatch.tap()
        app.buttons["Diagnostic"].tap()
        XCTAssertTrue(app.navigationBars["Diagnostic"].waitForExistence(timeout: 5))
        picture("06-diagnostics")
        open("Notifications", in: app)
        app.swipeDown()
        app.buttons["Réponses rapides"].tap()
        let field = app.textFields.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.tap()
        field.typeText("J'arrive\n")
        XCTAssertTrue(app.staticTexts["J'arrive"].waitForExistence(timeout: 5))
        picture("07-answers")
        open("Accueil", in: app)
        picture("08-home-answers-done")
    }

    /// The simulator then remembers the answers, for HealthStoreTests.
    func testHealthAsksToWrite() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Santé"].waitForExistence(timeout: 30))
        open("Santé", in: app)
        let connect = app.buttons["Connecter à l’app Santé"]
        allowEverything(in: app, picture: "10-health-write") { connect.tap() }
        XCTAssertTrue(connect.waitForNonExistence(timeout: 10), "still asks to connect")
    }

    func testThenHealthAsksToRead() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Santé"].waitForExistence(timeout: 30))
        open("Santé", in: app)
        let toggle = app.switches["Afficher sur la montre"]
        allowEverything(in: app, picture: "11-health-read") {
            if toggle.value as? String == "1" { toggle.switches.firstMatch.tap() }
            toggle.switches.firstMatch.tap()
        }
        XCTAssertFalse(app.buttons["Connecter à l’app Santé"].exists, "the permission to write was lost")
        picture("12-health-allowed")
    }

    /// For AgendaStoreTests.
    func testAgendaAsksForAccess() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Fonctions"].waitForExistence(timeout: 30))
        open("Fonctions", in: app)
        row("Agenda et listes", in: app).tap()
        // A tap may be lost while the simulator is still busy.
        for _ in 0..<3 where !springboard.alerts.firstMatch.exists {
            app.switches["Afficher sur la montre"].switches.firstMatch.tap()
            if springboard.alerts.firstMatch.waitForExistence(timeout: 15) { break }
        }
        for name in ["13-calendar", "14-reminders"] {
            let alert = springboard.alerts.firstMatch
            XCTAssertTrue(alert.waitForExistence(timeout: 30), "iOS did not ask: \(name)")
            picture(name)
            print("WearSync: \(name): \(alert.buttons.allElementsBoundByIndex.map(\.label))")
            let full = alert.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'Full Access'")).firstMatch
            (full.exists ? full : alert.buttons.element(boundBy: alert.buttons.count - 1)).tap()
            sleep(2)
        }
        XCTAssertFalse(app.buttons["Autoriser l’accès complet dans Réglages"].waitForExistence(timeout: 3))
        picture("15-agenda-allowed")
    }

    func testCardsAreAdded() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Fonctions"].waitForExistence(timeout: 30))
        open("Fonctions", in: app)
        row("Cartes et billets", in: app).tap()
        app.buttons["Ajouter une carte"].tap()
        let name = app.textFields["Nom"]
        XCTAssertTrue(name.waitForExistence(timeout: 10))
        name.tap()
        name.typeText("Boulangerie")
        app.descendants(matching: .any)["Numéro ou texte du code"].firstMatch.tap()
        app.typeText("CLIENT-42")
        picture("18-add-card")
        app.buttons["Ajouter"].tap()
        XCTAssertTrue(app.staticTexts["Boulangerie"].waitForExistence(timeout: 10))
        picture("19-cards")
    }

    func testRoutesOpen() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Fonctions"].waitForExistence(timeout: 30))
        open("Fonctions", in: app)
        row("Itinéraires", in: app).tap()
        XCTAssertTrue(app.buttons["Ajouter un fichier GPX"].waitForExistence(timeout: 10))
        picture("23-routes")
        app.navigationBars.buttons.firstMatch.tap()
        row("Notes vocales", in: app).tap()
        XCTAssertTrue(app.navigationBars["Notes vocales"].waitForExistence(timeout: 10))
        picture("24-voice-notes")
        app.navigationBars.buttons.firstMatch.tap()
        row("Mails", in: app).tap()
        app.buttons["Ajouter un compte"].tap()
        XCTAssertTrue(app.textFields["Adresse mail"].waitForExistence(timeout: 10))
        picture("26-mail")
        app.buttons["Annuler"].tap()
        app.navigationBars.buttons.firstMatch.tap()
        row("Assistants", in: app).tap()
        XCTAssertTrue(app.secureTextFields["Clé d’API"].firstMatch.waitForExistence(timeout: 10))
        picture("27-assistants")
    }

    /// With the server of scripts/home-assistant/fake.py, at an address of the local network and without encryption.
    func testHomeAssistant() throws {
        guard let address = ProcessInfo.processInfo.environment["HOME_ADDRESS"] else { throw XCTSkip("no server") }
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Fonctions"].waitForExistence(timeout: 30))
        open("Fonctions", in: app)
        row("Home Assistant", in: app).tap()
        let field = app.textFields["homeassistant.local"], key = app.secureTextFields["Clé d’accès"]
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        field.tap()
        field.typeText(address)
        key.tap()
        key.typeText("fausse")
        app.buttons["Connecter"].tap()
        XCTAssertTrue(app.staticTexts["Home Assistant refuse cette clé."].waitForExistence(timeout: 20))
        picture("21-home-refused")
        key.tap()
        key.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 8) + "cle-de-test")
        app.buttons["Connecter"].tap()
        let lamp = app.buttons.containing(NSPredicate(format: "label CONTAINS 'light.salon'")).firstMatch
        XCTAssertTrue(lamp.waitForExistence(timeout: 20))
        lamp.tap()
        XCTAssertTrue(app.staticTexts["Salon"].waitForExistence(timeout: 5))
        picture("22-home-connected")
    }

    /// The service may refuse GitHub's machines: either answer must be shown.
    func testWeather() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Fonctions"].waitForExistence(timeout: 30))
        open("Fonctions", in: app)
        row("Météo", in: app).tap()
        let toggle = app.switches["Météo sur la montre"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 10))
        toggle.switches.firstMatch.tap()
        let alert = springboard.alerts.firstMatch
        XCTAssertTrue(alert.waitForExistence(timeout: 30), "iOS did not ask for the location")
        picture("16-location")
        alert.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'While Using'")).firstMatch.tap()
        let updated = app.staticTexts["Dernière mise à jour"].waitForExistence(timeout: 40)
        let failed = app.staticTexts["Le service météo n’a pas répondu. WearSync réessaiera."].exists
        print("WearSync: weather updated \(updated), service silent \(failed)")
        picture("17-weather")
        XCTAssertTrue(updated || failed)
    }

    private func allowEverything(in app: XCUIApplication, picture name: String, ask: () -> Void) {
        let all = app.cells["UIA.Health.AuthSheet.AllCategoryButton"]
        // A tap may be lost while the simulator is still busy.
        var taps = 0
        let began = Date.now
        repeat {
            taps += 1
            ask()
        } while !all.waitForExistence(timeout: 20) && taps < 3
        XCTAssertTrue(all.exists, "iOS did not ask")
        print("WearSync: \(name) after \(taps) taps, \(Int(Date.now.timeIntervalSince(began))) s")
        picture(name)
        all.tap()
        app.buttons["UIA.Health.Allow.Button"].tap()
        XCTAssertTrue(all.waitForNonExistence(timeout: 10))
    }

    /// Through iOS's own screens: saved on the iPhone, then read back.
    func testBackupIsSavedAndRestored() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Réglages"].waitForExistence(timeout: 30))
        open("Réglages", in: app)
        let save = app.buttons["Sauvegarder mes réglages"]
        for _ in 0..<4 where !(save.exists && save.isHittable) { app.swipeUp() }
        save.tap()
        let write = app.navigationBars.buttons.matching(NSPredicate(format: "label IN {'Enregistrer', 'Déplacer', 'Save', 'Move'}")).firstMatch
        XCTAssertTrue(write.waitForExistence(timeout: 30))
        picture("31-backup")
        write.tap()
        let restore = app.buttons["Restaurer mes réglages"]
        XCTAssertTrue(write.waitForNonExistence(timeout: 20))
        XCTAssertTrue(restore.waitForExistence(timeout: 10))
        restore.tap()
        let file = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH 'WearSync' AND (label CONTAINS 'json' OR elementType == \(XCUIElement.ElementType.cell.rawValue))")).firstMatch
        // iOS may open on the recent files, or on the list of places.
        let browse = app.tabBars["DOC.browsingModeTabBar"].buttons["Explorer"]
        if !file.waitForExistence(timeout: 10), browse.exists { browse.tap() }
        let place = app.cells.matching(NSPredicate(format: "label CONTAINS 'Sur mon iPhone'")).firstMatch
        if !file.waitForExistence(timeout: 10), place.exists { place.tap() }
        picture("32-restore")
        XCTAssertTrue(file.waitForExistence(timeout: 30), app.debugDescription)
        // Its icon, not its name. A tap may be lost while the simulator is still busy.
        let icon = app.cells.matching(NSPredicate(format: "label BEGINSWITH 'WearSync.json'")).firstMatch
        let replace = app.buttons["Remplacer"]
        for _ in 0..<4 where !replace.exists && icon.exists {
            icon.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).tap()
            if replace.waitForExistence(timeout: 8) { break }
        }
        picture("33-after-choosing")
        XCTAssertTrue(replace.waitForExistence(timeout: 10), app.debugDescription)
        picture("33-replace")
        replace.tap()
        XCTAssertTrue(replace.waitForNonExistence(timeout: 10))
        XCTAssertFalse(app.alerts.firstMatch.exists)
    }

    func testLargeText() {
        let app = launch("-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL")
        XCTAssertTrue(app.tabBars.buttons["Accueil"].waitForExistence(timeout: 30))
        picture("20-large-home")
        for (number, tab) in ["Fonctions", "Notifications", "Santé", "Réglages"].enumerated() {
            open(tab, in: app)
            picture("2\(number + 1)-large-\(tab)")
        }
    }
}
