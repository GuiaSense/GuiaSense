import SwiftUI

@main
struct GuiaSenseApp: App {
    @StateObject private var monitor = Monitor()
    @Environment(\.scenePhase) private var fase

    var body: some Scene {
        WindowGroup {
            TelaPrincipal().environmentObject(monitor)
        }
        .onChange(of: fase) { nova in
            if nova == .active { monitor.abriu() }
            if nova == .background { monitor.foiParaSegundoPlano() }
        }
    }
}
