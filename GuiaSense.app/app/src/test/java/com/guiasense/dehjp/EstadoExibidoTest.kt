package com.guiasense.dehjp

import com.guiasense.dehjp.AlertaVibracao.Nivel
import com.guiasense.dehjp.AlertaVibracao.SituacaoOculos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** De onde a tela tira os dados: Bluetooth (sem internet) ou banco. */
class EstadoExibidoTest {
    private val agora = 1_000_000L
    private val servidor = agora + 60_000  // relógio do celular 1 min atrasado
    private fun estado(quando: Long, d: Double = 0.5, ok: Boolean = true) = EstadoOculos(d, Nivel.MEDIA, quando, ok)

    @Test fun semInternet_mostraOBluetooth() {
        val r = EstadoOculos.escolher(estado(agora), null, agora, servidor)
        assertEquals(SituacaoOculos.ONLINE, r.situacao)
        assertTrue(r.porBluetooth)
    }

    @Test fun bluetoothRecenteVenceOBanco_mesmoComRelogioDoCelularErrado() {
        val r = EstadoOculos.escolher(estado(agora, 0.3), estado(servidor, 0.9), agora, servidor)
        assertEquals(0.3, r.estado!!.distanciaM!!, 1e-9)
        assertTrue(r.porBluetooth)
    }

    @Test fun bluetoothCaiu_voltaParaOBanco() {
        val r = EstadoOculos.escolher(estado(agora - 6_000, 0.3), estado(servidor, 0.9), agora, servidor)
        assertEquals(0.9, r.estado!!.distanciaM!!, 1e-9)
        assertEquals(SituacaoOculos.ONLINE, r.situacao)
        assertFalse(r.porBluetooth)
    }

    @Test fun tudoParado_ficaOffline() {
        assertEquals(SituacaoOculos.OFFLINE, EstadoOculos.escolher(estado(agora - 6_000), null, agora, servidor).situacao)
        assertEquals(SituacaoOculos.OFFLINE,
            EstadoOculos.escolher(estado(agora - 6_000), estado(servidor - 6_000), agora, servidor).situacao)
    }

    @Test fun sensorComFalhaNoBluetooth_naoEEscondidoPeloBanco() {
        val r = EstadoOculos.escolher(estado(agora, ok = false), estado(servidor), agora, servidor)
        assertEquals(SituacaoOculos.SENSOR_COM_FALHA, r.situacao)
    }

    @Test fun semNenhumDado_aguarda() {
        val r = EstadoOculos.escolher(null, null, agora, servidor)
        assertNull(r.estado)
        assertEquals(SituacaoOculos.AGUARDANDO, r.situacao)
    }
}
