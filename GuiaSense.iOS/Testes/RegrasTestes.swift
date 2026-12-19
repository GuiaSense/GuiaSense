import XCTest
@testable import GuiaSense

/// Mesmos casos do firmware, do site e do Android: as quatro camadas precisam concordar.
final class RegrasTestes: XCTestCase {
    func testDivisasEmMilimetros() {
        let casos: [(Int, Int, Nivel)] = [
            (0, 1000, .forte), (399, 1000, .forte), (400, 1000, .media), (699, 1000, .media),
            (700, 1000, .leve), (999, 1000, .leve), (1000, 1000, .nenhuma),
            (599, 1500, .forte), (600, 1500, .media), (1049, 1500, .media), (1050, 1500, .leve),
            (1499, 1500, .leve), (1500, 1500, .nenhuma), (199, 500, .forte), (200, 500, .media),
            (1399, 2000, .media), (1400, 2000, .leve), (-1, 1000, .nenhuma), (100, 0, .nenhuma),
        ]
        for (d, a, esperado) in casos {
            XCTAssertEqual(AlertaVibracao.classificarMm(d, alcance: a), esperado, "\(d)/\(a)")
        }
    }

    func testLimitarAlcance() {
        XCTAssertEqual(AlertaVibracao.limitarAlcance(0.1), 0.5)
        XCTAssertEqual(AlertaVibracao.limitarAlcance(5), 2.0)
        XCTAssertEqual(AlertaVibracao.limitarAlcance(-2), 1.0)
        XCTAssertEqual(AlertaVibracao.limitarAlcance(.nan), 1.0)
    }

    func testSituacao() {
        XCTAssertEqual(AlertaVibracao.situacao(ultimoMs: nil, sensorOk: true, agoraMs: 10_000), .aguardando)
        XCTAssertEqual(AlertaVibracao.situacao(ultimoMs: 10_000, sensorOk: true, agoraMs: 12_000), .online)
        XCTAssertEqual(AlertaVibracao.situacao(ultimoMs: 10_000, sensorOk: false, agoraMs: 12_000), .sensorComFalha)
        XCTAssertEqual(AlertaVibracao.situacao(ultimoMs: 10_000, sensorOk: false, agoraMs: 20_000), .offline)
    }

    func testTextos() {
        XCTAssertEqual(AlertaVibracao.metros(1.5), "1,50 m")
        XCTAssertEqual(AlertaVibracao.metrosFalado(0.35), "0,35 metros")
    }

    // Vetores de test_pacote_ble e test_pacote_alcance_ble (firmware).
    func testPacotes() {
        XCTAssertEqual(ProtocoloBle.decodificar(Data([1, 3, 1, 0, 0x5E, 0x01, 0xDC, 0x05])),
                       ProtocoloBle.Pacote(nivel: .forte, distancia: 0.35, sensorOk: true, alcance: 1.5))
        XCTAssertEqual(ProtocoloBle.decodificar(Data([1, 0, 3, 0, 0xFF, 0xFF, 0xE8, 0x03])),
                       ProtocoloBle.Pacote(nivel: .nenhuma, distancia: nil, sensorOk: true, alcance: 1.0))
        XCTAssertEqual(ProtocoloBle.decodificar(Data([1, 0, 0, 0, 0xFF, 0xFF, 0xD0, 0x07]))?.sensorOk, false)
        XCTAssertNil(ProtocoloBle.decodificar(Data([1, 3, 1])))
        XCTAssertNil(ProtocoloBle.decodificar(Data([2, 3, 1, 0, 0, 0, 0, 0])))
        XCTAssertNil(ProtocoloBle.decodificar(Data([1, 9, 1, 0, 0, 0, 0, 0])))
        XCTAssertEqual(ProtocoloBle.codificarAlcance(1.5), Data([1, 0xDC, 0x05]))
        XCTAssertEqual(ProtocoloBle.codificarAlcance(0.1), Data([1, 0xF4, 0x01]))
        XCTAssertEqual(ProtocoloBle.codificarAlcance(9), Data([1, 0xD0, 0x07]))
    }

    // Mesmos casos de DecisorAlertaTest.kt.
    func testDecisor() {
        var d = DecisorAlerta()
        XCTAssertFalse(d.deveAlertar(.nenhuma, agoraMs: 0))
        XCTAssertTrue(d.deveAlertar(.leve, agoraMs: 0))
        XCTAssertTrue(d.deveAlertar(.forte, agoraMs: 300))    // piorou: fura o intervalo
        XCTAssertFalse(d.deveAlertar(.leve, agoraMs: 600))    // melhorou: espera
        XCTAssertEqual(d.ultimoNivel, .forte)
        XCTAssertTrue(d.deveAlertar(.leve, agoraMs: 1_300))
        XCTAssertFalse(d.deveAlertar(.leve, agoraMs: 60_000)) // Leve não repete

        d = DecisorAlerta()
        XCTAssertTrue(d.deveAlertar(.media, agoraMs: 0))
        XCTAssertFalse(d.deveAlertar(.media, agoraMs: 2_900))
        XCTAssertTrue(d.deveAlertar(.media, agoraMs: 3_000))  // repete a cada 3 s
        XCTAssertFalse(d.deveAlertar(.nenhuma, agoraMs: 3_100))
        XCTAssertTrue(d.deveAlertar(.forte, agoraMs: 3_200))
        d.reiniciar()
        XCTAssertTrue(d.deveAlertar(.forte, agoraMs: 3_300))
    }
}
