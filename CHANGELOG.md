# Histórico de versões

## [Não lançada] — funcionamento offline

### Adicionado
- **Alerta sem internet:** o óculos transmite o nível de alerta direto para o celular por
  Bluetooth (BLE); o app gera a notificação e o relógio vibra mesmo sem Wi-Fi.
- Alcance cadastrado salvo na memória do óculos (vale offline e após reiniciar).
- Envio imediato do estado ao banco quando a internet volta.
- Tela do app ao vivo e ajuste do alcance por Bluetooth, sem internet.
- TalkBack: textos falados sem emojis, avisos de conexão anunciados, títulos navegáveis e
  alcance salvo sozinho ao ajustar o controle deslizante.
- Ícone próprio do app e das notificações.
- Ambiente de simulação `wokwi_offline` (firmware sem internet).
- Documentação: [Manual do usuário](docs/MANUAL-USUARIO.md) (com [versão ilustrada em PDF](docs/manual/Manual-GuiaSense.pdf)),
  [Implantação e manutenção](docs/IMPLANTACAO.md) e este histórico.

### Alterado
- Firmware: Wi-Fi, Firebase e portal passaram para uma tarefa separada; a medição e o alerta
  nunca esperam a rede. Sem rede salva, o óculos mede e alerta normalmente (antes ficava só
  no portal, sem ler o sensor).
- App: o serviço de alertas usa Bluetooth e Firebase em paralelo, sem alertas duplicados.
- Teste ponta a ponta do site via `http://localhost` (o login do Firebase não funciona em `file://`).

### Corrigido
- O óculos não alertava sem conexão com o Firebase.
- Alertas falsos com o caminho livre: leituras fantasmas do sensor agora são filtradas.
- Título do app sob a barra de status no Android 15+.
- Teste de interface travava na permissão de Bluetooth (Android 12+).

## Rodada de testes da turma (27 correções)
- Saúde do sensor (`sensor_ok`), aviso de óculos desconectado, portal com senha WPA2,
  Firebase JS local com SRI, regras do banco com validação de horário, CI.
  Detalhes em [docs/FALHAS-CORRIGIDAS.md](docs/FALHAS-CORRIGIDAS.md).

## Revisão da pré-banca (27/11/2026)
- Firmware em PlatformIO, regra de alerta 40 %/70 % unificada, app com alertas no relógio,
  painel web corrigido, regras do banco, testes em três linguagens e site no GitHub Pages do projeto.
