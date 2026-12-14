// Imprime o SHA-384 (hex) de cada arquivo em vendor/firebase, no formato do SHA384SUMS.
// node scripts/gerar-sri.mjs
import { createHash } from 'node:crypto';
import { readFileSync, readdirSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const dir = fileURLToPath(new URL('../vendor/firebase/', import.meta.url));
for (const f of readdirSync(dir).filter((n) => n.endsWith('.js')).sort()) {
  console.log(`${createHash('sha384').update(readFileSync(dir + f)).digest('hex')}  ${f}`);
}
