// Confere a ESTRUTURA do database.rules.json (não executa as regras: isso exigiria o
// emulador do Firebase). Serve para não perder, numa edição futura, as validações que
// impedem dado inválido/forjado no banco. Rode: npm test
'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const regras = JSON.parse(
  fs.readFileSync(path.join(__dirname, '..', 'database.rules.json'), 'utf8')
).rules;

test('raiz fechada: sem leitura/escrita por padrão', () => {
  assert.equal(regras['.read'], false);
  assert.equal(regras['.write'], false);
});

test('só usuário autenticado lê/escreve configuracoes e estado_dispositivo', () => {
  const cfg = regras.configuracoes.usuario_id;
  const est = regras.estado_dispositivo;
  for (const no of [cfg, est]) {
    assert.equal(no['.read'], 'auth != null');
    assert.equal(no['.write'], 'auth != null');
  }
});

test('campos desconhecidos são rejeitados em ambos os nós', () => {
  assert.equal(regras.configuracoes.usuario_id.$outro['.validate'], false);
  assert.equal(regras.estado_dispositivo.$outro['.validate'], false);
});

test('alcance_maximo é validado entre 0,5 e 2,0 em configuração e em estado', () => {
  for (const no of [regras.configuracoes.usuario_id, regras.estado_dispositivo]) {
    const v = no.alcance_maximo['.validate'];
    assert.match(v, /isNumber\(\)/);
    assert.match(v, />= 0\.5/);
    assert.match(v, /<= 2\.0/);
  }
});

test('sensor_ok (aviso de sensor com falha) é booleano', () => {
  assert.match(regras.estado_dispositivo.sensor_ok['.validate'], /isBoolean\(\)/);
});

test('horários não podem estar no futuro (estado "ao vivo" forjado)', () => {
  assert.match(regras.estado_dispositivo.ultima_atualizacao['.validate'], /<= now/);
  assert.match(regras.configuracoes.usuario_id.timestamp['.validate'], /<= now/);
});

test('vibracao_atual só aceita os quatro níveis do contrato', () => {
  const v = regras.estado_dispositivo.vibracao_atual['.validate'];
  assert.match(v, /Nenhuma\|Leve\|Media\|Forte/);
});

test('todo campo do estado tem validação', () => {
  const campos = ['ultima_distancia', 'vibracao_atual', 'alcance_maximo', 'conectado', 'sensor_ok', 'ultima_atualizacao'];
  for (const c of campos) assert.ok(regras.estado_dispositivo[c]?.['.validate'], `falta validação de ${c}`);
});
