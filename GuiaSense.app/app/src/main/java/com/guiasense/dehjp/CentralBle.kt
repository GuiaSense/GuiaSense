package com.guiasense.dehjp

import android.content.Context

/**
 * Uma única conexão Bluetooth com o óculos, dividida entre a tela e o serviço de alertas.
 * (O óculos aceita o celular uma vez só: duas conexões do mesmo app disputariam o sinal.)
 * Liga com o primeiro ouvinte e desliga com o último. Use só na thread principal.
 */
object CentralBle {
    interface Ouvinte {
        fun aoReceber(pacote: ProtocoloBle.Pacote)
        fun aoMudarConexao(conectado: Boolean)
    }

    private val ouvintes = LinkedHashSet<Ouvinte>()
    private var ble: OculosBle? = null

    val conectado: Boolean get() = ble?.conectado == true

    fun entrar(context: Context, ouvinte: Ouvinte) {
        ouvintes.add(ouvinte)
        if (ble != null || !AppConfig.bluetoothHabilitado) return
        ble = OculosBle(
            context.applicationContext,
            aoReceber = { p -> ouvintes.toList().forEach { it.aoReceber(p) } },
            aoMudarConexao = { c -> ouvintes.toList().forEach { it.aoMudarConexao(c) } },
        ).also { it.iniciar() }
    }

    fun sair(ouvinte: Ouvinte) {
        ouvintes.remove(ouvinte)
        if (ouvintes.isNotEmpty()) return
        ble?.parar()
        ble = null
    }

    /** Grava o alcance direto no óculos, sem internet. [aoTerminar] recebe true se ele confirmou. */
    fun enviarAlcance(alcanceM: Double, aoTerminar: (Boolean) -> Unit) {
        val b = ble
        if (b == null) aoTerminar(false) else b.enviarAlcance(alcanceM, aoTerminar)
    }
}
