package com.guiasense.dehjp

import com.guiasense.dehjp.AlertaVibracao.Nivel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quando o app vibra (regras do MonitorService, sem Android). */
class DecisorAlertaTest {

    private fun decisor() = DecisorAlerta()

    @Test fun primeiroAlertaSaiNaHora() {
        val d = decisor()
        assertTrue(d.deveAlertar(Nivel.LEVE, 0))
        assertEquals(Nivel.LEVE, d.ultimoNivel)
    }

    @Test fun semObstaculoNuncaAlerta() {
        val d = decisor()
        assertFalse(d.deveAlertar(Nivel.NENHUMA, 0))
        assertFalse(d.deveAlertar(Nivel.NENHUMA, 10_000))
    }

    @Test fun forteLogoDepoisDeLeveNaoFicaMudo() {
        // Falha dos testadores: Leve em t=0 e Forte 300 ms depois ficava em silêncio e
        // ainda era marcado como "já avisado" (o Forte só vibrava ~3 s depois).
        val d = decisor()
        assertTrue(d.deveAlertar(Nivel.LEVE, 0))
        assertTrue(d.deveAlertar(Nivel.FORTE, 300))
        assertEquals(Nivel.FORTE, d.ultimoNivel)
    }

    @Test fun melhoraDentroDoIntervaloEsperaEDepoisAvisa() {
        val d = decisor()
        assertTrue(d.deveAlertar(Nivel.FORTE, 0))
        // Forte -> Leve 300 ms depois: nível mais brando não fura o intervalo mínimo...
        assertFalse(d.deveAlertar(Nivel.LEVE, 300))
        // ...e, como NÃO foi emitido, não pode ser dado como "já avisado":
        assertEquals(Nivel.FORTE, d.ultimoNivel)
        // na próxima leitura (1 s depois) o Leve sai
        assertTrue(d.deveAlertar(Nivel.LEVE, 1_000))
        assertEquals(Nivel.LEVE, d.ultimoNivel)
    }

    @Test fun mesmoNivelNaoRepeteDentroDosTresSegundos() {
        val d = decisor()
        assertTrue(d.deveAlertar(Nivel.FORTE, 0))
        assertFalse(d.deveAlertar(Nivel.FORTE, 1_000))
        assertFalse(d.deveAlertar(Nivel.FORTE, 2_900))
        assertTrue(d.deveAlertar(Nivel.FORTE, 3_000))
    }

    @Test fun leveNaoRepete() {
        val d = decisor()
        assertTrue(d.deveAlertar(Nivel.LEVE, 0))
        assertFalse(d.deveAlertar(Nivel.LEVE, 5_000))
        assertFalse(d.deveAlertar(Nivel.LEVE, 60_000))
    }

    @Test fun mediaRepeteACadaTresSegundos() {
        val d = decisor()
        assertTrue(d.deveAlertar(Nivel.MEDIA, 0))
        assertFalse(d.deveAlertar(Nivel.MEDIA, 2_000))
        assertTrue(d.deveAlertar(Nivel.MEDIA, 3_000))
    }

    @Test fun voltarDeNenhumaAvisaDeNovo() {
        val d = decisor()
        assertTrue(d.deveAlertar(Nivel.FORTE, 0))
        assertFalse(d.deveAlertar(Nivel.NENHUMA, 200))
        // Forte de novo logo depois de passar por "Nenhuma": é um nível mais grave que Nenhuma
        assertTrue(d.deveAlertar(Nivel.FORTE, 300))
    }

    @Test fun reiniciarLiberaOProximoAlerta() {
        val d = decisor()
        assertTrue(d.deveAlertar(Nivel.FORTE, 0))
        d.reiniciar()
        assertEquals(Nivel.NENHUMA, d.ultimoNivel)
        assertTrue(d.deveAlertar(Nivel.FORTE, 100))
    }
}
