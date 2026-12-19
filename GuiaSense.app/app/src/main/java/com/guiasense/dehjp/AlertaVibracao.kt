package com.guiasense.dehjp

import java.util.Locale

/**
 * Regras de alerta do GuiaSense (lógica pura, sem Android — testada em AlertaVibracaoTest).
 * Espelho de firmware/GuiaSense/alerta.h e de alerta.js (web). Altere os três juntos.
 *
 * A classificação compara MILÍMETROS INTEIROS (como o sensor mede), não frações de metro
 * em ponto flutuante: assim firmware, site e app dão a mesma resposta até na divisa entre
 * dois níveis (ex.: alcance 1,50 m e distância 0,60 m é sempre "Média").
 */
object AlertaVibracao {

    const val PERCENTUAL_FORTE = 40
    const val PERCENTUAL_MEDIA = 70
    const val FRACAO_FORTE = PERCENTUAL_FORTE / 100.0
    const val FRACAO_MEDIA = PERCENTUAL_MEDIA / 100.0
    const val ALCANCE_MIN_M = 0.50
    const val ALCANCE_MAX_M = 2.00
    const val ALCANCE_PADRAO_M = 1.00

    /** Sem atualização do óculos por mais que isso => offline / dado velho. */
    const val LIMITE_OFFLINE_MS = 5_000L

    /**
     * Folga para diferença de relógio. Uma "última atualização" mais no futuro do que isso
     * é falsa (estado forjado): não vale como "ao vivo".
     */
    const val TOLERANCIA_FUTURO_MS = 2_000L

    // Caminhos no Realtime Database (contrato com firmware e web).
    const val PATH_ESTADO = "estado_dispositivo"
    const val PATH_CONFIG = "configuracoes/usuario_id"

    private val PT_BR: Locale = Locale.forLanguageTag("pt-BR")

    enum class Nivel(val textoFirebase: String, val rotulo: String) {
        NENHUMA("Nenhuma", "Nenhuma ⚪"),
        LEVE("Leve", "Leve 🟡"),
        MEDIA("Media", "Média 🟠"),
        FORTE("Forte", "Forte 🔴");

        companion object {
            /** Converte o texto gravado pelo firmware (ex.: "Media"). Desconhecido => NENHUMA. */
            fun doFirebase(texto: String?): Nivel =
                entries.firstOrNull { it.textoFirebase.equals(texto?.trim(), ignoreCase = true) }
                    ?: NENHUMA
        }
    }

    /** Situação do óculos do ponto de vista de quem escuta o banco. */
    enum class SituacaoOculos {
        /** Ainda não chegou nenhum dado. */
        AGUARDANDO,
        /** Enviando dados recentes e o sensor responde. */
        ONLINE,
        /** Sem dados recentes (desligado, sem bateria ou sem internet). */
        OFFLINE,
        /** Enviando dados, mas o sensor parou de responder: "livre" NÃO é confiável. */
        SENSOR_COM_FALHA,
    }

    private fun emMm(metros: Double): Long = Math.round(metros * 1000.0)

    /** Classifica em milímetros inteiros. Mesma conta do firmware (classificarMm) e do site. */
    fun classificarMm(distanciaMm: Long, alcanceMm: Long): Nivel {
        if (distanciaMm < 0 || alcanceMm <= 0) return Nivel.NENHUMA
        return when {
            distanciaMm * 100 < alcanceMm * PERCENTUAL_FORTE -> Nivel.FORTE
            distanciaMm * 100 < alcanceMm * PERCENTUAL_MEDIA -> Nivel.MEDIA
            distanciaMm < alcanceMm -> Nivel.LEVE
            else -> Nivel.NENHUMA
        }
    }

    fun classificar(distanciaM: Double?, alcanceM: Double): Nivel {
        if (distanciaM == null || distanciaM.isNaN() || distanciaM.isInfinite() || distanciaM < 0) return Nivel.NENHUMA
        if (alcanceM.isNaN() || alcanceM.isInfinite() || alcanceM <= 0) return Nivel.NENHUMA
        return classificarMm(emMm(distanciaM), emMm(alcanceM))
    }

    fun limitarAlcance(alcanceM: Double?): Double {
        if (alcanceM == null || alcanceM.isNaN() || alcanceM <= 0) return ALCANCE_PADRAO_M
        return alcanceM.coerceIn(ALCANCE_MIN_M, ALCANCE_MAX_M)
    }

    /**
     * Online se a última atualização (hora do servidor, ms) for recente. Horário no futuro
     * (além da tolerância) NÃO conta: um estado forjado com "ultima_atualizacao" adiantada
     * ficaria "ao vivo" para sempre.
     */
    fun estaOnline(ultimaAtualizacaoMs: Long?, agoraServidorMs: Long): Boolean {
        if (ultimaAtualizacaoMs == null) return false
        val idade = agoraServidorMs - ultimaAtualizacaoMs
        return idade >= -TOLERANCIA_FUTURO_MS && idade <= LIMITE_OFFLINE_MS
    }

    fun situacao(ultimaAtualizacaoMs: Long?, sensorOk: Boolean?, agoraServidorMs: Long): SituacaoOculos = when {
        ultimaAtualizacaoMs == null -> SituacaoOculos.AGUARDANDO
        !estaOnline(ultimaAtualizacaoMs, agoraServidorMs) -> SituacaoOculos.OFFLINE
        sensorOk == false -> SituacaoOculos.SENSOR_COM_FALHA
        else -> SituacaoOculos.ONLINE
    }

    /** O óculos estava funcionando e sumiu: vale avisar o usuário (uma vez) com vibração própria. */
    fun deveAvisarPerdaDeSinal(anterior: SituacaoOculos?, atual: SituacaoOculos): Boolean =
        atual == SituacaoOculos.OFFLINE &&
            (anterior == SituacaoOculos.ONLINE || anterior == SituacaoOculos.SENSOR_COM_FALHA)

    /** 0..1 — quanto mais perto o obstáculo, mais cheia a barra. */
    fun intensidade(distanciaM: Double?, alcanceM: Double): Double {
        if (distanciaM == null || distanciaM < 0 || alcanceM <= 0) return 0.0
        return (1.0 - distanciaM / alcanceM).coerceIn(0.0, 1.0)
    }

    fun metros(valor: Double): String = String.format(PT_BR, "%.2f m", valor)

    fun textoDistancia(distanciaM: Double?): String =
        if (distanciaM == null || distanciaM < 0) "Livre (sem obstáculo)" else metros(distanciaM)

    /**
     * Texto para o leitor de tela (TalkBack): sem emojis nem símbolos, "m" vira "metros" e
     * "---" vira "sem leitura".
     */
    fun paraFala(texto: String): String =
        if (texto.trim() == "---") "sem leitura"
        else texto
            .replace(Regex("(\\d) m\\b"), "$1 metros")
            .replace("→", ":")
            .replace(Regex("[\\p{So}\\p{Cs}\\uFE0F•]"), "")
            .replace(Regex("[ \\t]+"), " ")
            .replace(" :", ":")
            .lines().joinToString("\n") { it.trim() }.trim()

    fun textoFaixas(alcanceM: Double): String {
        val forte = alcanceM * FRACAO_FORTE
        val media = alcanceM * FRACAO_MEDIA
        return "📏 Alcance configurado: ${metros(alcanceM)}\n" +
            "• menos de ${metros(forte)} → Vibração Forte\n" +
            "• de ${metros(forte)} a ${metros(media)} → Vibração Média\n" +
            "• de ${metros(media)} a ${metros(alcanceM)} → Vibração Leve\n" +
            "• acima de ${metros(alcanceM)} → sem vibração"
    }
}

/**
 * Decide QUANDO vibrar (lógica pura, com o relógio passado por parâmetro para ser testável).
 *
 * - repete a cada [repetirMs] enquanto o obstáculo continuar Médio ou Forte;
 * - nunca vibra duas vezes em menos de [intervaloMinMs]... EXCETO quando o nível PIOROU:
 *   um alerta mais grave passa na frente do limite (antes, um Forte logo após um Leve
 *   ficava mudo por 3 s — a pessoa andando percorre ~3,6 m nesse tempo);
 * - [ultimoNivel] só muda quando o alerta é de fato emitido (antes era marcado como
 *   "já avisado" mesmo ficando em silêncio).
 */
class DecisorAlerta(
    private val repetirMs: Long = REPETIR_ALERTA_MS,
    private val intervaloMinMs: Long = INTERVALO_MIN_ALERTA_MS,
) {
    companion object {
        /** Enquanto o obstáculo continuar Médio/Forte, re-alerta neste intervalo. */
        const val REPETIR_ALERTA_MS = 3_000L
        /** Nunca alertar mais rápido que isso (o Android também limita) — salvo piora de nível. */
        const val INTERVALO_MIN_ALERTA_MS = 800L
    }

    var ultimoNivel: AlertaVibracao.Nivel = AlertaVibracao.Nivel.NENHUMA
        private set
    private var ultimoAlertaEm = Long.MIN_VALUE / 2

    /** @return true se deve emitir o alerta de [nivel] agora. */
    fun deveAlertar(nivel: AlertaVibracao.Nivel, agoraMs: Long): Boolean {
        if (nivel == AlertaVibracao.Nivel.NENHUMA) {
            ultimoNivel = nivel
            return false
        }
        val mudou = nivel != ultimoNivel
        val piorou = nivel > ultimoNivel
        val repetir = nivel >= AlertaVibracao.Nivel.MEDIA && agoraMs - ultimoAlertaEm >= repetirMs
        val intervaloOk = agoraMs - ultimoAlertaEm >= intervaloMinMs
        if ((mudou || repetir) && (piorou || intervaloOk)) {
            ultimoAlertaEm = agoraMs
            ultimoNivel = nivel
            return true
        }
        return false
    }

    /** Esquece o estado (ex.: o óculos ficou offline): o próximo alerta sai sem espera. */
    fun reiniciar() {
        ultimoNivel = AlertaVibracao.Nivel.NENHUMA
    }
}
