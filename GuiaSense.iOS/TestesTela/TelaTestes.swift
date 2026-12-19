import XCTest

final class TelaTestes: XCTestCase {
    private func abrir(_ estado: String = "media", extras: [String] = []) -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-estado", estado] + extras + ["-teste"]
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
        if #available(iOS 17.0, *) {
            try app.performAccessibilityAudit(for: [.sufficientElementDescription, .trait])
        }
    }

    private func fotografar(_ app: XCUIApplication, _ nome: String) {
        Thread.sleep(forTimeInterval: 2.5)  // tempo para acompanhar no vídeo
        let foto = XCTAttachment(screenshot: app.screenshot())
        foto.name = nome
        foto.lifetime = .keepAlways
        add(foto)
    }

    /// Passa por todos os estados da tela, para o vídeo e as fotos que o GitHub guarda.
    func testDemonstracao() {
        let telas = [("livre", "Livre, sem obstáculo"), ("leve", "0,85 metros"), ("media", "0,65 metros"),
                     ("forte", "0,25 metros"), ("falha", "Sensor com falha"), ("offline", "sem leitura")]
        for (i, tela) in telas.enumerated() {
            let app = abrir(tela.0)
            XCTAssertTrue(item(app, "distancia").waitForExistence(timeout: 20))
            XCTAssertEqual(item(app, "distancia").value as? String, tela.1)
            fotografar(app, "\(i + 1)-\(tela.0)")
        }
        let app = abrir("livre")
        app.buttons["Modo Médio, 1,50 metros"].tap()
        fotografar(app, "7-alcance-medio")
        app.swipeUp()
        fotografar(app, "8-fim-da-tela")
        let grande = abrir("media", extras: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"])
        XCTAssertTrue(item(grande, "status").waitForExistence(timeout: 20))
        fotografar(grande, "9-letra-grande")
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
