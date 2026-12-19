package com.guiasense.dehjp

import java.util.UUID

/**
 * Pacote Bluetooth (BLE) que o óculos transmite direto para o celular — o caminho
 * que funciona SEM internet. Espelho de montarPacoteBle() em firmware/GuiaSense/alerta.h
 * (os mesmos vetores de teste estão em ProtocoloBleTest e em test_main.cpp).
 *
 *   byte 0      versão (1)
 *   byte 1      nível (0 Nenhuma, 1 Leve, 2 Média, 3 Forte)
 *   byte 2      bit 0 = sensor ok | bit 1 = óculos conectado ao Firebase
 *   byte 3      reservado
 *   bytes 4..5  distância em mm, int16 little-endian (-1 = sem obstáculo)
 *   bytes 6..7  alcance máximo em mm, uint16 little-endian
 */
object ProtocoloBle {
    val SERVICO: UUID = UUID.fromString("6e8f0001-5a1d-4b2c-9f3e-6d7a0c1b2e40")
    val ESTADO: UUID = UUID.fromString("6e8f0002-5a1d-4b2c-9f3e-6d7a0c1b2e40")
    /** Ajuste do alcance (celular → óculos): versão (1) + alcance em mm, uint16 little-endian. */
    val ALCANCE: UUID = UUID.fromString("6e8f0003-5a1d-4b2c-9f3e-6d7a0c1b2e40")
    /** Descritor padrão do BLE para ligar as notificações (CCCD). */
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val VERSAO = 1
    const val TAMANHO = 8

    data class Pacote(
        val nivel: AlertaVibracao.Nivel,
        /** Metros; null = sem obstáculo. */
        val distanciaM: Double?,
        val sensorOk: Boolean,
        val oculosOnlineNoFirebase: Boolean,
        val alcanceM: Double,
    )

    /** Pacote de ajuste do alcance (sempre dentro da faixa que o óculos aceita). */
    fun codificarAlcance(alcanceM: Double): ByteArray {
        val mm = Math.round(AlertaVibracao.limitarAlcance(alcanceM) * 1000.0).toInt()
        return byteArrayOf(VERSAO.toByte(), (mm and 0xFF).toByte(), (mm shr 8).toByte())
    }

    /** Decodifica o pacote; null se o formato não for reconhecido (nunca inventa um alerta). */
    fun decodificar(b: ByteArray?): Pacote? {
        if (b == null || b.size < TAMANHO || (b[0].toInt() and 0xFF) != VERSAO) return null
        val nivel = when (b[1].toInt() and 0xFF) {
            0 -> AlertaVibracao.Nivel.NENHUMA
            1 -> AlertaVibracao.Nivel.LEVE
            2 -> AlertaVibracao.Nivel.MEDIA
            3 -> AlertaVibracao.Nivel.FORTE
            else -> return null
        }
        val flags = b[2].toInt() and 0xFF
        val distMm = ((b[5].toInt() shl 8) or (b[4].toInt() and 0xFF)).toShort().toInt()
        val alcanceMm = ((b[7].toInt() and 0xFF) shl 8) or (b[6].toInt() and 0xFF)
        return Pacote(
            nivel = nivel,
            distanciaM = if (distMm < 0) null else distMm / 1000.0,
            sensorOk = flags and 0x01 != 0,
            oculosOnlineNoFirebase = flags and 0x02 != 0,
            alcanceM = alcanceMm / 1000.0,
        )
    }
}
