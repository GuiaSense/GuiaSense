// Defesa contra "clickjacking": se este painel for aberto dentro de OUTRO site
// (iframe), esconde a página e tenta abrir ela sozinha na janela principal.
// O GitHub Pages não deixa configurar o cabeçalho X-Frame-Options/CSP
// "frame-ancestors" e o <meta> CSP não suporta essa diretiva — por isso este script.
(function () {
  'use strict';
  if (window.top === window.self) return;
  document.documentElement.style.display = 'none';
  try { window.top.location.replace(window.self.location.href); } catch (e) { /* iframe com sandbox: a página já está escondida */ }
})();
