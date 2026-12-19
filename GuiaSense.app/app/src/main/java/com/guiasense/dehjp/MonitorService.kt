package com.guiasense.dehjp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.guiasense.dehjp.AlertaVibracao.Nivel
import com.guiasense.dehjp.AlertaVibracao.SituacaoOculos

/**
 * Serviço em primeiro plano que escuta o óculos no Firebase e gera notificações
 * de alerta. Cada nível tem um canal com padrão de vibração próprio; o
 * smartwatch pareado (Galaxy Watch / Wear OS) espelha a notificação e vibra
 * no pulso do usuário — mesmo com o app fechado ou a tela desligada.
 *
 * Além dos alertas de obstáculo, o serviço AVISA (com vibração própria) quando:
 *  - o óculos some (desligou, acabou a bateria ou perdeu a internet);
 *  - o sensor do óculos para de responder (nesse caso "sem obstáculo" não é confiável).
 * Um relógio interno confere isso a cada segundo: o Firebase só entrega dado quando
 * há mudança, então sem esse relógio o serviço nunca perceberia o silêncio.
 */
class MonitorService : Service() {

    companion object {
        private const val TAG = "MonitorService"
        private const val CANAL_SERVICO = "monitoramento"
        private const val ID_NOTIF_SERVICO = 1
        private const val ID_NOTIF_ALERTA = 2
        private const val ID_NOTIF_AVISO = 3

        /** De quanto em quanto tempo o serviço confere se o óculos continua falando. */
        private const val VERIFICAR_CONEXAO_MS = 1_000L
        /** Com o sensor falhando, repete o aviso neste intervalo até ele voltar. */
        private const val REPETIR_AVISO_SENSOR_MS = 10_000L

        @Volatile var rodando = false
            private set

        fun iniciar(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java))

        fun parar(context: Context) = context.stopService(Intent(context, MonitorService::class.java))

        // Os canais "v2" substituem os antigos ("alerta_forte"...): um canal já criado não
        // muda de configuração, então para valer o "furar Não perturbe" o ID precisou mudar.
        fun canalDoNivel(n: Nivel) = "alerta_v2_" + n.textoFirebase.lowercase()
        private val CANAIS_ANTIGOS = listOf("alerta_leve", "alerta_media", "alerta_forte")
        private const val CANAL_AVISO_DESCONECTADO = "aviso_desconectado"
        private const val CANAL_AVISO_SENSOR = "aviso_sensor"

        // Padrões distintos para o usuário reconhecer o nível só pela vibração.
        val PADRAO_VIBRACAO = mapOf(
            Nivel.LEVE to longArrayOf(0, 150),
            Nivel.MEDIA to longArrayOf(0, 250, 120, 250),
            Nivel.FORTE to longArrayOf(0, 500, 100, 500, 100, 500),
        )
        /** Óculos desconectado: dois toques longos (diferente de qualquer nível de obstáculo). */
        val PADRAO_DESCONECTADO = longArrayOf(0, 1_200, 300, 1_200)
        /** Sensor com falha: quatro toques curtos e rápidos. */
        val PADRAO_FALHA_SENSOR = longArrayOf(0, 300, 150, 300, 150, 300, 150, 300)

        /** Cria os canais (idempotente). Chamado também pela Activity. */
        fun criarCanais(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            CANAIS_ANTIGOS.forEach { nm.deleteNotificationChannel(it) }
            nm.createNotificationChannel(
                NotificationChannel(CANAL_SERVICO, "Monitoramento ativo", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Aviso fixo enquanto o GuiaSense escuta o óculos" }
            )
            for ((nivel, padrao) in PADRAO_VIBRACAO) {
                nm.createNotificationChannel(
                    canalDeAlerta(canalDoNivel(nivel), "Obstáculo — ${nivel.rotulo}",
                        "Alerta de obstáculo com vibração ${nivel.textoFirebase}", padrao)
                )
            }
            nm.createNotificationChannel(
                canalDeAlerta(CANAL_AVISO_DESCONECTADO, "Óculos desconectado",
                    "Avisa quando o óculos para de enviar dados (desligado, sem bateria ou sem internet)",
                    PADRAO_DESCONECTADO)
            )
            nm.createNotificationChannel(
                canalDeAlerta(CANAL_AVISO_SENSOR, "Falha no sensor do óculos",
                    "Avisa quando o sensor de distância do óculos para de responder", PADRAO_FALHA_SENSOR)
            )
        }

        private fun canalDeAlerta(id: String, nome: String, descricao: String, padrao: LongArray) =
            NotificationChannel(id, nome, NotificationManager.IMPORTANCE_HIGH).apply {
                description = descricao
                enableVibration(true)
                vibrationPattern = padrao
                // Só vale se o usuário liberar o acesso a "Não perturbe" (botão "Garantir alertas
                // com a tela apagada" na tela inicial); sem a permissão o Android ignora o pedido.
                setBypassDnd(true)
            }
    }

    private var refEstado: DatabaseReference? = null
    private var refOffset: DatabaseReference? = null
    private var offsetServidorMs = 0L

    // Último dado recebido do óculos
    private var atualizadoEmMs: Long? = null
    private var distanciaM: Double? = null
    private var nivelRecebido = Nivel.NENHUMA
    private var sensorOk: Boolean? = null

    private val decisor = DecisorAlerta()
    /** Caminho direto óculos → celular por Bluetooth: funciona SEM internet. */
    private val ouvinteBle = object : CentralBle.Ouvinte {
        override fun aoReceber(pacote: ProtocoloBle.Pacote) = processarBle(pacote)
        override fun aoMudarConexao(conectado: Boolean) = reavaliar(novoDado = false)
    }
    private var situacaoAnterior: SituacaoOculos? = null
    private var ultimoAvisoSensorEm = Long.MIN_VALUE / 2

    private val handler = Handler(Looper.getMainLooper())
    private val verificarConexao = object : Runnable {
        override fun run() {
            reavaliar(novoDado = false)
            handler.postDelayed(this, VERIFICAR_CONEXAO_MS)
        }
    }

    private val listenerOffset = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) { offsetServidorMs = s.getValue(Long::class.java) ?: 0L }
        override fun onCancelled(e: DatabaseError) {}
    }

    private val listenerEstado = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) = processarEstado(s)
        override fun onCancelled(e: DatabaseError) {
            Log.e(TAG, "Leitura cancelada: ${e.message}")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        criarCanais(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notif = notificacaoServico("Aguardando dados do óculos…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(ID_NOTIF_SERVICO, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID_NOTIF_SERVICO, notif)
        }
        if (!rodando) {
            rodando = true
            // O Bluetooth e a checagem de conexão começam já: não dependem da internet.
            CentralBle.entrar(this, ouvinteBle)
            handler.postDelayed(verificarConexao, VERIFICAR_CONEXAO_MS)
            autenticarEEscutar()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        rodando = false
        handler.removeCallbacksAndMessages(null)
        CentralBle.sair(ouvinteBle)
        refEstado?.removeEventListener(listenerEstado)
        refOffset?.removeEventListener(listenerOffset)
        val nm = NotificationManagerCompat.from(this)
        nm.cancel(ID_NOTIF_ALERTA)
        nm.cancel(ID_NOTIF_AVISO)
        super.onDestroy()
    }

    private fun autenticarEEscutar() {
        if (!AppConfig.firebaseHabilitado) {
            atualizarNotificacaoServico("Modo de teste (sem Firebase)")
            return
        }
        val auth = FirebaseAuth.getInstance()
        val escutar = {
            val db = FirebaseDatabase.getInstance()
            refOffset = db.getReference(".info/serverTimeOffset").also { it.addValueEventListener(listenerOffset) }
            refEstado = db.getReference(AlertaVibracao.PATH_ESTADO).also { it.addValueEventListener(listenerEstado) }
        }
        if (auth.currentUser != null) escutar()
        else auth.signInAnonymously()
            .addOnSuccessListener { escutar() }
            .addOnFailureListener { e ->
                Log.e(TAG, "Falha no login anônimo", e)
                atualizarNotificacaoServico("Erro de autenticação no Firebase")
            }
    }

    private fun processarEstado(s: DataSnapshot) {
        val estado = EstadoOculos.de(s)
        // Com o Bluetooth ligado, o dado do banco chega depois e mais velho: só vale se for mais novo.
        val ultimo = atualizadoEmMs
        if (ultimo != null && (estado?.atualizadoEmMs ?: 0L) < ultimo) return
        atualizadoEmMs = estado?.atualizadoEmMs
        distanciaM = estado?.distanciaM
        nivelRecebido = estado?.nivel ?: Nivel.NENHUMA
        sensorOk = estado?.sensorOk
        reavaliar(novoDado = true)
    }

    /** Dado vindo direto do óculos por Bluetooth (sem internet): vale como "agora". */
    private fun processarBle(p: ProtocoloBle.Pacote) {
        atualizadoEmMs = System.currentTimeMillis() + offsetServidorMs
        distanciaM = p.distanciaM ?: -1.0
        nivelRecebido = p.nivel
        sensorOk = p.sensorOk
        reavaliar(novoDado = true)
    }

    /**
     * Confere a situação do óculos e age. Roda a cada dado novo E a cada segundo: sem o
     * segundo caso, um óculos que simplesmente parou de falar nunca seria notado.
     */
    private fun reavaliar(novoDado: Boolean) {
        val agoraServidor = System.currentTimeMillis() + offsetServidorMs
        val situacao = AlertaVibracao.situacao(atualizadoEmMs, sensorOk, agoraServidor)
        val anterior = situacaoAnterior
        situacaoAnterior = situacao

        when (situacao) {
            SituacaoOculos.AGUARDANDO -> atualizarNotificacaoServico("Aguardando dados do óculos…")

            SituacaoOculos.OFFLINE -> {
                // Dado antigo (óculos desligado): nunca alertar com informação velha.
                atualizarNotificacaoServico("Óculos offline — aguardando sinal")
                esquecerAlertaDeObstaculo()
                if (AlertaVibracao.deveAvisarPerdaDeSinal(anterior, situacao)) {
                    avisar(CANAL_AVISO_DESCONECTADO, PADRAO_DESCONECTADO,
                        "Óculos desconectado",
                        "O óculos parou de enviar dados. Sem ele você NÃO está sendo avisado de obstáculos.")
                }
            }

            SituacaoOculos.SENSOR_COM_FALHA -> {
                atualizarNotificacaoServico("⚠️ Sensor do óculos com falha")
                esquecerAlertaDeObstaculo()
                val agora = SystemClock.elapsedRealtime()
                if (agora - ultimoAvisoSensorEm >= REPETIR_AVISO_SENSOR_MS) {
                    ultimoAvisoSensorEm = agora
                    avisar(CANAL_AVISO_SENSOR, PADRAO_FALHA_SENSOR,
                        "Falha no sensor do óculos",
                        "O sensor de distância não responde. \"Sem obstáculo\" NÃO é confiável: tenha cuidado.")
                }
            }

            SituacaoOculos.ONLINE -> {
                atualizarNotificacaoServico(
                    if (CentralBle.conectado) "Conectado ao óculos por Bluetooth (funciona sem internet)"
                    else "Conectado ao óculos pela internet")
                if (anterior == SituacaoOculos.OFFLINE || anterior == SituacaoOculos.SENSOR_COM_FALHA) {
                    NotificationManagerCompat.from(this).cancel(ID_NOTIF_AVISO) // voltou ao normal
                }
                // Alerta de obstáculo só com dado novo (o repetir a cada 3 s usa a leitura mais recente).
                if (novoDado) mudarNivel(nivelRecebido, distanciaM)
            }
        }
    }

    /** Some com o alerta de obstáculo e zera o decisor: o próximo alerta sai sem esperar. */
    private fun esquecerAlertaDeObstaculo() {
        if (decisor.ultimoNivel != Nivel.NENHUMA) {
            NotificationManagerCompat.from(this).cancel(ID_NOTIF_ALERTA)
        }
        decisor.reiniciar()
    }

    private fun mudarNivel(nivel: Nivel, distancia: Double?) {
        if (nivel == Nivel.NENHUMA) {
            esquecerAlertaDeObstaculo()
            return
        }
        // A regra de QUANDO vibrar fica em DecisorAlerta (testada em DecisorAlertaTest).
        if (decisor.deveAlertar(nivel, SystemClock.elapsedRealtime())) alertar(nivel, distancia)
    }

    private fun alertar(nivel: Nivel, distancia: Double?) {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        val notif = NotificationCompat.Builder(this, canalDoNivel(nivel))
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentTitle("Obstáculo: ${AlertaVibracao.paraFala(nivel.rotulo)}")  // sem emoji: o TalkBack lê em voz alta
            .setContentText(AlertaVibracao.paraFala("Distância: ${AlertaVibracao.textoDistancia(distancia)}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVibrate(PADRAO_VIBRACAO[nivel])  // usado em versões que leem da notificação
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setTimeoutAfter(4_000)
            .setContentIntent(abrirApp())
            .build()
        try {
            NotificationManagerCompat.from(this).notify(ID_NOTIF_ALERTA, notif)
        } catch (e: SecurityException) {
            Log.w(TAG, "Sem permissão de notificação", e)
        }
    }

    /** Aviso de sistema (óculos desconectado / sensor com falha), com vibração própria. */
    private fun avisar(canal: String, padrao: LongArray, titulo: String, texto: String) {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        val notif = NotificationCompat.Builder(this, canal)
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVibrate(padrao)
            .setOnlyAlertOnce(false)
            .setContentIntent(abrirApp())
            .build()
        try {
            NotificationManagerCompat.from(this).notify(ID_NOTIF_AVISO, notif)
        } catch (e: SecurityException) {
            Log.w(TAG, "Sem permissão de notificação", e)
        }
    }

    private fun notificacaoServico(texto: String): Notification =
        NotificationCompat.Builder(this, CANAL_SERVICO)
            .setSmallIcon(R.drawable.ic_notificacao)
            .setContentTitle("GuiaSense monitorando")
            .setContentText(texto)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)  // não precisa aparecer no relógio
            .setContentIntent(abrirApp())
            .build()

    private var textoServicoAtual = ""
    private fun atualizarNotificacaoServico(texto: String) {
        if (texto == textoServicoAtual) return
        textoServicoAtual = texto
        try {
            NotificationManagerCompat.from(this).notify(ID_NOTIF_SERVICO, notificacaoServico(texto))
        } catch (_: SecurityException) { }
    }

    private fun abrirApp(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
