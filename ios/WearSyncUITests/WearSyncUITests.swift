import XCTest

/// Goes through the app as someone without a watch would, in French, and keeps a picture of every screen.
@MainActor
final class WearSyncUITests: XCTestCase {
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    private func launch(_ arguments: String...) -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(fr)", "-AppleLocale", "fr_FR"] + arguments
        app.launch()
        return app
    }

    private func picture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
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
        for (number, tab) in ["Appareils", "Notifications", "Santé", "Réglages"].enumerated() {
            open(tab, in: app)
            picture("0\(number + 2)-\(tab)")
            app.swipeUp()
            picture("0\(number + 2)-\(tab)-more")
        }
        app.swipeUp()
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

    func testHealthAsksForAccess() {
        let app = launch()
        XCTAssertTrue(app.tabBars.buttons["Santé"].waitForExistence(timeout: 30))
        open("Santé", in: app)
        app.switches["Afficher sur la montre"].switches.firstMatch.tap()
        sleep(8)
        picture("10-health-request")
        let tree = XCTAttachment(string: app.debugDescription)
        tree.name = "10-health-request-tree"
        tree.lifetime = .keepAlways
        add(tree)
    }

    func testLargeText() {
        let app = launch("-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL")
        XCTAssertTrue(app.tabBars.buttons["Accueil"].waitForExistence(timeout: 30))
        picture("20-large-home")
        for (number, tab) in ["Appareils", "Notifications", "Santé", "Réglages"].enumerated() {
            open(tab, in: app)
            picture("2\(number + 1)-large-\(tab)")
        }
    }
}
