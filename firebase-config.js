// Configuração pública do app Web do Firebase. Ela não é segredo: o que
// protege os dados são as regras em database.rules.json.
// (Fica em arquivo próprio para a página não precisar de script inline; assim a
// Política de Segurança de Conteúdo do index.html pode bloquear scripts inline.)
(function () {
  'use strict';
  var firebaseConfig = {
    apiKey: "AIzaSyBDA9Sao0jGoXUKqLYDLxNOUwrviUi5Z14",
    authDomain: "guiasense.firebaseapp.com",
    databaseURL: "https://guiasense-default-rtdb.firebaseio.com",
    projectId: "guiasense",
    storageBucket: "guiasense.firebasestorage.app",
    messagingSenderId: "658225888828",
    appId: "1:658225888828:android:d6908a013a9d94deb24d39"
  };
  if (typeof firebase !== 'undefined') firebase.initializeApp(firebaseConfig);
})();
