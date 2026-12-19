package com.guiasense.dehjp

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.RadioButton
import android.widget.SeekBar
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.guiasense.dehjp.AlertaVibracao.SituacaoOculos
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private companion object { const val TAG = "MainActivity" }

    private var alcanceMaximo = AlertaVibracao.ALCANCE_PADRAO_M

    private lateinit var btnConectar: Button
    private lateinit var btnPermissoes: Button
    private lateinit var txtStatusConexao: TextView
    private lateinit var rbPerto: RadioButton
    private lateinit var rbMedio: RadioButton
    private lateinit var seekbarAlcance: SeekBar
    private lateinit var txtAlcanceAtual: TextView
    private lateinit var txtInfoVibracao: TextView
    private lateinit var btnSalvar: Button
    private lateinit var txtFeedback: TextView
    private lateinit var txtDistancia: TextView
    private lateinit var txtIntensidade: TextView
    private lateinit var viewIntensidade: View
    private lateinit var viewBarraIntensidade: View

    private val handler = Handler(Looper.getMainLooper())
    private val esconderFeedback = Runnable { txtFeedback.visibility = View.GONE }
    private val reavaliarConexao = object : Runnable {
        override fun run() { mostrarEstado(); handler.postDelayed(this, 1_000) }
    }


    private val db by lazy { FirebaseDatabase.getInstance() }
    private var refEstado: DatabaseReference? = null
    private var refConfig: DatabaseReference? = null
    private var refOffset: DatabaseReference? = null
    private var ultimoEstado: EstadoOculos? = null
    private var offsetServidorMs = 0L

    /** Último estado recebido direto do óculos, sem internet. */
    private var ultimoBle: EstadoOculos? = null
    /** O usuário mexeu no alcance e ele ainda não foi salvo: não trocar o valor da tela. */
    private var editandoAlcance = false
    private val salvarAjuste = Runnable { salvarAlcance(alcanceMaximo) }
    private val avisarSemConexao = Runnable {
        showFeedback("Sem Bluetooth e sem internet: o óculos ainda não recebeu o novo alcance.", erro = true)
    }
    private val ouvinteBle = object : CentralBle.Ouvinte {
        override fun aoReceber(pacote: ProtocoloBle.Pacote) = aplicarPacoteBle(pacote)
        override fun aoMudarConexao(conectado: Boolean) = mostrarEstado()
    }

    // Bluetooth: é o que mantém os alertas funcionando sem internet.
    private val pedirPermissaoBle =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
            conectarPorBluetooth()
            iniciarServicoDeAlertas()
            if (r.values.any { !it }) {
                showFeedback("Sem Bluetooth os alertas só chegam com internet.", erro = true)
            }
        }

    private val pedirPermissaoNotificacao =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { concedida ->
            if (concedida) iniciarMonitoramento()
            else showFeedback("Sem permissão de notificação o relógio não vibra.", erro = true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        respeitarBarrasDoSistema()

        btnConectar = findViewById(R.id.btn_conectar)
        btnPermissoes = findViewById(R.id.btn_permissoes)
        txtStatusConexao = findViewById(R.id.txt_status_conexao)
        rbPerto = findViewById(R.id.rb_perto)
        rbMedio = findViewById(R.id.rb_medio)
        seekbarAlcance = findViewById(R.id.seekbar_alcance)
        txtAlcanceAtual = findViewById(R.id.txt_alcance_atual)
        txtInfoVibracao = findViewById(R.id.txt_info_vibracao)
        btnSalvar = findViewById(R.id.btn_salvar)
        txtFeedback = findViewById(R.id.txt_feedback)
        txtDistancia = findViewById(R.id.txt_distancia)
        txtIntensidade = findViewById(R.id.txt_intensidade)
        viewIntensidade = findViewById(R.id.view_intensidade)
        viewBarraIntensidade = findViewById(R.id.view_barra_intensidade)

        MonitorService.criarCanais(this)
        setupMonitoramento()
        btnPermissoes.setOnClickListener { garantirAlertasEmSegundoPlano() }
        setupRadioButtons()
        setupSeekBar()
        btnSalvar.setOnClickListener { salvarAlcance(alcanceMaximo) }
        aplicarAlcanceNaTela(alcanceMaximo)

        if (AppConfig.firebaseHabilitado) autenticarEConectar()
        else mostrarTexto(txtStatusConexao, "Modo de teste (sem Firebase)")
    }

    /** No Android 15+ a tela vai até as bordas: sem isso o título fica sob a barra de status. */
    private fun respeitarBarrasDoSistema() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val raiz = findViewById<View>(android.R.id.content)
        raiz.setBackgroundColor(0xFFF5F5F5.toInt())
        ViewCompat.setOnApplyWindowInsetsListener(raiz) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        WindowCompat.getInsetsController(window, raiz).apply {
            isAppearanceLightStatusBars = true  // fundo claro pede ícones escuros
            isAppearanceLightNavigationBars = true
        }
    }

    override fun onStart() {
        super.onStart()
        atualizarBotaoMonitoramento()
        conectarPorBluetooth()
        handler.post(reavaliarConexao)
    }

    /** Recebe o óculos direto na tela, mesmo com os alertas desligados e sem internet. */
    private fun conectarPorBluetooth() {
        if (OculosBle.temPermissoes(this)) CentralBle.entrar(this, ouvinteBle)
    }

    override fun onStop() {
        CentralBle.sair(ouvinteBle)  // o serviço de alertas, se ligado, mantém a conexão
        handler.removeCallbacks(reavaliarConexao)
        super.onStop()
    }

    override fun onDestroy() {
        refEstado?.removeEventListener(listenerEstado)
        refConfig?.removeEventListener(listenerConfig)
        refOffset?.removeEventListener(listenerOffset)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ------------------------------------------------------------ Firebase

    private fun autenticarEConectar() {
        mostrarTexto(txtStatusConexao, "Conectando ao Firebase…")
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser != null) { escutarFirebase(); return }
        auth.signInAnonymously()
            .addOnSuccessListener { escutarFirebase() }
            .addOnFailureListener { e ->
                Log.e(TAG, "Falha no login anônimo", e)
                mostrarTexto(txtStatusConexao, "Erro de autenticação: ${e.localizedMessage}")
            }
    }

    private fun escutarFirebase() {
        refOffset = db.getReference(".info/serverTimeOffset").also { it.addValueEventListener(listenerOffset) }
        refEstado = db.getReference(AlertaVibracao.PATH_ESTADO).also { it.addValueEventListener(listenerEstado) }
        // Carrega o alcance salvo (antes o app sempre abria em 1,00 m) e
        // acompanha mudanças feitas pela página web.
        refConfig = db.getReference(AlertaVibracao.PATH_CONFIG).child("alcance_maximo")
            .also { it.addValueEventListener(listenerConfig) }
    }

    private val listenerOffset = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) { offsetServidorMs = s.getValue(Long::class.java) ?: 0L }
        override fun onCancelled(e: DatabaseError) {}
    }

    private val listenerEstado = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) = aplicarEstado(EstadoOculos.de(s))
        override fun onCancelled(e: DatabaseError) {
            mostrarTexto(txtStatusConexao, "Sem permissão para ler o banco (${e.message})")
        }
    }

    private val listenerConfig = object : ValueEventListener {
        override fun onDataChange(s: DataSnapshot) {
            val v = s.getValue(Double::class.java) ?: return
            // Com Bluetooth, quem manda é o óculos: ele informa o alcance que está usando.
            if (editandoAlcance || CentralBle.conectado) return
            aplicarAlcanceNaTela(AlertaVibracao.limitarAlcance(v))
        }
        override fun onCancelled(e: DatabaseError) {}
    }

    /** Recebe um novo estado do óculos (do Firebase ou, nos testes, simulado). */
    @VisibleForTesting
    internal fun aplicarEstado(estado: EstadoOculos?) {
        ultimoEstado = estado
        mostrarEstado()
    }

    /** Recebe um pacote direto do óculos por Bluetooth (ou, nos testes, simulado). */
    @VisibleForTesting
    internal fun aplicarPacoteBle(pacote: ProtocoloBle.Pacote) {
        ultimoBle = EstadoOculos.de(pacote, System.currentTimeMillis())
        // A tela acompanha o alcance que o óculos está usando de verdade.
        if (!editandoAlcance && abs(pacote.alcanceM - alcanceMaximo) >= 0.001) {
            aplicarAlcanceNaTela(AlertaVibracao.limitarAlcance(pacote.alcanceM))
        }
        mostrarEstado()
    }

    private fun mostrarEstado() {
        val agora = System.currentTimeMillis()
        val (e, situacao, porBluetooth) =
            EstadoOculos.escolher(ultimoBle, ultimoEstado, agora, agora + offsetServidorMs)
        if (e == null) {
            val texto = when {
                !AppConfig.firebaseHabilitado -> "Modo de teste (sem Firebase)"
                !OculosBle.temPermissoes(this) -> "Toque em \"Iniciar alertas no relógio\" para conectar ao óculos por Bluetooth."
                else -> "Aguardando o óculos enviar dados…"
            }
            mostrarTexto(txtStatusConexao, texto)
            return
        }
        when (situacao) {
            SituacaoOculos.ONLINE -> {
                mostrarStatus(
                    if (porBluetooth) "🟢 Óculos conectado por Bluetooth (ao vivo)" else "🟢 Óculos conectado (ao vivo)",
                    R.color.status_online)
                mostrarTexto(txtDistancia, AlertaVibracao.textoDistancia(e.distanciaM))
                mostrarTexto(txtIntensidade, e.nivel.rotulo)
                atualizarBarra(AlertaVibracao.intensidade(e.distanciaM, alcanceMaximo))
            }
            SituacaoOculos.SENSOR_COM_FALHA -> {
                // "Livre" NÃO é confiável quando o sensor não responde: mostrar a falha.
                mostrarStatus("⚠️ Óculos conectado, mas o sensor está com falha", R.color.status_falha)
                mostrarTexto(txtDistancia, "Sensor com falha")
                mostrarTexto(txtIntensidade, "Falha no sensor ⚠️")
                atualizarBarra(0.0)
            }
            else -> {
                // Offline: a leitura antiga sai da tela (antes ficava "Forte 🔴" parado,
                // como se o obstáculo ainda existisse).
                mostrarStatus("⚫ Óculos offline", R.color.status_offline)
                mostrarTexto(txtDistancia, "---")
                mostrarTexto(txtIntensidade, "---")
                atualizarBarra(0.0)
            }
        }
    }

    /**
     * Mostra o texto na tela e uma versão falada para o TalkBack. Só mexe quando muda: a tela
     * se atualiza a cada segundo e, sem isso, o TalkBack repetiria o mesmo aviso sem parar.
     */
    private fun mostrarTexto(v: TextView, texto: String) {
        if (v.text.toString() == texto) return
        v.contentDescription = AlertaVibracao.paraFala(texto)
        v.text = texto
    }

    private fun mostrarStatus(texto: String, cor: Int) {
        mostrarTexto(txtStatusConexao, texto)
        txtStatusConexao.setTextColor(ContextCompat.getColor(this, cor))
    }

    private fun salvarAlcance(alcance: Double) {
        handler.removeCallbacks(salvarAjuste)
        if (!AppConfig.firebaseHabilitado) {
            editandoAlcance = false
            showFeedback("Alcance de ${AlertaVibracao.metros(alcance)} salvo (modo de teste)")
            return
        }
        if (!CentralBle.conectado) { salvarNoBanco(alcance); return }
        // Direto no óculos: funciona sem internet. Quando tiver Wi-Fi, ele mesmo atualiza o banco.
        CentralBle.enviarAlcance(alcance) { ok ->
            if (ok) {
                editandoAlcance = false
                showFeedback("✅ Alcance de ${AlertaVibracao.metros(alcance)} salvo no óculos (Bluetooth)")
            } else {
                salvarNoBanco(alcance)
            }
        }
    }

    private fun salvarNoBanco(alcance: Double) {
        editandoAlcance = false
        // Sem internet o Firebase não responde nada: avisar em vez de ficar mudo.
        handler.removeCallbacks(avisarSemConexao)
        handler.postDelayed(avisarSemConexao, 4_000)
        val dados = mapOf<String, Any>(
            "alcance_maximo" to alcance,
            "timestamp" to ServerValue.TIMESTAMP,
        )
        // updateChildren: não apaga outros campos do nó.
        db.getReference(AlertaVibracao.PATH_CONFIG).updateChildren(dados)
            .addOnSuccessListener {
                handler.removeCallbacks(avisarSemConexao)
                showFeedback("✅ Alcance de ${AlertaVibracao.metros(alcance)} enviado ao óculos")
            }
            .addOnFailureListener { e ->
                handler.removeCallbacks(avisarSemConexao)
                Log.e(TAG, "Erro ao salvar configuração", e)
                showFeedback("Erro ao salvar: ${e.localizedMessage}", erro = true)
            }
    }

    // -------------------------------------------------------- Monitoramento

    private fun setupMonitoramento() {
        btnConectar.setOnClickListener {
            if (MonitorService.rodando) {
                MonitorService.parar(this)
                handler.postDelayed({ atualizarBotaoMonitoramento() }, 300)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                pedirPermissaoNotificacao.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                iniciarMonitoramento()
            }
        }
    }

    private fun iniciarMonitoramento() {
        if (!OculosBle.temPermissoes(this)) pedirPermissaoBle.launch(OculosBle.permissoesNecessarias())
        else iniciarServicoDeAlertas()
    }

    private fun iniciarServicoDeAlertas() {
        MonitorService.iniciar(this)
        showFeedback("Alertas ativados: o relógio vai vibrar com os obstáculos")
        handler.postDelayed({ atualizarBotaoMonitoramento() }, 300)
    }

    /**
     * Passo a passo para os alertas não pararem com a tela apagada: (1) tirar o app da
     * economia de bateria (Doze) e (2) liberar o acesso a "Não perturbe", para a vibração
     * funcionar também nesse modo. Cada toque resolve a próxima pendência.
     */
    private fun garantirAlertasEmSegundoPlano() {
        val pm = getSystemService(PowerManager::class.java)
        val nm = getSystemService(NotificationManager::class.java)
        try {
            when {
                !pm.isIgnoringBatteryOptimizations(packageName) -> {
                    showFeedback("Toque em Permitir para o Android não pausar os alertas com a tela apagada.")
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }
                !nm.isNotificationPolicyAccessGranted -> {
                    showFeedback("Ative o GuiaSense em \"Acesso a Não perturbe\" para os alertas vibrarem nesse modo.")
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
                else -> showFeedback("Tudo certo: os alertas funcionam com a tela apagada e em Não perturbe.")
            }
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Tela de configuração indisponível neste aparelho", e)
            showFeedback("Abra as configurações do Android e libere o GuiaSense da economia de bateria.", erro = true)
        }
    }

    private fun atualizarBotaoMonitoramento() {
        btnConectar.text = if (MonitorService.rodando) "Parar alertas no relógio"
        else "Iniciar alertas no relógio"
    }

    // ------------------------------------------------------------------- UI

    private fun setupRadioButtons() {
        // Os RadioButtons ficam dentro de cartões (MaterialCardView), não como filhos
        // diretos do RadioGroup — e o RadioGroup só controla filhos diretos. Por isso o
        // listener dele nunca disparava ao tocar e os dois podiam ficar marcados.
        // Tratamos o toque em cada botão e a exclusão mútua em aplicarAlcanceNaTela().
        val selecionar = { valor: Double ->
            editandoAlcance = true
            aplicarAlcanceNaTela(valor)
            salvarAlcance(valor)
        }
        rbPerto.setOnClickListener { selecionar(1.00) }
        rbMedio.setOnClickListener { selecionar(1.50) }
    }

    private fun setupSeekBar() {
        seekbarAlcance.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private var arrastando = false
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return  // antes, mudar por código desmarcava o modo escolhido
                editandoAlcance = true
                if (!arrastando) {
                    // Ajuste pelo TalkBack ou teclado: não há "soltar o dedo", então salva sozinho
                    // quando a pessoa para de ajustar. Arredonda para passos fáceis de ouvir (5 cm).
                    aplicarAlcanceNaTela(AlertaVibracao.limitarAlcance((progress / 5.0).roundToInt() * 5 / 100.0))
                    handler.removeCallbacks(salvarAjuste)
                    handler.postDelayed(salvarAjuste, 1_500)
                    return
                }
                alcanceMaximo = AlertaVibracao.limitarAlcance(progress / 100.0)
                atualizarTextosAlcance()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) { arrastando = true }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                arrastando = false
                aplicarAlcanceNaTela(alcanceMaximo)
                salvarAlcance(alcanceMaximo)
            }
        })
    }

    private fun aplicarAlcanceNaTela(valor: Double) {
        alcanceMaximo = valor
        seekbarAlcance.progress = (valor * 100).roundToInt()
        rbPerto.isChecked = abs(valor - 1.00) < 0.001
        rbMedio.isChecked = abs(valor - 1.50) < 0.001
        atualizarTextosAlcance()
    }

    private fun atualizarTextosAlcance() {
        txtAlcanceAtual.text = AlertaVibracao.metros(alcanceMaximo)
        // TalkBack lê "1,50 metros" em vez de uma porcentagem sem sentido.
        ViewCompat.setStateDescription(seekbarAlcance, AlertaVibracao.metros(alcanceMaximo).replace(" m", " metros"))
        mostrarTexto(txtInfoVibracao, AlertaVibracao.textoFaixas(alcanceMaximo))
    }

    private fun atualizarBarra(fracao: Double) {
        viewBarraIntensidade.post {
            val lp = viewIntensidade.layoutParams
            lp.width = (viewBarraIntensidade.width * fracao).toInt()
            viewIntensidade.layoutParams = lp
        }
    }

    private fun showFeedback(message: String, erro: Boolean = false) {
        txtFeedback.visibility = View.VISIBLE  // antes do texto, para o TalkBack anunciar
        txtFeedback.contentDescription = AlertaVibracao.paraFala(message)
        txtFeedback.text = message
        // Verde/vermelho escuros: contraste mínimo de 4,5:1 sobre o fundo branco (WCAG AA).
        txtFeedback.setTextColor(if (erro) 0xFFC62828.toInt() else 0xFF2E7D32.toInt())
        handler.removeCallbacks(esconderFeedback)  // antes, mensagens antigas apagavam as novas
        handler.postDelayed(esconderFeedback, 6_000)
    }
}
