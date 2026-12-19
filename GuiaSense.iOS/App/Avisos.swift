import AudioToolbox
import UserNotifications

/// Notificações do app: são elas que fazem o relógio (que repete as do iPhone) vibrar.
final class Avisos: NSObject, UNUserNotificationCenterDelegate {
    private let centro = UNUserNotificationCenter.current()
    private var contador = 0
    private var ultimoObstaculo: String?
    private static let idParado = "alertas-parados", idSensor = "sensor-falha"

    override init() {
        super.init()
        centro.delegate = self
    }

    func pedirPermissao(_ retorno: @escaping (Bool) -> Void) {
        centro.requestAuthorization(options: [.alert, .sound]) { ok, _ in
            DispatchQueue.main.async { retorno(ok) }
        }
    }

    func obstaculo(_ nivel: Nivel, distancia: Double?, appAberto: Bool) {
        limparObstaculo()
        // Um identificador novo por alerta: ao só atualizar uma notificação, o relógio pode não vibrar.
        contador += 1
        let id = "obstaculo-\(contador)"
        ultimoObstaculo = id
        enviar(id, "Obstáculo: \(nivel.nome)",
               distancia.map { "Distância: \(AlertaVibracao.metrosFalado($0))" } ?? "")
        // O iOS só deixa o app escolher a vibração com ele aberto: 1, 2 ou 3 toques.
        if appAberto { vibrar(nivel.rawValue) }
    }

    func limparObstaculo() {
        guard let id = ultimoObstaculo else { return }
        centro.removeDeliveredNotifications(withIdentifiers: [id])
        ultimoObstaculo = nil
    }

    func sensorComFalha() {
        enviar(Self.idSensor, "Falha no sensor do óculos",
               "O sensor não responde. \"Sem obstáculo\" NÃO é confiável: tenha cuidado.")
    }

    func limparFalhaDoSensor() { centro.removeDeliveredNotifications(withIdentifiers: [Self.idSensor]) }

    /// Aviso agendado para daqui a 8 s e adiado enquanto chegam pacotes do óculos. Se eles
    /// pararem (óculos desligado, app fechado pela pessoa ou pelo iOS), o próprio iPhone o entrega.
    func adiarAvisoDeParada() {
        centro.removeDeliveredNotifications(withIdentifiers: [Self.idParado])
        enviar(Self.idParado, "Alertas parados",
               "O iPhone não recebe mais dados do óculos. Você NÃO está sendo avisado de obstáculos. Abra o Guia Sense.",
               daquiA: 8)
    }

    func cancelarAvisoDeParada() {
        centro.removePendingNotificationRequests(withIdentifiers: [Self.idParado])
        centro.removeDeliveredNotifications(withIdentifiers: [Self.idParado])
    }

    private func enviar(_ id: String, _ titulo: String, _ texto: String, daquiA: TimeInterval? = nil) {
        let c = UNMutableNotificationContent()
        c.title = titulo
        c.body = texto
        c.sound = .default
        let quando = daquiA.map { UNTimeIntervalNotificationTrigger(timeInterval: $0, repeats: false) }
        centro.add(UNNotificationRequest(identifier: id, content: c, trigger: quando))
    }

    private func vibrar(_ vezes: Int) {
        for i in 0..<vezes {
            DispatchQueue.main.asyncAfter(deadline: .now() + Double(i) * 0.55) {
                AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
            }
        }
    }

    // Com o app aberto, o obstáculo já vibra pelo app; os outros avisos tocam normalmente.
    func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification,
                                withCompletionHandler pronto: @escaping (UNNotificationPresentationOptions) -> Void) {
        pronto(n.request.identifier.hasPrefix("obstaculo-") ? [.banner, .list] : [.banner, .list, .sound])
    }
}
