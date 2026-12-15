// GuiaSense — painel web
// Lê o estado do óculos em tempo real e grava o alcance configurado no
// Firebase Realtime Database. Caminhos (os mesmos do firmware e do app):
//   estado_dispositivo                         <- escrito pelo óculos
//   configuracoes/usuario_id/alcance_maximo    <- escrito pelo app/web, lido pelo óculos
'use strict';

const A = window.GuiaSenseAlerta;
const PATH_ESTADO = 'estado_dispositivo';
const PATH_CONFIG = 'configuracoes/usuario_id';
// Sem resposta do servidor por tanto tempo => avisar que o óculos ainda não recebeu.
const TEMPO_SEM_RESPOSTA_MS = 5000;

const $ = (id) => document.getElementById(id);
const txtStatus = $('txt_status_conexao');
const statusDot = $('status_dot');
const txtDist = $('txt_distancia');
const txtInt = $('txt_intensidade');
const viewFill = $('view_intensidade');
const simRange = $('sim_distance');
const simLabel = $('sim_label');
const chkVibrar = $('chk_vibrar');
const modes = document.querySelectorAll('.mode');
const seekAlc = $('seekbar_alcance');
const txtAlcAtual = $('txt_alcance_atual');
const txtInfo = $('txt_info_vibracao');
const btnSalvar = $('btn_salvar');
const txtFeedback = $('txt_feedback');
const txtPendente = $('txt_pendente');

let alcanceMaximo = A.ALCANCE_PADRAO_M;
let alcanceNoBanco = null;      // último alcance confirmado no banco (null = ainda não sei)
let ultimoEstado = null;        // último snapshot de estado_dispositivo
let offsetServidorMs = 0;       // diferença relógio local x servidor Firebase
let aoVivo = false;
let conectadoAoBanco = true;    // .info/connected
let loginConcluido = true;      // vira false enquanto o login anônimo não termina
let salvando = false;           // um envio por vez
let salvarDeNovo = false;       // mudou o valor enquanto um envio estava em andamento
let ultimoNivelVibrado = 'Nenhuma';
let feedbackTimer = null;

const fmt = (m) => m.toFixed(2).replace('.', ',') + ' m';

function lerPreferencia(chave) {
  try { return localStorage.getItem(chave); } catch (e) { return null; /* modo privado */ }
}
function gravarPreferencia(chave, valor) {
  try { localStorage.setItem(chave, String(valor)); } catch (e) { /* modo privado */ }
}

// ------------------------------------------------------------------ UI
function atualizarInfoVibracao() {
  const f = A.faixas(alcanceMaximo);
  txtInfo.textContent =
    `📏 Alcance configurado: ${fmt(alcanceMaximo)}\n` +
    `• menos de ${fmt(f.forte)} → Vibração Forte\n` +
    `• de ${fmt(f.forte)} a ${fmt(f.media)} → Vibração Média\n` +
    `• de ${fmt(f.media)} a ${fmt(f.leve)} → Vibração Leve\n` +
    `• acima de ${fmt(f.leve)} → sem vibração`;
}

function marcarModo() {
  modes.forEach((b) => {
    const ativo = Math.abs(parseFloat(b.dataset.value) - alcanceMaximo) < 0.001;
    b.classList.toggle('active', ativo);
    b.setAttribute('aria-pressed', String(ativo));
  });
}

function distanciaSimulada() {
  return parseInt(simRange.value, 10) / 100;
}

/**
 * Aplica o alcance na tela e RECALCULA a leitura exibida. Antes só os textos eram
 * atualizados: ao tocar em "Perto"/"Médio" (ou ao chegar um alcance novo do banco)
 * a intensidade continuava a do alcance antigo.
 */
function aplicarAlcanceNaTela(valor) {
  alcanceMaximo = A.limitarAlcance(valor);
  seekAlc.value = Math.round(alcanceMaximo * 100);
  txtAlcAtual.textContent = fmt(alcanceMaximo);
  marcarModo();
  atualizarInfoVibracao();
  renderizarLeitura();
  atualizarPendente();
}

/** Mostra uma leitura. `nivelDoDispositivo` (se houver) prevalece sobre o cálculo local. */
function mostrarLeitura(distanciaM, nivelDoDispositivo) {
  const semObstaculo = typeof distanciaM !== 'number' || distanciaM < 0;
  // Sem óculos ao vivo, o valor vem do controle de simulação: deixar isso explícito.
  txtDist.textContent = (semObstaculo ? 'Livre (sem obstáculo)' : fmt(distanciaM)) + (aoVivo ? '' : ' (simulado)');
  const nivel = nivelDoDispositivo || A.classificar(distanciaM, alcanceMaximo);
  txtInt.textContent = A.rotulo(nivel);
  txtInt.dataset.nivel = nivel;
  viewFill.style.width = (A.intensidade(distanciaM, alcanceMaximo) * 100) + '%';
  viewFill.dataset.nivel = nivel;
  vibrarSeMudou(nivel);
}

/** O sensor do óculos parou de responder: não é "caminho livre", é falha. */
function mostrarFalhaSensor() {
  txtDist.textContent = 'Sensor com falha';
  txtInt.textContent = 'Falha no sensor ⚠️';
  txtInt.dataset.nivel = 'Falha';
  viewFill.style.width = '0%';
  viewFill.dataset.nivel = 'Falha';
}

/**
 * Desenha o que deve aparecer agora: a leitura do óculos SÓ se ele estiver ao vivo;
 * caso contrário, a distância do simulador, marcada "(simulado)". Uma leitura
 * antiga do óculos nunca fica na tela como se fosse atual.
 */
function renderizarLeitura() {
  if (aoVivo && ultimoEstado) {
    if (ultimoEstado.sensor_ok === false) { mostrarFalhaSensor(); return; }
    const d = Number(ultimoEstado.ultima_distancia);
    mostrarLeitura(isFinite(d) ? d : -1, ultimoEstado.vibracao_atual);
  } else {
    mostrarLeitura(distanciaSimulada());
  }
}

// Vibração no próprio celular quando a página está aberta (Chrome/Android).
// Pode ser desligada na caixa "Vibrar este celular..." (útil para o acompanhante).
const PADROES = { Leve: [120], Media: [200, 100, 200], Forte: [400, 80, 400, 80, 400] };
function vibrarSeMudou(nivel) {
  if (nivel === ultimoNivelVibrado) return;
  ultimoNivelVibrado = nivel;
  if (aoVivo && chkVibrar.checked && navigator.vibrate && PADROES[nivel]) navigator.vibrate(PADROES[nivel]);
}

/** `duracaoMs` = 0 deixa a mensagem na tela até a próxima. */
function mostrarFeedback(msg, erro, duracaoMs) {
  txtFeedback.textContent = msg;
  txtFeedback.classList.toggle('erro', !!erro);
  txtFeedback.style.opacity = '1';
  clearTimeout(feedbackTimer);
  const ms = duracaoMs === undefined ? 3000 : duracaoMs;
  if (ms > 0) feedbackTimer = setTimeout(() => { txtFeedback.style.opacity = '0'; }, ms);
}

function definirStatus(texto, estado) {
  txtStatus.textContent = texto;
  statusDot.dataset.estado = estado; // online | offline | aguardando | erro
}

function definirModoAoVivo(ligado) {
  aoVivo = ligado;
  simRange.disabled = ligado;
  simLabel.textContent = ligado
    ? 'Leitura ao vivo do óculos (simulação desativada)'
    : 'Simular distância (óculos offline)';
}

/** Há uma mudança de alcance na tela que ainda não está no banco? */
function alteracaoPendente() {
  return alcanceNoBanco !== null && Math.abs(alcanceMaximo - alcanceNoBanco) > 0.001;
}

function atualizarPendente() {
  const mostrar = alteracaoPendente() && !salvando;
  txtPendente.hidden = !mostrar;
  txtPendente.textContent = mostrar
    ? `Alteração não salva: ${fmt(alcanceMaximo)}. Toque em "Salvar Configuração".`
    : '';
}

/** Botões e controle só valem depois do login anônimo e fora de um envio em andamento. */
function atualizarControles() {
  const semLogin = !loginConcluido;
  modes.forEach((b) => { b.disabled = semLogin || salvando; });
  btnSalvar.disabled = semLogin || salvando;
  seekAlc.disabled = semLogin;
}

// ------------------------------------------------------------- Eventos
modes.forEach((b) => {
  b.addEventListener('click', () => {
    aplicarAlcanceNaTela(parseFloat(b.dataset.value));
    salvarAlcance(false);
  });
});

seekAlc.addEventListener('input', () => aplicarAlcanceNaTela(parseInt(seekAlc.value, 10) / 100));
seekAlc.addEventListener('change', () => salvarAlcance(false));
btnSalvar.addEventListener('click', () => salvarAlcance(true));

simRange.addEventListener('input', () => {
  if (aoVivo) return;
  gravarPreferencia('sim_distancia', simRange.value);
  renderizarLeitura();
});

chkVibrar.addEventListener('change', () => {
  gravarPreferencia('vibrar_celular', chkVibrar.checked ? '1' : '0');
  if (chkVibrar.checked && !('vibrate' in navigator)) {
    mostrarFeedback('Este aparelho/navegador não permite vibrar pela página.', true);
  }
});

// ------------------------------------------------------------ Firebase
function firebaseDisponivel() {
  return typeof firebase !== 'undefined' && firebase.apps && firebase.apps.length > 0;
}

/**
 * Grava o alcance. `manual` = veio do botão Salvar (mostra aviso se nada mudou).
 * - um envio por vez: o botão fica desligado e cliques repetidos não viram rajada;
 * - não grava se o valor já é o que está no banco (poupa a cota do Firebase);
 * - sem resposta em 5 s (sem internet o Firebase fica esperando, não dá erro),
 *   avisa que o óculos ainda não recebeu.
 */
function salvarAlcance(manual) {
  const valor = A.limitarAlcance(alcanceMaximo);
  gravarPreferencia('alcance_maximo', valor);
  if (!firebaseDisponivel()) {
    mostrarFeedback('Sem conexão com o Firebase — salvo só neste navegador.', true);
    return;
  }
  if (salvando) { salvarDeNovo = true; return; }
  if (alcanceNoBanco !== null && Math.abs(valor - alcanceNoBanco) < 0.001) {
    if (manual) mostrarFeedback(`O alcance de ${fmt(valor)} já está salvo.`);
    atualizarPendente();
    return;
  }

  salvando = true;
  atualizarControles();
  atualizarPendente();
  if (conectadoAoBanco) mostrarFeedback('Salvando…', false, 0);
  else mostrarFeedback('Sem conexão com a internet: o óculos só recebe o alcance quando ela voltar.', true, 0);

  let liberado = false;
  const liberar = () => {
    if (liberado) return;
    liberado = true;
    clearTimeout(aviso);
    salvando = false;
    atualizarControles();
    atualizarPendente();
    if (salvarDeNovo) { salvarDeNovo = false; salvarAlcance(false); }
  };
  const aviso = setTimeout(() => {
    mostrarFeedback('Sem resposta do servidor: o óculos ainda não recebeu o alcance. Ele será enviado quando a conexão voltar.', true, 0);
    liberar();
  }, TEMPO_SEM_RESPOSTA_MS);

  // update() no nó do usuário: não apaga outros campos nem outros usuários.
  firebase.database().ref(PATH_CONFIG)
    .update({ alcance_maximo: valor, timestamp: firebase.database.ServerValue.TIMESTAMP })
    .then(() => {
      alcanceNoBanco = valor;  // mesmo que a resposta chegue depois do aviso de 5 s
      mostrarFeedback(`✅ Alcance de ${fmt(valor)} enviado ao óculos`);
      liberar();
      atualizarPendente();
    })
    .catch((err) => {
      console.error('Erro ao gravar configuração', err);
      mostrarFeedback('Erro ao salvar: ' + (err.code || err.message), true);
      liberar();
    });
}

function avaliarConexao() {
  const eraAoVivo = aoVivo;
  if (!ultimoEstado) {
    definirModoAoVivo(false);
    definirStatus('Aguardando o óculos enviar dados…', 'aguardando');
    if (eraAoVivo) renderizarLeitura();
    return;
  }
  const agoraServidor = Date.now() + offsetServidorMs;
  const online = A.estaOnline(ultimoEstado.ultima_atualizacao, agoraServidor);
  definirModoAoVivo(online);
  if (online && ultimoEstado.sensor_ok === false) {
    definirStatus('⚠️ Óculos conectado, mas o sensor está com falha', 'erro');
  } else if (online) {
    definirStatus('Óculos conectado (ao vivo)', 'online');
  } else {
    const ts = ultimoEstado.ultima_atualizacao;
    const quando = typeof ts === 'number'
      ? new Date(ts).toLocaleString('pt-BR')
      : 'desconhecido';
    definirStatus(`Óculos offline — último sinal: ${quando}`, 'offline');
  }
  // Ao perder o sinal a leitura antiga sai da tela (passa a valer o simulador);
  // ao voltar, a leitura ao vivo reaparece.
  if (eraAoVivo !== online) renderizarLeitura();
}

function iniciarFirebase() {
  const db = firebase.database();

  db.ref('.info/serverTimeOffset').on('value', (s) => { offsetServidorMs = s.val() || 0; });
  db.ref('.info/connected').on('value', (s) => { conectadoAoBanco = s.val() === true; });

  db.ref(PATH_ESTADO).on('value', (snap) => {
    ultimoEstado = snap.val();
    avaliarConexao();
    if (aoVivo) renderizarLeitura();
  }, (err) => {
    console.error('Erro ao ler estado_dispositivo', err);
    definirStatus('Sem permissão para ler o banco (' + err.code + ')', 'erro');
  });

  // Mantém a tela sincronizada se o alcance for alterado pelo app Android.
  db.ref(PATH_CONFIG + '/alcance_maximo').on('value', (snap) => {
    if (!snap.exists()) return;
    alcanceNoBanco = A.limitarAlcance(snap.val());
    aplicarAlcanceNaTela(snap.val());
  });

  // Sem novos dados, o "ao vivo" precisa expirar sozinho.
  setInterval(avaliarConexao, 1000);
}

// ------------------------------------------------------------ Início
(function iniciar() {
  const salvo = parseFloat(lerPreferencia('alcance_maximo'));
  const simSalva = parseInt(lerPreferencia('sim_distancia'), 10);
  if (isFinite(simSalva) && simSalva >= Number(simRange.min) && simSalva <= Number(simRange.max)) {
    simRange.value = String(simSalva);  // a distância simulada sobrevive ao F5
  }
  chkVibrar.checked = lerPreferencia('vibrar_celular') !== '0';
  aplicarAlcanceNaTela(isFinite(salvo) ? salvo : A.ALCANCE_PADRAO_M);
  definirModoAoVivo(false);
  renderizarLeitura();

  if (!firebaseDisponivel() || !firebase.auth) {
    definirStatus('Firebase indisponível — modo simulação', 'erro');
    return;
  }
  definirStatus('Conectando ao Firebase…', 'aguardando');
  // Os botões só ficam ativos depois do login: antes disso toda gravação falharia
  // com "permission denied".
  loginConcluido = false;
  atualizarControles();
  firebase.auth().signInAnonymously()
    .then(() => { loginConcluido = true; atualizarControles(); iniciarFirebase(); })
    .catch((error) => {
      console.error('Erro ao autenticar', error);
      definirStatus('Erro de autenticação (' + error.code + ')', 'erro');
      loginConcluido = true;  // sem login só dá para usar o simulador; salvar mostra o erro
      atualizarControles();
    });
})();
