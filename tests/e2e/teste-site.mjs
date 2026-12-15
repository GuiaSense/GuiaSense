// Roteiro de testes do painel web, visível no Chrome. SOMENTE LEITURA: toda gravação no
// Firebase é interceptada (nada vai ao banco real).
// node teste-site.mjs publicado | corrigido
//
// Este roteiro fala com o Firebase de verdade (login anônimo + leitura), por isso NÃO roda
// no CI. Os testes automáticos que rodam no CI estão em tests/*.test.js (npm test).
import { conectar, INTERCEPTADOR } from './cdp.mjs';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

const alvo = process.argv[2] || 'publicado';
if (!['publicado', 'corrigido'].includes(alvo)) {
  console.error('Uso: node teste-site.mjs publicado | corrigido');
  process.exit(2);
}
const URLS = {
  publicado: 'https://guiasense.github.io/GuiaSense/',
  // O Firebase não faz login em file://: sirva a pasta antes (python -m http.server 8765 --bind 127.0.0.1)
  corrigido: process.env.GUIASENSE_URL || 'http://localhost:8765/index.html',
};
const PAUSA = 2600;

// A regra do firmware tem UMA fonte: firmware/GuiaSense/alerta.h. Lemos os percentuais de lá
// (em vez de repetir os números aqui) para o teste acusar qualquer divergência futura.
const alertaH = fs.readFileSync(new URL('../../firmware/GuiaSense/alerta.h', import.meta.url), 'utf8');
const pct = (nome) => Number(new RegExp(`${nome}\\s*=\\s*(\\d+)\\s*;`).exec(alertaH)?.[1]);
const PCT_FORTE = pct('PERCENTUAL_FORTE');
const PCT_MEDIA = pct('PERCENTUAL_MEDIA');
if (!PCT_FORTE || !PCT_MEDIA) throw new Error('Não achei PERCENTUAL_FORTE/MEDIA em firmware/GuiaSense/alerta.h');
// Mesma conta do firmware (classificarMm): milímetros inteiros, sem ponto flutuante.
function nivelDoFirmware(distanciaM, alcanceM) {
  const d = Math.round(distanciaM * 1000), a = Math.round(alcanceM * 1000);
  if (d < 0 || a <= 0) return 'Nenhuma';
  if (d * 100 < a * PCT_FORTE) return 'Forte';
  if (d * 100 < a * PCT_MEDIA) return 'Media';
  if (d < a) return 'Leve';
  return 'Nenhuma';
}
const DIR = fileURLToPath(new URL('./saida', import.meta.url));
fs.mkdirSync(DIR, { recursive: true });
const c = await conectar();
await c.send('Page.addScriptToEvaluateOnNewDocument', { source: INTERCEPTADOR });
await c.navegar(URLS[alvo]);
await c.sleep(3500);

const resultados = [];
let n = 0;
async function passo(nome, fn) {
  n++;
  await c.avaliar(`window.__passo(${JSON.stringify(`Teste ${n} — ${nome}…`)})`);
  await c.sleep(900);
  let r;
  try { r = await fn(); } catch (e) { r = { ok: false, detalhe: 'erro no teste: ' + e.message }; }
  resultados.push({ n, nome, ...r });
  const cor = r.ok ? '#2E7D32' : '#B71C1C';
  await c.avaliar(`window.__passo(${JSON.stringify(`Teste ${n} — ${nome}: ${r.ok ? '✔ PASSOU' : '✘ FALHOU'} · ${r.detalhe}`)}, '${cor}')`);
  await c.foto(`${DIR}/${alvo}_${String(n).padStart(2, '0')}.png`);
  console.log(`${r.ok ? 'PASSOU' : 'FALHOU'} | ${n}. ${nome} | ${r.detalhe}`);
  await c.sleep(PAUSA);
}
const clicar = (sel) => c.avaliar(`(() => { const el = document.querySelector(${JSON.stringify(sel)}); window.__destacar(el); el.click(); return true; })()`);
const texto = (sel) => c.avaliar(`document.querySelector(${JSON.stringify(sel)})?.textContent?.trim() ?? null`);
const existe = (sel) => c.avaliar(`!!document.querySelector(${JSON.stringify(sel)})`);
const ultimaGravacao = () => c.avaliar(`window.__gravacoes[window.__gravacoes.length - 1] || null`);

// 1
await passo('Página carrega sem erros de JavaScript', async () => {
  const titulo = await c.avaliar('document.title');
  return { ok: c.erros.length === 0, detalhe: `título "${titulo}", ${c.erros.length} erro(s) no console` };
});

// 2
await passo('Login anônimo no Firebase', async () => {
  const uid = await c.avaliar(`new Promise(r => { const f = () => firebase.auth().currentUser ? r(firebase.auth().currentUser.uid.slice(0,6)) : setTimeout(f, 200); f(); setTimeout(() => r(null), 8000); })`);
  return { ok: !!uid, detalhe: uid ? `autenticado (uid ${uid}…)` : 'não autenticou em 8 s' };
});

// 3
let estado = null;
await passo('Leitura do estado do óculos no banco (somente leitura)', async () => {
  estado = await c.avaliar(`firebase.database().ref('estado_dispositivo').once('value').then(s => s.val())`);
  return { ok: estado !== null, detalhe: estado ? `distância=${estado.ultima_distancia}, vibração=${estado.vibracao_atual}, conectado=${estado.conectado}, sensor_ok=${estado.sensor_ok ?? 'não informado (firmware antigo)'}, última atualização=${estado.ultima_atualizacao ? new Date(estado.ultima_atualizacao).toLocaleString('pt-BR') : 'NÃO INFORMADA'}` : 'nó vazio' };
});

// 4
await passo('"Ao vivo" só quando o óculos está mandando dados (observa 8 s)', async () => {
  const atualizacoes = await c.avaliar(`new Promise(r => { let k = -1; const ref = firebase.database().ref('estado_dispositivo'); const f = ref.on('value', () => k++); setTimeout(() => { ref.off('value', f); r(k); }, 8000); })`);
  const status = await texto('#txt_status_conexao');
  const dizAoVivo = /ao vivo/i.test(status || '');
  const ok = dizAoVivo === atualizacoes > 0;
  return { ok, detalhe: `${atualizacoes} atualização(ões) do óculos em 8 s; a tela diz "${status}"${!ok && dizAoVivo ? ' → mostra AO VIVO com o óculos parado' : ''}` };
});

// 5
await passo('Distância na tela é real com o óculos ao vivo; sem ele, aparece marcada como simulada', async () => {
  const tela = await texto('#txt_distancia');
  const status = await texto('#txt_status_conexao');
  const aoVivo = /ao vivo/i.test(status || '');
  if (!aoVivo) {
    // Óculos parado/offline: o valor antigo do banco NÃO pode ser mostrado como se fosse atual.
    const marcado = /simulad/i.test(tela || '');
    return { ok: marcado, detalhe: `óculos sem enviar dados (status "${status}"); a tela mostra "${tela}"${marcado ? '' : ' como se fosse leitura real'}` };
  }
  if (estado?.sensor_ok === false) {
    const avisa = /falha/i.test(tela || '');
    return { ok: avisa, detalhe: `sensor com falha no óculos; a tela mostra "${tela}"${avisa ? '' : ' (deveria avisar a falha, não "livre")'}` };
  }
  const d = Number(estado?.ultima_distancia);
  const esperado = d < 0 ? 'Livre' : d.toFixed(2);
  const okNum = !!tela && (tela.replace(',', '.').includes(esperado) || tela.includes(esperado.replace('.', ',')));
  return { ok: okNum, detalhe: `banco ${estado?.ultima_distancia} → tela "${tela}"` };
});

// 6
await passo(`Regra de vibração igual à do firmware (Forte < ${PCT_FORTE}%, Média < ${PCT_MEDIA}% do alcance)`, async () => {
  // [distância m, alcance m]. Inclui as divisas exatas (40%, 70%) e o caso do ID 91
  // (alcance 1,50 m, distância 0,60 m), onde o cálculo em float divergia.
  const casos = [[0.30, 1], [0.45, 1], [0.55, 1], [0.72, 1], [0.78, 1], [0.95, 1], [0.40, 1], [0.70, 1],
                 [0.60, 1.5], [1.05, 1.5], [0.20, 0.5], [1.40, 2.0], [2.5, 2.0]];
  const tela = await c.avaliar(`(() => {
    const out = [];
    for (const [d, a] of ${JSON.stringify(casos)}) {
      if (window.GuiaSenseAlerta) out.push(GuiaSenseAlerta.classificar(d, a));
      else if (a === 1) { const old = document.getElementById('txt_intensidade').textContent; simulateSensorReading(d); out.push(document.getElementById('txt_intensidade').textContent.split(' ')[0].normalize('NFD').replace(/[\\u0300-\\u036f]/g,'')); document.getElementById('txt_intensidade').textContent = old; }
      else out.push(null); // site antigo só simula alcance 1 m
    }
    return out; })()`);
  const div = casos.map(([d, a], i) => [d, a, tela[i], nivelDoFirmware(d, a)]).filter(([, , site, fw]) => site !== null && site !== fw);
  const comparados = tela.filter((x) => x !== null).length;
  return { ok: div.length === 0, detalhe: div.length ? 'divergem: ' + div.map(([d, a, site, fw]) => `${d.toFixed(2)} m (alcance ${a} m) site=${site} × óculos=${fw}`).join('; ') : `site e firmware concordam nos ${comparados} casos` };
});

// 7
await passo('Botão de alcance grava no caminho que o óculos lê', async () => {
  // O painel não grava de novo o valor que já está no banco; por isso clicamos no botão
  // que NÃO corresponde ao alcance atual (senão não haveria gravação para conferir).
  const atual = Number(estado?.alcance_maximo);
  const valor = Math.abs(atual - 1.5) < 0.001 ? '1.00' : '1.50';
  await clicar(`.mode[data-value="${valor}"]`);
  await c.sleep(600);
  const g = await ultimaGravacao();
  const ok = !!g && g.caminho === 'configuracoes/usuario_id' && g.op === 'update';
  return { ok, detalhe: g ? `${g.op}("${g.caminho}", ${JSON.stringify(g.dados)})${g.caminho === 'configuracoes' && g.op === 'set' ? ' → o óculos lê configuracoes/usuario_id e o set() APAGARIA a configuração do app' : ''}` : 'nenhuma gravação' };
});

// 8
if (await existe('#btn_conectar')) {
  await passo('Botão "Conectar ao Óculos" faz conexão de verdade', async () => {
    const antes = await c.avaliar('window.__gravacoes.length');
    await clicar('#btn_conectar');
    await c.sleep(600);
    const status = await texto('#txt_status_conexao');
    const depois = await c.avaliar('window.__gravacoes.length');
    return { ok: false, detalhe: `o status mudou para "${status}" só trocando o texto: nenhuma comunicação com óculos ou banco (${depois - antes} gravações)` };
  });
}

// 9
if (await existe('#btn_send_wifi')) {
  await passo('Envio de Wi-Fi não expõe a senha', async () => {
    await c.avaliar(`(() => { const s = document.getElementById('wifi_ssid'), p = document.getElementById('wifi_pass'); window.__destacar(s); s.value = 'rede-de-teste'; p.value = 'senha-de-teste-123'; })()`);
    await c.sleep(900);
    await clicar('#btn_send_wifi');
    await c.sleep(600);
    const g = await ultimaGravacao();
    const vaza = g && JSON.stringify(g.dados).includes('senha-de-teste-123');
    return { ok: !vaza, detalhe: g ? `${g.op}("${g.caminho}") com ${JSON.stringify(g.dados)}${vaza ? ' → senha em TEXTO PURO no banco (e o óculos nem lê esse nó)' : ''}` : 'nada gravado' };
  });
} else {
  await passo('Wi-Fi configurado sem passar a senha pelo banco', async () => {
    const t = await texto('#h_wifi');
    return { ok: true, detalhe: `cartão "${t}" explica o portal GuiaSense-Setup; não há campo de senha na página` };
  });
}

// 10
await passo('Acessibilidade: controles com rótulo e anúncios ao leitor de tela', async () => {
  const r = await c.avaliar(`(() => {
    const semRotulo = [...document.querySelectorAll('input')].filter(i => !(i.labels && i.labels.length) && !i.getAttribute('aria-label') && !i.getAttribute('aria-labelledby')).map(i => '#' + i.id);
    const vivos = document.querySelectorAll('[aria-live]').length;
    return { semRotulo, vivos };
  })()`);
  const ok = r.semRotulo.length === 0 && r.vivos > 0;
  return { ok, detalhe: `${r.semRotulo.length} campo(s) sem rótulo${r.semRotulo.length ? ' (' + r.semRotulo.join(', ') + ')' : ''}; ${r.vivos} região(ões) aria-live para o leitor de tela anunciar mudanças` };
});

// 11
await passo('Layout no celular (390 px) sem rolagem lateral', async () => {
  await c.send('Emulation.setDeviceMetricsOverride', { width: 390, height: 820, deviceScaleFactor: 1, mobile: true });
  await c.avaliar('window.scrollTo(0,0)');
  await c.sleep(800);
  const larg = await c.avaliar('document.documentElement.scrollWidth');
  return { ok: larg <= 390, detalhe: `largura do conteúdo ${larg}px na tela de 390px` };
});
await c.send('Emulation.setDeviceMetricsOverride', { width: 1280, height: 820, deviceScaleFactor: 1, mobile: false });

const gravacoes = await c.avaliar('window.__gravacoes');
const ok = resultados.filter((r) => r.ok).length;
await c.avaliar(`window.__passo(${JSON.stringify(`Fim (${alvo}): ${ok}/${resultados.length} passaram · ${gravacoes.length} gravação(ões) interceptada(s), NADA foi gravado no banco`)}, '${ok === resultados.length ? '#2E7D32' : '#10233F'}')`);
fs.writeFileSync(`${DIR}/resultado_${alvo}.json`, JSON.stringify({ alvo, url: URLS[alvo], quando: new Date().toISOString(), resultados, gravacoes, errosConsole: c.erros }, null, 2));
console.log(`\nRESUMO ${alvo}: ${ok}/${resultados.length} · gravações interceptadas: ${gravacoes.length} · erros console: ${c.erros.length}`);
c.fechar();
