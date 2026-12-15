// Testes do painel web (index.html + script.js) com um Firebase de mentira.
// Reproduzem as falhas achadas pelos testadores da rodada beta (ver docs/FALHAS-CORRIGIDAS.md).
// node --test tests/*.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { JSDOM } = require('jsdom');

const RAIZ = path.join(__dirname, '..');
const HTML = fs.readFileSync(path.join(RAIZ, 'index.html'), 'utf8').replace(/<script[\s\S]*?<\/script>/g, '');
const ALERTA_JS = fs.readFileSync(path.join(RAIZ, 'alerta.js'), 'utf8');
const SCRIPT_JS = fs.readFileSync(path.join(RAIZ, 'script.js'), 'utf8');

const PATH_ESTADO = 'estado_dispositivo';
const PATH_ALCANCE = 'configuracoes/usuario_id/alcance_maximo';

const tick = () => new Promise((r) => setImmediate(r));

/** Relógio falso: setTimeout/setInterval/Date.now sob controle do teste. */
function instalarRelogio(window) {
  let agora = 1_700_000_000_000;
  let seq = 0;
  const timers = new Map();
  window.setTimeout = (fn, ms = 0) => { const id = ++seq; timers.set(id, { fn, t: agora + ms, rep: null }); return id; };
  window.setInterval = (fn, ms) => { const id = ++seq; timers.set(id, { fn, t: agora + ms, rep: ms }); return id; };
  window.clearTimeout = window.clearInterval = (id) => { timers.delete(id); };
  const DateOriginal = window.Date;
  window.Date = class extends DateOriginal {
    constructor(...a) { if (a.length) super(...a); else super(agora); }
    static now() { return agora; }
  };
  return {
    get agora() { return agora; },
    avancar(ms) {
      const alvo = agora + ms;
      for (;;) {
        let proximo = null;
        for (const [id, t] of timers) if (t.t <= alvo && (!proximo || t.t < proximo[1].t)) proximo = [id, t];
        if (!proximo) break;
        const [id, t] = proximo;
        agora = t.t;
        if (t.rep) t.t += t.rep; else timers.delete(id);
        t.fn();
      }
      agora = alvo;
    },
  };
}

/** Firebase de mentira: guarda os ouvintes e as gravações; as respostas são soltas pelo teste. */
function criarFirebase() {
  const ouvintes = {};
  const gravacoes = [];
  const login = {};
  const snap = (v) => ({ val: () => v, exists: () => v !== null && v !== undefined });
  const ref = (p) => ({
    on: (ev, cb) => { (ouvintes[p] = ouvintes[p] || []).push(cb); },
    update: (dados) => new Promise((resolve, reject) => { gravacoes.push({ caminho: p, dados, resolve, reject }); }),
  });
  const database = () => ({ ref });
  database.ServerValue = { TIMESTAMP: { '.sv': 'timestamp' } };
  const firebase = {
    apps: [{}],
    auth: () => ({ signInAnonymously: () => new Promise((resolve, reject) => { login.resolve = resolve; login.reject = reject; }) }),
    database,
  };
  return {
    firebase, gravacoes, login,
    emitir(p, valor) { (ouvintes[p] || []).forEach((cb) => cb(snap(valor))); },
  };
}

/** Abre o painel numa janela nova. */
async function abrir({ comFirebase = true, loginFeito = true, armazenamento = {}, vibracao = true } = {}) {
  const dom = new JSDOM(HTML, { runScripts: 'outside-only', url: 'https://guiasense.test/', pretendToBeVisual: true });
  const { window } = dom;
  const relogio = instalarRelogio(window);
  for (const [k, v] of Object.entries(armazenamento)) window.localStorage.setItem(k, v);
  const vibracoes = [];
  if (vibracao) Object.defineProperty(window.navigator, 'vibrate', { value: (p) => { vibracoes.push(p); return true; }, configurable: true });
  const fb = criarFirebase();
  if (comFirebase) window.firebase = fb.firebase;
  window.eval(ALERTA_JS);
  window.eval(SCRIPT_JS);
  const doc = window.document;
  const $ = (id) => doc.getElementById(id);
  const ctx = {
    window, doc, relogio, fb, vibracoes, $,
    texto: (id) => $(id).textContent,
    clicar: (alvo) => (typeof alvo === 'string' ? ($(alvo) || doc.querySelector(alvo)) : alvo).click(),
    mudarCampo(id, valor, eventos = ['input', 'change']) {
      $(id).value = String(valor);
      for (const e of eventos) $(id).dispatchEvent(new window.Event(e, { bubbles: true }));
    },
    estadoDoOculos(extra = {}) {
      return { ultima_distancia: 0.3, vibracao_atual: 'Forte', alcance_maximo: 1, conectado: true, ultima_atualizacao: relogio.agora, ...extra };
    },
  };
  if (comFirebase && loginFeito) { fb.login.resolve(); await tick(); }
  return ctx;
}

// ----------------------------------------------------------------------------

test('modo rápido "Médio" recalcula a intensidade na hora (falhas Jefferson/Wendel/Emily)', async () => {
  const p = await abrir({ comFirebase: false });
  // simulador em 1,00 m com alcance de 1,00 m => "Nenhuma"
  assert.match(p.texto('txt_intensidade'), /Nenhuma/);
  p.clicar('.mode[data-value="1.50"]');
  // com alcance 1,50 m a faixa Média é de 0,60 a 1,05 m
  assert.match(p.texto('txt_intensidade'), /Média/);
  assert.equal(p.$('view_intensidade').dataset.nivel, 'Media');
  assert.ok(Math.abs(parseFloat(p.$('view_intensidade').style.width) - 33.33) < 0.1, 'barra em ~33%');
});

test('alcance que chega do banco com o óculos offline também recalcula (falha B1-03)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ALCANCE, 1.2);
  assert.match(p.texto('txt_intensidade'), /Leve/); // 1,00 m < 1,20 m
  assert.match(p.texto('txt_distancia'), /\(simulado\)/);
});

test('ao perder o sinal a leitura antiga sai da tela e vira simulação (falhas Wendel/Jefferson/Emily/Yuki)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ESTADO, p.estadoDoOculos());
  assert.equal(p.texto('txt_status_conexao'), 'Óculos conectado (ao vivo)');
  assert.equal(p.texto('txt_distancia'), '0,30 m');
  assert.match(p.texto('txt_intensidade'), /Forte/);

  p.relogio.avancar(7500); // o óculos parou de enviar
  assert.match(p.texto('txt_status_conexao'), /offline/);
  assert.doesNotMatch(p.texto('txt_distancia'), /0,30/);
  assert.match(p.texto('txt_distancia'), /\(simulado\)/);
  assert.doesNotMatch(p.texto('txt_intensidade'), /Forte/);
  assert.equal(p.$('sim_distance').disabled, false);

  // voltou a enviar: a leitura ao vivo reaparece
  p.fb.emitir(PATH_ESTADO, p.estadoDoOculos({ ultima_distancia: 0.9, vibracao_atual: 'Leve' }));
  assert.equal(p.texto('txt_distancia'), '0,90 m');
});

test('estado forjado com horário no futuro NÃO fica "ao vivo" (falha Wendel #3)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ESTADO, p.estadoDoOculos({ ultima_distancia: -1, vibracao_atual: 'Nenhuma', ultima_atualizacao: p.relogio.agora + 3_600_000 }));
  assert.match(p.texto('txt_status_conexao'), /offline/);
  p.relogio.avancar(8000);
  assert.match(p.texto('txt_status_conexao'), /offline/);
  assert.match(p.texto('txt_distancia'), /\(simulado\)/);
});

test('sensor com falha não aparece como "caminho livre" (falha Wendel: sensor falha com o óculos ligado)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ESTADO, p.estadoDoOculos({ ultima_distancia: -1, vibracao_atual: 'Nenhuma', sensor_ok: false }));
  assert.match(p.texto('txt_status_conexao'), /sensor está com falha/);
  assert.equal(p.texto('txt_distancia'), 'Sensor com falha');
  assert.match(p.texto('txt_intensidade'), /Falha no sensor/);
  assert.doesNotMatch(p.texto('txt_distancia'), /Livre/);
});

test('salvar sem resposta do servidor avisa em 5 s e confirma quando a resposta chega (falha Wendel)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ALCANCE, 1);
  p.clicar('.mode[data-value="1.50"]');
  assert.equal(p.fb.gravacoes.length, 1);
  assert.equal(p.texto('txt_feedback'), 'Salvando…');
  assert.equal(p.$('btn_salvar').disabled, true);

  p.relogio.avancar(5000);
  assert.match(p.texto('txt_feedback'), /Sem resposta do servidor/);
  assert.ok(p.$('txt_feedback').classList.contains('erro'));
  assert.equal(p.$('btn_salvar').disabled, false); // dá para tentar de novo

  p.fb.gravacoes[0].resolve(); // a internet voltou
  await tick();
  assert.match(p.texto('txt_feedback'), /✅ Alcance de 1,50 m enviado/);
});

test('50 cliques em Salvar viram 1 gravação (falha Wendel)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ALCANCE, 1);
  p.mudarCampo('seekbar_alcance', 130);          // input + change => salva 1,30 m
  for (let i = 0; i < 50; i++) p.clicar('btn_salvar');
  assert.equal(p.fb.gravacoes.length, 1);
  p.fb.gravacoes[0].resolve();
  await tick();
  for (let i = 0; i < 50; i++) p.clicar('btn_salvar'); // valor igual ao do banco: não grava
  assert.equal(p.fb.gravacoes.length, 1);
  assert.match(p.texto('txt_feedback'), /já está salvo/);
});

test('mexer no controle durante um envio em andamento não faz rajada: o último valor é enviado depois', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ALCANCE, 1);
  p.mudarCampo('seekbar_alcance', 120);   // 1ª gravação, ainda sem resposta
  p.mudarCampo('seekbar_alcance', 140);   // o controle continua livre
  p.mudarCampo('seekbar_alcance', 160);
  assert.equal(p.fb.gravacoes.length, 1);
  p.fb.gravacoes[0].resolve();
  await tick();
  assert.equal(p.fb.gravacoes.length, 2);
  assert.equal(p.fb.gravacoes[1].dados.alcance_maximo, 1.6);
});

test('grava com update() no nó do usuário e só o alcance + timestamp', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ALCANCE, 1);
  p.clicar('.mode[data-value="1.50"]');
  const g = p.fb.gravacoes[0];
  assert.equal(g.caminho, 'configuracoes/usuario_id');
  assert.deepEqual(Object.keys(g.dados).sort(), ['alcance_maximo', 'timestamp']);
  assert.equal(g.dados.alcance_maximo, 1.5);
});

test('Perto/Médio salvos continuam selecionados e a barra não volta a 2,00 m (falhas Diego, IDs 26 e 27)', async () => {
  for (const [valor, rotulo] of [['1.00', 'Perto'], ['1.50', 'Médio']]) {
    const p = await abrir();
    p.fb.emitir(PATH_ALCANCE, 2.0);               // banco começa em 2,00 m
    assert.equal(p.$('seekbar_alcance').value, '200');
    p.clicar(`.mode[data-value="${valor}"]`);
    p.clicar('btn_salvar');                        // "salvar a configuração" depois do modo rápido
    p.fb.gravacoes.forEach((g) => g.resolve());    // o servidor confirma
    await tick();
    p.fb.emitir(PATH_ALCANCE, Number(valor));      // e o eco do banco chega com o valor salvo
    const botao = p.doc.querySelector(`.mode[data-value="${valor}"]`);
    assert.equal(botao.getAttribute('aria-pressed'), 'true', `${rotulo} perdeu a seleção`);
    assert.equal(Number(p.$('seekbar_alcance').value), Number(valor) * 100, `${rotulo}: a barra voltou a outro valor`);
    assert.match(p.texto('txt_alcance_atual'), new RegExp(valor.replace('.', ',')));
  }
});

test('botões ficam desligados até o login anônimo terminar (falha Yuki)', async () => {
  const p = await abrir({ loginFeito: false });
  assert.equal(p.$('btn_salvar').disabled, true);
  assert.equal(p.doc.querySelectorAll('.mode:disabled').length, 2);
  p.clicar('.mode[data-value="1.50"]');
  assert.equal(p.fb.gravacoes.length, 0);
  p.fb.login.resolve();
  await tick();
  assert.equal(p.$('btn_salvar').disabled, false);
  assert.equal(p.doc.querySelectorAll('.mode:disabled').length, 0);
});

test('se o login falhar o painel continua usável no simulador e mostra o erro', async () => {
  const p = await abrir({ loginFeito: false });
  p.fb.login.reject({ code: 'auth/network-request-failed' });
  await tick();
  assert.match(p.texto('txt_status_conexao'), /Erro de autenticação \(auth\/network-request-failed\)/);
  assert.equal(p.$('btn_salvar').disabled, false);
});

test('alteração não salva é sinalizada até salvar (falha Levi: salvamento do controle deslizante)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ALCANCE, 1);
  assert.equal(p.$('txt_pendente').hidden, true);
  p.mudarCampo('seekbar_alcance', 135, ['input']); // arrastando, ainda sem soltar
  assert.equal(p.$('txt_pendente').hidden, false);
  assert.match(p.texto('txt_pendente'), /Alteração não salva: 1,35 m/);
  p.$('seekbar_alcance').dispatchEvent(new p.window.Event('change', { bubbles: true })); // soltou o dedo
  p.fb.gravacoes[0].resolve();
  await tick();
  assert.equal(p.$('txt_pendente').hidden, true);
});

test('valor fora de 0,50–2,00 m (HTML adulterado no DevTools) é limitado antes de gravar (falha Lucas)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ALCANCE, 1);
  const seek = p.$('seekbar_alcance');
  seek.min = '0'; seek.max = '1000'; // adulterando o HTML
  p.mudarCampo('seekbar_alcance', 1000);
  assert.equal(p.fb.gravacoes[0].dados.alcance_maximo, 2);
  const botao = p.doc.querySelector('.mode');
  botao.dataset.value = '10';
  p.fb.gravacoes[0].resolve();
  await tick();
  p.clicar(botao);
  assert.ok(p.fb.gravacoes.length <= 1, 'já estava em 2,00 m: nada novo a gravar');
});

test('a vibração do celular pode ser desligada (falha Levi)', async () => {
  const p = await abrir();
  p.fb.emitir(PATH_ESTADO, p.estadoDoOculos({ ultima_distancia: 2, vibracao_atual: 'Nenhuma' }));
  p.fb.emitir(PATH_ESTADO, p.estadoDoOculos({ ultima_distancia: 0.9, vibracao_atual: 'Leve' }));
  assert.equal(p.vibracoes.length, 1);

  p.$('chk_vibrar').checked = false;
  p.$('chk_vibrar').dispatchEvent(new p.window.Event('change', { bubbles: true }));
  p.fb.emitir(PATH_ESTADO, p.estadoDoOculos({ ultima_distancia: 0.2, vibracao_atual: 'Forte' }));
  assert.equal(p.vibracoes.length, 1, 'com a caixa desmarcada não vibra');
  assert.equal(p.window.localStorage.getItem('vibrar_celular'), '0');
});

test('a escolha de não vibrar e a distância simulada sobrevivem ao F5 (falha B5-06)', async () => {
  const p = await abrir({ armazenamento: { vibrar_celular: '0', sim_distancia: '120' } });
  assert.equal(p.$('chk_vibrar').checked, false);
  assert.equal(p.$('sim_distance').value, '120');
  assert.match(p.texto('txt_distancia'), /1,20 m \(simulado\)/);
  p.mudarCampo('sim_distance', 45, ['input']);
  assert.equal(p.window.localStorage.getItem('sim_distancia'), '45');
});

test('sem Firebase o painel funciona como simulador e avisa', async () => {
  const p = await abrir({ comFirebase: false });
  assert.match(p.texto('txt_status_conexao'), /modo simulação/);
  p.clicar('btn_salvar');
  assert.match(p.texto('txt_feedback'), /salvo só neste navegador/);
});

test('contrato do HTML: rótulos, aria-live, CSP e nenhum script externo', () => {
  const dom = new JSDOM(fs.readFileSync(path.join(RAIZ, 'index.html'), 'utf8'));
  const doc = dom.window.document;
  for (const input of doc.querySelectorAll('input')) {
    assert.ok(input.labels && input.labels.length, `#${input.id} sem rótulo`);
  }
  assert.ok(doc.querySelectorAll('[aria-live]').length >= 2);
  const csp = doc.querySelector('meta[http-equiv="Content-Security-Policy"]');
  assert.ok(csp, 'falta a Política de Segurança de Conteúdo');
  assert.match(csp.content, /script-src 'self'/);
  assert.doesNotMatch(csp.content, /unsafe-inline|unsafe-eval/);
  for (const s of doc.querySelectorAll('script[src]')) {
    assert.doesNotMatch(s.getAttribute('src'), /^(https?:)?\/\//, `script externo: ${s.getAttribute('src')}`);
  }
  assert.equal(doc.querySelectorAll('script:not([src])').length, 0, 'script inline');
});
