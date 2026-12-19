import CoreBluetooth
import Foundation

/// Conexão Bluetooth com o óculos. Tudo roda na fila principal. Com o modo em segundo plano
/// "bluetooth-central", o iOS acorda o app a cada pacote, mesmo com a tela apagada.
final class OculosBle: NSObject, CBCentralManagerDelegate, CBPeripheralDelegate {
    enum Radio { case ligando, pronto, desligado, semPermissao, indisponivel }

    var aoReceber: ((ProtocoloBle.Pacote) -> Void)?
    var aoMudar: (() -> Void)?
    private(set) var radio = Radio.ligando
    private(set) var conectado = false

    private var central: CBCentralManager?
    private var oculos: CBPeripheral?
    private var chAlcance: CBCharacteristic?
    private var ativo = false
    private var aoEscrever: ((Bool) -> Void)?

    private let servico = CBUUID(string: ProtocoloBle.servico)
    private let estado = CBUUID(string: ProtocoloBle.estado)
    private let alcance = CBUUID(string: ProtocoloBle.alcance)

    func iniciar() {
        ativo = true
        if central == nil {
            // O identificador deixa o iOS reabrir o app se ele for encerrado por falta de memória.
            central = CBCentralManager(delegate: self, queue: .main,
                                       options: [CBCentralManagerOptionRestoreIdentifierKey: "guiasense.oculos"])
        } else if !conectado {
            procurar()
        }
    }

    func parar() {
        ativo = false
        if let central, central.state == .poweredOn {
            central.stopScan()
            if let oculos { central.cancelPeripheralConnection(oculos) }
        }
        soltar()
    }

    func enviarAlcance(_ m: Double, aoTerminar: @escaping (Bool) -> Void) {
        guard conectado, let oculos, let chAlcance, aoEscrever == nil else {
            aoTerminar(false)
            return
        }
        aoEscrever = aoTerminar
        oculos.writeValue(ProtocoloBle.codificarAlcance(m), for: chAlcance, type: .withResponse)
    }

    private func procurar() {
        guard ativo, let central, central.state == .poweredOn else { return }
        if let oculos {
            // Um pedido de conexão não expira: o iOS reconecta assim que o óculos voltar.
            if oculos.state == .connected { oculos.discoverServices([servico]) } else { central.connect(oculos) }
        } else {
            central.scanForPeripherals(withServices: [servico])
        }
    }

    private func caiu() {
        conectado = false
        chAlcance = nil
        let retorno = aoEscrever
        aoEscrever = nil
        retorno?(false)
        aoMudar?()
    }

    private func soltar() {
        oculos?.delegate = nil
        oculos = nil
        caiu()
    }

    // MARK: Central

    func centralManagerDidUpdateState(_ c: CBCentralManager) {
        switch c.state {
        case .poweredOn: radio = .pronto
        case .poweredOff: radio = .desligado
        case .unauthorized: radio = .semPermissao
        case .unsupported: radio = .indisponivel
        default: radio = .ligando
        }
        if c.state == .poweredOn {
            procurar()
            aoMudar?()
        } else {
            soltar()  // conexões antigas deixam de valer: procura de novo quando o Bluetooth voltar
        }
    }

    func centralManager(_ c: CBCentralManager, willRestoreState d: [String: Any]) {
        if let p = (d[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral])?.first {
            oculos = p
            p.delegate = self
        }
    }

    func centralManager(_ c: CBCentralManager, didDiscover p: CBPeripheral,
                        advertisementData: [String: Any], rssi: NSNumber) {
        guard ativo, oculos == nil else { return }
        c.stopScan()
        oculos = p
        p.delegate = self
        c.connect(p)
    }

    func centralManager(_ c: CBCentralManager, didConnect p: CBPeripheral) { p.discoverServices([servico]) }

    func centralManager(_ c: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        guard p === oculos else { return }
        soltar()
        procurar()
    }

    func centralManager(_ c: CBCentralManager, didDisconnectPeripheral p: CBPeripheral, error: Error?) {
        guard p === oculos else { return }
        caiu()
        procurar()
    }

    // MARK: Óculos

    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        guard let s = p.services?.first(where: { $0.uuid == servico }) else {
            central?.cancelPeripheralConnection(p)
            return
        }
        p.discoverCharacteristics([estado, alcance], for: s)
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor s: CBService, error: Error?) {
        for ch in s.characteristics ?? [] {
            if ch.uuid == estado { p.setNotifyValue(true, for: ch) }
            if ch.uuid == alcance { chAlcance = ch }
        }
    }

    func peripheral(_ p: CBPeripheral, didUpdateNotificationStateFor ch: CBCharacteristic, error: Error?) {
        if error != nil {
            central?.cancelPeripheralConnection(p)
            return
        }
        conectado = ch.isNotifying
        aoMudar?()
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor ch: CBCharacteristic, error: Error?) {
        guard error == nil, ch.uuid == estado, let v = ch.value,
              let pacote = ProtocoloBle.decodificar(v) else { return }
        aoReceber?(pacote)
    }

    func peripheral(_ p: CBPeripheral, didWriteValueFor ch: CBCharacteristic, error: Error?) {
        let retorno = aoEscrever
        aoEscrever = nil
        retorno?(error == nil)
    }
}
