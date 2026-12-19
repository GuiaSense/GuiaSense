import SwiftUI
import UIKit

/// Estado do app: recebe o óculos por Bluetooth, atualiza a tela e gera os alertas.
/// Tudo roda na fila principal.
final class Monitor: ObservableObject {
    @Published private(set) var situacao = SituacaoOculos.aguardando
    @Published private(set) var nivel = Nivel.nenhuma
    @Published private(set) var distancia: Double?
    @Published private(set) var alcance = AlertaVibracao.alcancePadrao
    @Published private(set) var alertasLigados = UserDefaults.standard.bool(forKey: "alertas")
    @Published private(set) var mensagem: String?
    @Published private(set) var radio = OculosBle.Radio.ligando

    /// Nos testes de tela: sem Bluetooth e com um estado de exemplo.
    let modoTeste = ProcessInfo.processInfo.arguments.contains("-teste")

    private let ble = OculosBle()
    private let avisos = Avisos()
    private var decisor = DecisorAlerta()
    private var ultimoMs: Int64?
    private var sensorOk = true
    private var appAberto = false
    private var editando = false
    private var salvar: DispatchWorkItem?
    private var esconder: DispatchWorkItem?
    private var relogio: Timer?
    private var paradaAdiadaMs: Int64 = 0
    private var avisoSensorMs: Int64 = 0

    private var agoraMs: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    init() {
        ble.aoReceber = { [weak self] in self?.receber($0) }
        ble.aoMudar = { [weak self] in self?.reavaliar() }
        if modoTeste {
            mostrarExemplo(UserDefaults.standard.string(forKey: "estado") ?? "media")
        } else if alertasLigados {
            ble.iniciar()  // inclusive quando o iOS reabre o app em segundo plano
        }
    }

    /// Estados de exemplo dos testes de tela: "-teste -estado forte".
    private func mostrarExemplo(_ estado: String) {
        let exemplos: [String: (Nivel, Double?)] = ["leve": (.leve, 0.85), "media": (.media, 0.65), "forte": (.forte, 0.25)]
        let (nivel, distancia) = exemplos[estado] ?? (.nenhuma, nil)
        receber(ProtocoloBle.Pacote(nivel: nivel, distancia: distancia, sensorOk: estado != "falha", alcance: 1.0))
        if estado == "offline" {
            ultimoMs = agoraMs - 60_000
            reavaliar()
        }
    }

    // MARK: Ciclo do app

    func abriu() {
        appAberto = true
        guard !modoTeste else { return }
        ble.iniciar()
        relogio?.invalidate()
        relogio = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.reavaliar() }
    }

    func foiParaSegundoPlano() {
        appAberto = false
        relogio?.invalidate()
        if !alertasLigados && !modoTeste { ble.parar() }  // sem alertas, não gasta bateria
    }

    // MARK: Alertas

    func alternarAlertas() {
        if alertasLigados {
            definirAlertas(false)
            avisos.cancelarAvisoDeParada()
            avisos.limparObstaculo()
            mostrar("Alertas desligados.")
            return
        }
        avisos.pedirPermissao { [weak self] ok in
            guard let self else { return }
            guard ok else {
                self.mostrar("Sem permissão de notificação o relógio não vibra. Libere em Ajustes > Notificações > Guia Sense.")
                return
            }
            self.decisor.reiniciar()
            self.definirAlertas(true)
            self.mostrar("Alertas ligados. Não feche o app arrastando para cima: os alertas param.")
        }
    }

    private func definirAlertas(_ v: Bool) {
        alertasLigados = v
        UserDefaults.standard.set(v, forKey: "alertas")
    }

    private func receber(_ p: ProtocoloBle.Pacote) {
        ultimoMs = agoraMs
        nivel = p.nivel
        distancia = p.distancia
        sensorOk = p.sensorOk
        if !editando { alcance = AlertaVibracao.limitarAlcance(p.alcance) }  // a tela segue o óculos
        reavaliar()
        if alertasLigados && !modoTeste { alertar() }
    }

    private func alertar() {
        let agora = agoraMs
        if abs(agora - paradaAdiadaMs) >= 2_000 {
            paradaAdiadaMs = agora
            avisos.adiarAvisoDeParada()
        }
        guard sensorOk else {
            decisor.reiniciar()
            avisos.limparObstaculo()
            if abs(agora - avisoSensorMs) >= 10_000 {
                avisoSensorMs = agora
                avisos.sensorComFalha()
            }
            return
        }
        if avisoSensorMs != 0 {
            avisoSensorMs = 0
            avisos.limparFalhaDoSensor()
        }
        let tinhaAlerta = decisor.ultimoNivel != .nenhuma
        if decisor.deveAlertar(nivel, agoraMs: agora) {
            avisos.obstaculo(nivel, distancia: distancia, appAberto: appAberto)
        } else if nivel == .nenhuma && tinhaAlerta {
            avisos.limparObstaculo()
        }
    }

    private func reavaliar() {
        let antes = textoStatus
        if radio != ble.radio { radio = ble.radio }
        let nova = AlertaVibracao.situacao(ultimoMs: ultimoMs, sensorOk: sensorOk, agoraMs: agoraMs)
        if nova != situacao {
            situacao = nova
            if nova == .offline {
                decisor.reiniciar()
                avisos.limparObstaculo()
            }
        }
        if appAberto && textoStatus != antes {
            UIAccessibility.post(notification: .announcement, argument: textoStatus)
        }
    }

    // MARK: Alcance

    /// Salva sozinho quando a pessoa para de ajustar (serve ao dedo e ao VoiceOver).
    func ajustarAlcance(_ v: Double) {
        editando = true
        alcance = AlertaVibracao.limitarAlcance((v * 20).rounded() / 20)  // passos de 5 cm
        salvar?.cancel()
        let tarefa = DispatchWorkItem { [weak self] in self?.salvarAlcance() }
        salvar = tarefa
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8, execute: tarefa)
    }

    private func salvarAlcance() {
        let valor = alcance
        if modoTeste {
            editando = false
            mostrar("Alcance de \(AlertaVibracao.metros(valor)) salvo (teste).")
            return
        }
        ble.enviarAlcance(valor) { [weak self] ok in
            self?.editando = false
            self?.mostrar(ok ? "Alcance de \(AlertaVibracao.metros(valor)) salvo no óculos."
                             : "O óculos não recebeu o novo alcance. Aproxime o iPhone e tente de novo.")
        }
    }

    // MARK: Textos

    var textoStatus: String {
        switch radio {
        case .desligado: return "Bluetooth desligado. Ligue o Bluetooth do iPhone."
        case .semPermissao: return "Sem permissão de Bluetooth. Libere em Ajustes > Guia Sense."
        case .indisponivel: return "Este aparelho não tem Bluetooth compatível."
        case .ligando, .pronto: break
        }
        switch situacao {
        case .aguardando: return "Procurando o óculos…"
        case .online: return "Óculos conectado por Bluetooth"
        case .offline: return "Óculos offline"
        case .sensorComFalha: return "Óculos conectado, mas o sensor está com falha"
        }
    }

    private func mostrar(_ texto: String) {
        mensagem = texto
        UIAccessibility.post(notification: .announcement, argument: texto)
        esconder?.cancel()
        let tarefa = DispatchWorkItem { [weak self] in self?.mensagem = nil }
        esconder = tarefa
        DispatchQueue.main.asyncAfter(deadline: .now() + 6, execute: tarefa)
    }
}
