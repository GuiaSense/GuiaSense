package com.guiasense.dehjp

import com.guiasense.dehjp.AlertaVibracao.Nivel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mesmos vetores de test_pacote_ble (firmware/test/test_alerta/test_main.cpp). */
class ProtocoloBleTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun forteA35cm() {
        val p = ProtocoloBle.decodificar(bytes(1, 3, 0x01, 0, 0x5E, 0x01, 0xDC, 0x05))!!
        assertEquals(Nivel.FORTE, p.nivel)
        assertEquals(0.35, p.distanciaM!!, 1e-9)
        assertTrue(p.sensorOk)
        assertFalse(p.oculosOnlineNoFirebase)
        assertEquals(1.5, p.alcanceM, 1e-9)
    }

    @Test fun semObstaculoEOnline() {
        val p = ProtocoloBle.decodificar(bytes(1, 0, 0x03, 0, 0xFF, 0xFF, 0xE8, 0x03))!!
        assertEquals(Nivel.NENHUMA, p.nivel)
        assertNull(p.distanciaM)
        assertTrue(p.sensorOk)
        assertTrue(p.oculosOnlineNoFirebase)
        assertEquals(1.0, p.alcanceM, 1e-9)
    }

    @Test fun sensorComFalha() {
        val p = ProtocoloBle.decodificar(bytes(1, 0, 0x00, 0, 0xFF, 0xFF, 0xD0, 0x07))!!
        assertFalse(p.sensorOk)
        assertEquals(2.0, p.alcanceM, 1e-9)
    }

    /** Mesmos vetores de test_pacote_alcance_ble (firmware). */
    @Test fun ajusteDeAlcance() {
        assertArrayEquals(bytes(1, 0xDC, 0x05), ProtocoloBle.codificarAlcance(1.5))
        assertArrayEquals(bytes(1, 0xF4, 0x01), ProtocoloBle.codificarAlcance(0.1))  // mínimo 0,50 m
        assertArrayEquals(bytes(1, 0xD0, 0x07), ProtocoloBle.codificarAlcance(9.0))  // máximo 2,00 m
    }

    @Test fun pacoteInvalidoNaoViraAlerta() {
        assertNull(ProtocoloBle.decodificar(null))
        assertNull(ProtocoloBle.decodificar(bytes(1, 3, 1)))                      // curto
        assertNull(ProtocoloBle.decodificar(bytes(2, 3, 1, 0, 0, 0, 0, 0)))       // versão
        assertNull(ProtocoloBle.decodificar(bytes(1, 9, 1, 0, 0, 0, 0, 0)))       // nível
    }
}
