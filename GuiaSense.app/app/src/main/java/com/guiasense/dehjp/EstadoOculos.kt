package com.guiasense.dehjp

import com.google.firebase.database.DataSnapshot

/** Configurações globais do app. */
object AppConfig {
    /**
     * false = não conecta nem grava no Firebase. Usado pelos testes de interface,
     * para que eles não alterem o alcance do óculos real no banco.
     */
    @Volatile
    var firebaseHabilitado = true

    /** false = não procura o óculos. Nos testes, um óculos real por perto mudaria a tela. */
    @Volatile
    var bluetoothHabilitado = true
}

/** O que a tela deve mostrar e de onde veio. */
data class EstadoExibido(
    val estado: EstadoOculos?,
    val situacao: AlertaVibracao.SituacaoOculos,
    val porBluetooth: Boolean,
)

/** Último estado publicado pelo óculos em `estado_dispositivo` (ver docs/ARQUITETURA.md). */
data class EstadoOculos(
    val distanciaM: Double?,
    val nivel: AlertaVibracao.Nivel,
    val atualizadoEmMs: Long?,
    /** false = o sensor do óculos parou de responder (null = firmware antigo, que não informa). */
    val sensorOk: Boolean? = null,
) {
    companion object {
        /** Estado recebido por Bluetooth: vale como "agora" no relógio do celular. */
        fun de(p: ProtocoloBle.Pacote, agoraMs: Long) =
            EstadoOculos(p.distanciaM ?: -1.0, p.nivel, agoraMs, p.sensorOk)

        /**
         * Escolhe a fonte da tela. O Bluetooth recente tem prioridade (é direto do óculos e
         * funciona sem internet); sem ele vale o banco. Cada fonte usa o seu relógio: o
         * Bluetooth, o do celular; o banco, o do servidor.
         */
        fun escolher(ble: EstadoOculos?, banco: EstadoOculos?, agoraMs: Long, agoraServidorMs: Long): EstadoExibido {
            val bleRecente = ble != null && AlertaVibracao.estaOnline(ble.atualizadoEmMs, agoraMs)
            val porBluetooth = bleRecente || (banco == null && ble != null)
            val e = if (porBluetooth) ble else banco
            val agora = if (porBluetooth) agoraMs else agoraServidorMs
            return EstadoExibido(e, AlertaVibracao.situacao(e?.atualizadoEmMs, e?.sensorOk, agora), porBluetooth)
        }

        fun de(s: DataSnapshot): EstadoOculos? {
            if (!s.exists()) return null
            return EstadoOculos(
                distanciaM = s.child("ultima_distancia").getValue(Double::class.java),
                nivel = AlertaVibracao.Nivel.doFirebase(s.child("vibracao_atual").getValue(String::class.java)),
                atualizadoEmMs = s.child("ultima_atualizacao").getValue(Long::class.java),
                sensorOk = s.child("sensor_ok").getValue(Boolean::class.java),
            )
        }
    }
}
