import XCTest

final class TelaTestes: XCTestCase {
    private func abrir() -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-teste"]
        app.launch()
        return app
    }

    private func item(_ app: XCUIApplication, _ id: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: id).firstMatch
    }

    func testVoiceOverOuveOsDadosSemSimbolos() throws {
        let app = abrir()
        XCTAssertTrue(item(app, "distancia").waitForExistence(timeout: 20))
        XCTAssertEqual(item(app, "distancia").value as? String, "0,65 metros")
        XCTAssertEqual(item(app, "nivel").value as? String, "Média")
        let foto = XCTAttachment(screenshot: app.screenshot())
        foto.name = "tela"
        foto.lifetime = .keepAlways
        add(foto)
        if #available(iOS 17.0, *) {
            try app.performAccessibilityAudit(for: [.sufficientElementDescription, .trait])
        }
    }

    func testMudarOAlcanceSalvaSozinho() {
        let app = abrir()
        let medio = app.buttons["Modo Médio, 1,50 metros"]
        XCTAssertTrue(medio.waitForExistence(timeout: 20))
        medio.tap()
        XCTAssertTrue(app.staticTexts["Alcance de 1,50 m salvo (teste)."].waitForExistence(timeout: 5))
        XCTAssertEqual(item(app, "alcance").value as? String, "1,50 metros")
    }
}
