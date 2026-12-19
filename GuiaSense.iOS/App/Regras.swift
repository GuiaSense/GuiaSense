import Foundation

/// Regras de alerta (lógica pura). Espelho de firmware/GuiaSense/alerta.h, alerta.js e
/// AlertaVibracao.kt: altere os quatro juntos. Compara MILÍMETROS INTEIROS, como o sensor mede.
enum Nivel: Int, Comparable {
    case nenhuma = 0, leve, media, forte

    var nome: String { ["Nenhuma", "Leve", "Média", "Forte"][rawValue] }
    var simbolo: String { ["⚪", "🟡", "🟠", "🔴"][rawValue] }
    static func < (a: Nivel, b: Nivel) -> Bool { a.rawValue < b.rawValue }
}

enum SituacaoOculos {
    case aguardando, online, offline, sensorComFalha
}

enum AlertaVibracao {
    static let alcanceMin = 0.50, alcanceMax = 2.00, alcancePadrao = 1.00
    static let limiteOfflineMs: Int64 = 5_000

    static func classificarMm(_ distancia: Int, alcance: Int) -> Nivel {
        if distancia < 0 || alcance <= 0 { return .nenhuma }
        if distancia * 100 < alcance * 40 { return .forte }
        if distancia * 100 < alcance * 70 { return .media }
        return distancia < alcance ? .leve : .nenhuma
    }

    static func limitarAlcance(_ m: Double) -> Double {
        guard m.isFinite, m > 0 else { return alcancePadrao }
        return min(max(m, alcanceMin), alcanceMax)
    }

    static func situacao(ultimoMs: Int64?, sensorOk: Bool, agoraMs: Int64) -> SituacaoOculos {
        guard let ultimoMs else { return .aguardando }
        if agoraMs - ultimoMs > limiteOfflineMs { return .offline }
        return sensorOk ? .online : .sensorComFalha
    }

    /// 0...1: quanto mais perto o obstáculo, mais cheia a barra.
    static func intensidade(_ distancia: Double?, alcance: Double) -> Double {
        guard let distancia, alcance > 0 else { return 0 }
        return min(max(1 - distancia / alcance, 0), 1)
    }

    static func numero(_ v: Double) -> String {
        String(format: "%.2f", locale: Locale(identifier: "pt_BR"), v)
    }
    static func metros(_ v: Double) -> String { numero(v) + " m" }
    /// Versão para o VoiceOver e para as notificações lidas em voz alta.
    static func metrosFalado(_ v: Double) -> String { numero(v) + " metros" }
}

/// Decide QUANDO alertar (espelho de DecisorAlerta.kt): repete Média/Forte a cada 3 s, nunca
/// duas vezes em menos de 0,8 s, exceto quando o nível piorou.
struct DecisorAlerta {
    private(set) var ultimoNivel = Nivel.nenhuma
    private var ultimoAlertaMs = Int64.min / 2

    mutating func deveAlertar(_ nivel: Nivel, agoraMs: Int64) -> Bool {
        if nivel == .nenhuma {
            ultimoNivel = .nenhuma
            return false
        }
        let passou = agoraMs - ultimoAlertaMs
        let mudou = nivel != ultimoNivel
        let repetir = nivel >= .media && passou >= 3_000
        guard mudou || repetir, nivel > ultimoNivel || passou >= 800 else { return false }
        ultimoAlertaMs = agoraMs
        ultimoNivel = nivel
        return true
    }

    mutating func reiniciar() { ultimoNivel = .nenhuma }
}

/// Pacotes Bluetooth. Espelho de alerta.h e ProtocoloBle.kt (mesmos vetores de teste).
enum ProtocoloBle {
    static let servico = "6E8F0001-5A1D-4B2C-9F3E-6D7A0C1B2E40"
    static let estado = "6E8F0002-5A1D-4B2C-9F3E-6D7A0C1B2E40"
    static let alcance = "6E8F0003-5A1D-4B2C-9F3E-6D7A0C1B2E40"

    struct Pacote: Equatable {
        var nivel: Nivel
        var distancia: Double?   // metros; nil = sem obstáculo
        var sensorOk: Bool
        var alcance: Double
    }

    /// nil se o formato não for reconhecido: nunca inventa um alerta.
    static func decodificar(_ dados: Data) -> Pacote? {
        let b = [UInt8](dados)
        guard b.count >= 8, b[0] == 1, let nivel = Nivel(rawValue: Int(b[1])) else { return nil }
        let mm = Int16(bitPattern: UInt16(b[4]) | (UInt16(b[5]) << 8))
        let alcanceMm = UInt16(b[6]) | (UInt16(b[7]) << 8)
        return Pacote(nivel: nivel, distancia: mm < 0 ? nil : Double(mm) / 1000,
                      sensorOk: b[2] & 1 != 0, alcance: Double(alcanceMm) / 1000)
    }

    static func codificarAlcance(_ m: Double) -> Data {
        let mm = UInt16((AlertaVibracao.limitarAlcance(m) * 1000).rounded())
        return Data([1, UInt8(mm & 0xFF), UInt8(mm >> 8)])
    }
}
