// Garante que os arquivos do Firebase em vendor/firebase não foram alterados
// (hashes em vendor/firebase/SHA384SUMS) e que o index.html só usa cópias locais.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');

const RAIZ = path.join(__dirname, '..');
const DIR = path.join(RAIZ, 'vendor', 'firebase');

test('vendor/firebase confere com o SHA384SUMS', () => {
  const linhas = fs.readFileSync(path.join(DIR, 'SHA384SUMS'), 'utf8').trim().split('\n');
  assert.ok(linhas.length >= 3);
  for (const linha of linhas) {
    const [hash, arquivo] = linha.split(/\s+/);
    const real = crypto.createHash('sha384').update(fs.readFileSync(path.join(DIR, arquivo))).digest('hex');
    assert.equal(real, hash, `${arquivo} foi alterado`);
  }
});

test('index.html carrega o Firebase de vendor/ e esses arquivos existem', () => {
  const html = fs.readFileSync(path.join(RAIZ, 'index.html'), 'utf8');
  const srcs = [...html.matchAll(/<script[^>]+src="([^"]+)"/g)].map((m) => m[1]);
  assert.ok(srcs.some((s) => s.startsWith('vendor/firebase/firebase-app-compat')));
  assert.ok(srcs.some((s) => s.startsWith('vendor/firebase/firebase-auth-compat')));
  assert.ok(srcs.some((s) => s.startsWith('vendor/firebase/firebase-database-compat')));
  for (const s of srcs) assert.ok(fs.existsSync(path.join(RAIZ, s)), `${s} não existe`);
  assert.doesNotMatch(html, /gstatic\.com/);
});
