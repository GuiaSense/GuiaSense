# Firebase JS SDK (cópia local)

Arquivos `firebase-*-compat.js` da versão **13.5.0** do pacote npm
[`firebase`](https://www.npmjs.com/package/firebase) (licença Apache-2.0), na API
"compat" (a mesma `firebase.auth()` / `firebase.database()` que o painel já usa).

Por que local e não do CDN: a página não depende de um servidor de terceiros para
carregar código (não há mais script externo sem `integrity`), o conteúdo é fixo e a
Política de Segurança de Conteúdo do `index.html` pode liberar só `'self'` para scripts.
Os hashes SHA-384 de cada arquivo estão em `SHA384SUMS` e são conferidos por
`tests/vendor.test.js`, para um arquivo alterado por engano não passar despercebido.
(`integrity=` no `<script>` não é usado: não funciona ao abrir o `index.html` direto do disco, `file://`.)

Para atualizar:

```bash
npm pack firebase@<versão>      # baixa o .tgz
tar -xzf firebase-<versão>.tgz package/firebase-app-compat.js package/firebase-auth-compat.js package/firebase-database-compat.js
cp package/firebase-*-compat.js vendor/firebase/
node scripts/gerar-sri.mjs      # imprime os novos hashes: atualize o SHA384SUMS
node --test tests/*.test.js
```
