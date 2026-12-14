# Testes

A regra de alerta existe em três linguagens; cada uma tem os **mesmos casos de teste**
(limites de 40 % e 70 %, divisas exatas em milímetros, escala com o alcance, "sem obstáculo", textos do contrato).
Além disso, o firmware (`alerta.h`), o app (`AlertaVibracao.kt`) e o site (`alerta.js`) foram comparados em
**1,5 milhão de combinações** de alcance (0,50–2,00 m, passo de 5 mm) × distância (0–2,5 m, passo de 1 mm), nas versões em
milímetros e em metros: o resultado dos três é idêntico.

| Camada | Arquivo | Comando |
|---|---|---|
| Firmware (C++) | [firmware/test/test_alerta/test_main.cpp](../firmware/test/test_alerta/test_main.cpp) | `cd firmware && pio test -e native` |
| App (Kotlin) | [AlertaVibracaoTest.kt](../GuiaSense.app/app/src/test/java/com/guiasense/dehjp/AlertaVibracaoTest.kt) | `cd GuiaSense.app && ./gradlew testDebugUnitTest` |
| App (Kotlin) | [DecisorAlertaTest.kt](../GuiaSense.app/app/src/test/java/com/guiasense/dehjp/DecisorAlertaTest.kt) | (idem) — repetição do alerta, nível que piora, perda de sinal |
| Web (JS) — regra | [tests/alerta.test.js](../tests/alerta.test.js) | `npm test` |
| Web (JS) — painel | [tests/painel.test.js](../tests/painel.test.js) | `npm test` (jsdom, com Firebase e relógio falsos) |
| Web — regras do banco | [tests/regras.test.js](../tests/regras.test.js) | `npm test` (confere a estrutura de `database.rules.json`) |
| Web — SDK local | [tests/vendor.test.js](../tests/vendor.test.js) | `npm test` (SDK do Firebase íntegro e nenhum script externo) |

Os testes do site precisam de `npm install` uma vez (instala o `jsdom`). **Use `npm test`** (= `node --test tests/*.test.js`):
o comando antigo `node --test tests/` falha no Node 22, que trata a pasta como módulo.

`pio test -e native` precisa de um `g++` no PATH (no Windows: MinGW/WinLibs em pasta **sem espaços**).

O **CI do GitHub** ([github_actions.yml](../.github/workflows/github_actions.yml)) roda, a cada envio: `npm test` (site), `pio test -e native` (firmware) e `./gradlew testDebugUnitTest` (app). Os testes de interface do Android (Espresso) e o roteiro ponta a ponta abaixo precisam de emulador/Chrome e Firebase real, por isso ficam fora do CI.

## Testes ponta a ponta do painel web (Chrome real)

[tests/e2e/teste-site.mjs](../tests/e2e/teste-site.mjs) abre um Chrome visível e executa 10–11 testes com o
**Firebase real** (login e leituras ao vivo). Toda **gravação é interceptada** antes de sair do navegador e só
registrada: o teste nunca altera o banco. Uma faixa na página mostra cada passo.

```bash
"C:/Program Files/Google/Chrome/Application/chrome.exe" --remote-debugging-port=9333 --user-data-dir=%TEMP%/chrome-teste
node tests/e2e/teste-site.mjs publicado    # https://guiasense.github.io/GuiaSense/
python -m http.server 8765 --bind 127.0.0.1   # em outro terminal, na raiz do projeto
node tests/e2e/teste-site.mjs corrigido    # index.html deste repositório, via http://localhost:8765
```

O roteiro compara a regra do site com a de `firmware/GuiaSense/alerta.h` (lê os percentuais direto do arquivo), usa casos nas divisas exatas (40 %, 70 %, alcance 1,50 m × 0,60 m) e entende que, com o óculos desligado, a tela deve mostrar a leitura **"(simulado)"** em vez da última leitura do banco.

**Resultado em 27/11/2026**

| # | Teste | Site antigo | Corrigido |
|---|---|---|---|
| 1 | Carrega sem erros de JS | ✔ | ✔ |
| 2 | Login anônimo no Firebase | ✔ | ✔ |
| 3 | Lê o estado do óculos | ✔ | ✔ |
| 4 | "Ao vivo" só com dados chegando | ✘ diz "Ao Vivo" com 0 atualizações em 8 s | ✔ "offline" |
| 5 | Distância real ou marcada como simulada | ✘ mostra 1,00 m sem dado no banco | ✔ "1,00 m (simulado)" |
| 6 | Mesma regra do firmware | ✘ 0,45 m: site Média × óculos Forte | ✔ (com o firmware corrigido) |
| 7 | "Médio" grava onde o óculos lê | ✘ `set("configuracoes")` apaga `usuario_id` | ✔ `update("configuracoes/usuario_id")` |
| 8 | Botão "Conectar" real | ✘ só troca o texto | — (removido) |
| 9 | Wi-Fi sem expor senha | ✘ senha em texto puro em `credenciais_wifi` | ✔ portal no óculos |
| 10 | Acessibilidade (rótulos, aria-live) | ✘ 2 campos sem rótulo, 0 aria-live | ✔ |
| 11 | Celular 390 px sem rolagem lateral | ✔ | ✔ |
| | **Total** | **4/11** | **10/10** |

**Achados no banco real (só leitura):** `configuracoes` contém apenas `{alcance_maximo: 1.02}`; o nó
`configuracoes/usuario_id`, que o óculos lê, **não existe mais** (apagado pelo `set()` do site publicado), então o
óculos usa sempre 1,00 m. `estado_dispositivo` só tem `conectado: true`, sem distância nem horário.

**O site publicado não é o código deste repositório:** é uma versão mais nova que existe só em
`edineysantos/GuiaSense_N.Ediney` (site antigo; agora o oficial é https://guiasense.github.io/GuiaSense/) e lê `configuracoes/alcance_maximo`, um caminho que nem o óculos nem o app usam.

## Testes de interface (Android, Espresso)

| Arquivo | O que verifica |
|---|---|
| [MainActivityUiTest.kt](../GuiaSense.app/app/src/androidTest/java/com/guiasense/dehjp/MainActivityUiTest.kt) | Modos Perto/Médio, SeekBar (limites 0,50–2,00 m), textos das faixas, estado online/offline/sem obstáculo, botão que inicia e para o serviço de alertas |
| [AcessibilidadeTest.kt](../GuiaSense.app/app/src/androidTest/java/com/guiasense/dehjp/AcessibilidadeTest.kt) | Accessibility Test Framework do Google: contraste, tamanho de toque, rótulos para o TalkBack |

**Resultado (27/11/2026, emulador Android 11):** 12/12 ✔. Na primeira execução encontraram duas falhas reais (#24 e #25 em [FALHAS-CORRIGIDAS.md](FALHAS-CORRIGIDAS.md)).

Os testes rodam com `AppConfig.firebaseHabilitado = false`: **não gravam no banco real** (senão
mudariam o alcance do óculos). O estado do óculos é simulado com `MainActivity.aplicarEstado()`.

```bash
cd GuiaSense.app
./gradlew connectedDebugAndroidTest      # com um emulador ou celular conectado
```

**PC com pouca RAM (8 GB):** AVD `GuiaSense_API30_1GB` (Android 11, Google APIs x86_64, `hw.ramSize=1024`). O emulador impõe no mínimo 2 GB para essa imagem, mas aloca aos poucos. No Windows/AMD é preciso o *Android Emulator Hypervisor Driver* (AEHD).
Para economizar memória, compile antes (`./gradlew assembleDebug assembleDebugAndroidTest`),
feche o Android Studio/Gradle e rode só pelo adb:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w com.guiasense.dehjp.test/androidx.test.runner.AndroidJUnitRunner
```

## Compilação

| Alvo | Comando |
|---|---|
| ESP32-C3 real | `cd firmware && pio run -e esp32c3` |
| Simulação Wokwi | `cd firmware && pio run -e wokwi` |
| APK debug | `cd GuiaSense.app && ./gradlew assembleDebug` |

## Roteiro de teste manual (integração)

| # | Passo | Esperado |
|---|---|---|
| 1 | Ligar o óculos (ou a simulação Wokwi) | Serial: `Firebase: ok`; web mostra "Óculos conectado (ao vivo)" |
| 2 | No app, tocar em **Iniciar alertas no relógio** | Notificação fixa "GuiaSense monitorando" |
| 3 | Aproximar a mão a ~0,8 m (alcance 1 m) | Relógio: 1 pulso (Leve) |
| 4 | Aproximar a ~0,5 m | 2 pulsos (Média), repete a cada 3 s |
| 5 | Aproximar a ~0,2 m | 3 pulsos longos (Forte) |
| 6 | Afastar tudo | Notificação de alerta some |
| 7 | Mudar para **Médio (1,50 m)** na web | Serial: `Alcance alterado: 1.00 m -> 1.50 m`; app atualiza sozinho |
| 8 | Gerar um alerta Forte e desligar o óculos | Em ~5 s web/app mostram "offline"; a distância some da tela (`---`); a notificação do app vira "óculos desconectado" e vibra com padrão próprio; nenhum alerta com dado velho |
| 9 | Ligar o óculos longe do Wi-Fi salvo | Aparece a rede `GuiaSense-Setup` (com senha `PORTAL_SENHA`); após 3 min reinicia |
| 10 | Com o óculos ligado, soltar o fio do sensor (SDA/SCL) por alguns segundos | Em ~2 s a web mostra "Sensor com falha" (nunca "Livre") e o app vibra o aviso de sensor; ao religar, volta ao normal sozinho |
| 11 | No app, tocar em **Garantir alertas com a tela apagada** | Pede para ignorar a otimização de bateria e abre o acesso a "Não perturbe"; sem isso o Android pode atrasar os alertas |

## Funcionamento offline (Bluetooth)

| Teste | Onde | O que prova |
|---|---|---|
| `test_pacote_ble` | firmware (`pio test -e native`) | pacote Bluetooth montado byte a byte |
| `ProtocoloBleTest` (4 casos) | app (`./gradlew testDebugUnitTest`) | mesmos vetores decodificados no app; pacote inválido nunca vira alerta |
| Simulação `wokwi_offline` | Wokwi | sem rede nenhuma, o log segue mostrando `Alerta: Leve/Media/Forte` ao girar o potenciômetro |
| Simulação `wokwi` | Wokwi + site | ao conectar, o estado chega ao banco e o site fica "ao vivo" |

O Bluetooth real (óculos ↔ celular) só pode ser testado com a placa e um celular: o Wokwi
e o emulador Android não simulam BLE. Roteiro em [IMPLANTACAO.md](IMPLANTACAO.md#5-verificação-final-checklist).
