package com.guiasense.dehjp

import com.guiasense.dehjp.AlertaVibracao.Nivel
import com.guiasense.dehjp.AlertaVibracao.SituacaoOculos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mesmos casos de firmware/test e tests/alerta.test.js: as três camadas precisam concordar. */
class AlertaVibracaoTest {

    @Test fun faixasComAlcanceDe1m() {
        assertEquals(Nivel.FORTE, AlertaVibracao.classificar(0.00, 1.0))
        assertEquals(Nivel.FORTE, AlertaVibracao.classificar(0.39, 1.0))
        assertEquals(Nivel.MEDIA, AlertaVibracao.classificar(0.40, 1.0))
        assertEquals(Nivel.MEDIA, AlertaVibracao.classificar(0.69, 1.0))
        assertEquals(Nivel.LEVE, AlertaVibracao.classificar(0.70, 1.0))
        assertEquals(Nivel.LEVE, AlertaVibracao.classificar(0.99, 1.0))
        assertEquals(Nivel.NENHUMA, AlertaVibracao.classificar(1.00, 1.0))
    }

    @Test fun faixasEscalamComOAlcance() {
        assertEquals(Nivel.FORTE, AlertaVibracao.classificar(0.59, 1.5))
        assertEquals(Nivel.MEDIA, AlertaVibracao.classificar(1.00, 1.5))
        assertEquals(Nivel.LEVE, AlertaVibracao.classificar(1.20, 1.5))
        assertEquals(Nivel.NENHUMA, AlertaVibracao.classificar(1.60, 1.5))
    }

    @Test fun semObstaculoNaoAlerta() {
        assertEquals(Nivel.NENHUMA, AlertaVibracao.classificar(-1.0, 2.0))
        assertEquals(Nivel.NENHUMA, AlertaVibracao.classificar(null, 2.0))
        assertEquals(Nivel.NENHUMA, AlertaVibracao.classificar(Double.NaN, 2.0))
    }

    @Test fun textoDoFirmwareViraNivel() {
        assertEquals(Nivel.FORTE, Nivel.doFirebase("Forte"))
        assertEquals(Nivel.MEDIA, Nivel.doFirebase("Media"))
        assertEquals(Nivel.LEVE, Nivel.doFirebase(" leve "))
        assertEquals(Nivel.NENHUMA, Nivel.doFirebase(null))
        assertEquals(Nivel.NENHUMA, Nivel.doFirebase("???"))
    }

    @Test fun limitarAlcance() {
        assertEquals(0.5, AlertaVibracao.limitarAlcance(0.1), 1e-9)
        assertEquals(2.0, AlertaVibracao.limitarAlcance(5.0), 1e-9)
        assertEquals(1.0, AlertaVibracao.limitarAlcance(null), 1e-9)
        assertEquals(1.0, AlertaVibracao.limitarAlcance(-2.0), 1e-9)
    }

    @Test fun onlineDependeDaUltimaAtualizacao() {
        assertTrue(AlertaVibracao.estaOnline(10_000, 14_000))
        assertFalse(AlertaVibracao.estaOnline(10_000, 16_000))
        assertFalse(AlertaVibracao.estaOnline(null, 16_000))
    }

    @Test fun horarioNoFuturoNaoContaComoOnline() {
        // 1,5 s à frente: diferença de relógio tolerada; 1 hora à frente: estado forjado
        assertTrue(AlertaVibracao.estaOnline(11_500, 10_000))
        assertFalse(AlertaVibracao.estaOnline(10_000 + 3_600_000, 10_000))
    }

    @Test fun divisaEntreNiveisEDecididaEmMilimetros() {
        // Falha dos testadores: alcance 1,50 m e distância 0,60 m davam "Forte" num código
        // e "Média" no outro por causa do ponto flutuante.
        assertEquals(Nivel.MEDIA, AlertaVibracao.classificar(0.60, 1.5))
        assertEquals(Nivel.FORTE, AlertaVibracao.classificar(0.599, 1.5))
        assertEquals(Nivel.LEVE, AlertaVibracao.classificar(1.05, 1.5))
        assertEquals(Nivel.MEDIA, AlertaVibracao.classificar(1.049, 1.5))
        assertEquals(Nivel.NENHUMA, AlertaVibracao.classificar(1.50, 1.5))
        assertEquals(Nivel.LEVE, AlertaVibracao.classificar(1.499, 1.5))
    }

    @Test fun varreduraCompletaConcordaComAContaInteira() {
        for (alcanceMm in 500..2000 step 5) {
            for (mm in 0..2500) {
                val esperado = when {
                    mm * 100 < alcanceMm * 40 -> Nivel.FORTE
                    mm * 100 < alcanceMm * 70 -> Nivel.MEDIA
                    mm < alcanceMm -> Nivel.LEVE
                    else -> Nivel.NENHUMA
                }
                assertEquals("$mm mm, alcance $alcanceMm mm", esperado,
                    AlertaVibracao.classificar(mm / 1000.0, alcanceMm / 1000.0))
            }
        }
    }

    @Test fun situacaoDoOculos() {
        assertEquals(SituacaoOculos.AGUARDANDO, AlertaVibracao.situacao(null, null, 10_000))
        assertEquals(SituacaoOculos.ONLINE, AlertaVibracao.situacao(10_000, null, 12_000))
        assertEquals(SituacaoOculos.ONLINE, AlertaVibracao.situacao(10_000, true, 12_000))
        assertEquals(SituacaoOculos.SENSOR_COM_FALHA, AlertaVibracao.situacao(10_000, false, 12_000))
        assertEquals(SituacaoOculos.OFFLINE, AlertaVibracao.situacao(10_000, true, 20_000))
        // offline vale mais que sensor com falha: não há o que confiar em dado velho
        assertEquals(SituacaoOculos.OFFLINE, AlertaVibracao.situacao(10_000, false, 20_000))
        assertEquals(SituacaoOculos.OFFLINE, AlertaVibracao.situacao(10_000 + 3_600_000, true, 10_000))
    }

    @Test fun avisaPerdaDeSinalUmaVezSoDepoisDeEstarFuncionando() {
        assertTrue(AlertaVibracao.deveAvisarPerdaDeSinal(SituacaoOculos.ONLINE, SituacaoOculos.OFFLINE))
        assertTrue(AlertaVibracao.deveAvisarPerdaDeSinal(SituacaoOculos.SENSOR_COM_FALHA, SituacaoOculos.OFFLINE))
        // já estava offline: não repete a cada segundo
        assertFalse(AlertaVibracao.deveAvisarPerdaDeSinal(SituacaoOculos.OFFLINE, SituacaoOculos.OFFLINE))
        // o app abriu com o óculos desligado: o usuário já sabe
        assertFalse(AlertaVibracao.deveAvisarPerdaDeSinal(null, SituacaoOculos.OFFLINE))
        assertFalse(AlertaVibracao.deveAvisarPerdaDeSinal(SituacaoOculos.AGUARDANDO, SituacaoOculos.OFFLINE))
        assertFalse(AlertaVibracao.deveAvisarPerdaDeSinal(SituacaoOculos.ONLINE, SituacaoOculos.ONLINE))
    }

    @Test fun textosEmPortugues() {
        assertEquals("1,50 m", AlertaVibracao.metros(1.5))
        assertEquals("Livre (sem obstáculo)", AlertaVibracao.textoDistancia(-1.0))
        assertTrue(AlertaVibracao.textoFaixas(1.0).contains("menos de 0,40 m → Vibração Forte"))
        assertFalse(AlertaVibracao.textoFaixas(1.0).contains("&lt;"))
    }

    @Test fun textoFaladoPeloTalkBack() {
        assertEquals("Forte", AlertaVibracao.paraFala("Forte 🔴"))
        assertEquals("Nenhuma", AlertaVibracao.paraFala("Nenhuma ⚪"))
        assertEquals("sem leitura", AlertaVibracao.paraFala("---"))
        assertEquals("Livre (sem obstáculo)", AlertaVibracao.paraFala("Livre (sem obstáculo)"))
        assertEquals("Óculos conectado, mas o sensor está com falha",
            AlertaVibracao.paraFala("⚠️ Óculos conectado, mas o sensor está com falha"))
        assertEquals("menos de 0,40 metros: Vibração Forte", AlertaVibracao.paraFala("• menos de 0,40 m → Vibração Forte"))
    }
}
