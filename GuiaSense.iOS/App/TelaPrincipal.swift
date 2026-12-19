import SwiftUI

struct TelaPrincipal: View {
    @EnvironmentObject private var m: Monitor
    @Environment(\.dynamicTypeSize) private var tamanhoLetra

    private var aoVivo: Bool { m.situacao == .online }

    var body: some View {
        NavigationStack {
            Form {
                secaoConexao
                secaoSensor
                secaoAlcance
                Section {
                    Text("Deixe o app aberto em segundo plano. Se você o fechar arrastando para cima, os alertas param.")
                    Text("O app é um apoio e não substitui a bengala nem o cão-guia.")
                } header: { titulo("Importante") }
            }
            .navigationTitle("Guia Sense")
        }
    }

    private var secaoConexao: some View {
        Section {
            Text(m.textoStatus)
                .foregroundColor(m.situacao == .sensorComFalha ? .red : .primary)
                .accessibilityIdentifier("status")
            Button(m.alertasLigados ? "Parar alertas" : "Iniciar alertas") { m.alternarAlertas() }
                .font(.headline)
                .accessibilityIdentifier("alertas")
            if let mensagem = m.mensagem {
                Text(mensagem).font(.callout).accessibilityIdentifier("mensagem")
            }
        } header: { titulo("Conexão") }
    }

    private var secaoSensor: some View {
        Section {
            linha("Distância", texto: textoDistancia, fala: falaDistancia, id: "distancia")
            linha("Alerta", texto: aoVivo ? "\(m.nivel.nome) \(m.nivel.simbolo)" : "---",
                  fala: aoVivo ? m.nivel.nome : "sem leitura", id: "nivel")
            ProgressView(value: aoVivo ? AlertaVibracao.intensidade(m.distancia, alcance: m.alcance) : 0)
                .tint(.orange)
                .accessibilityHidden(true)
        } header: { titulo("Sensor") }
    }

    private var secaoAlcance: some View {
        Section {
            // Com letra grande, um embaixo do outro: lado a lado o texto era cortado.
            if tamanhoLetra.isAccessibilitySize {
                modo("Perto", 1.0)
                modo("Médio", 1.5)
            } else {
                HStack {
                    modo("Perto", 1.0)
                    modo("Médio", 1.5)
                }
            }
            Text(AlertaVibracao.metros(m.alcance))
                .font(.title3.bold())
                .frame(maxWidth: .infinity)
                .accessibilityHidden(true)  // o controle abaixo já fala o valor
            Slider(value: Binding(get: { m.alcance }, set: { m.ajustarAlcance($0) }),
                   in: AlertaVibracao.alcanceMin...AlertaVibracao.alcanceMax, step: 0.05)
                .accessibilityLabel("Alcance máximo de detecção")
                .accessibilityValue(AlertaVibracao.metrosFalado(m.alcance))
                .accessibilityIdentifier("alcance")
        } header: { titulo("Alcance") } footer: {
            Text("Salva sozinho no óculos e funciona sem internet.")
        }
    }

    private func titulo(_ t: String) -> some View { Text(t).accessibilityAddTraits(.isHeader) }

    private func linha(_ nome: String, texto: String, fala: String, id: String) -> some View {
        HStack {
            Text(nome)
            Spacer()
            Text(texto).bold()
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(nome)
        .accessibilityValue(fala)
        .accessibilityIdentifier(id)
    }

    private func modo(_ nome: String, _ valor: Double) -> some View {
        let marcado = abs(m.alcance - valor) < 0.001
        return Button { m.ajustarAlcance(valor) } label: {
            Label("\(nome) (\(AlertaVibracao.metros(valor)))",
                  systemImage: marcado ? "checkmark.circle.fill" : "circle")
                .frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.borderless)
        .accessibilityLabel("Modo \(nome), \(AlertaVibracao.metrosFalado(valor))")
        .accessibilityAddTraits(marcado ? .isSelected : [])
    }

    private var textoDistancia: String {
        switch m.situacao {
        case .online: return m.distancia.map(AlertaVibracao.metros) ?? "Livre"
        case .sensorComFalha: return "Sensor com falha"
        default: return "---"
        }
    }

    private var falaDistancia: String {
        switch m.situacao {
        case .online: return m.distancia.map(AlertaVibracao.metrosFalado) ?? "Livre, sem obstáculo"
        case .sensorComFalha: return "Sensor com falha"
        default: return "sem leitura"
        }
    }
}
