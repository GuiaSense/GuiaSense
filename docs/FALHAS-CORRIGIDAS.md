# Falhas encontradas e corrigidas

Análise feita em 27/11/2026 sobre o commit `a2877ec` (falhas 24–25 encontradas depois, pelos testes de interface). Severidade: 🔴 crítica (quebra a
função principal) · 🟠 alta · 🟡 média · ⚪ baixa.

## Integração entre as camadas

| # | Sev. | Falha | Efeito | Correção |
|---|---|---|---|---|
| 1 | 🔴 | A web gravava em `configuracoes` com `set()`; o óculos lê `configuracoes/usuario_id/alcance_maximo` | Alcance definido pela web **nunca chegava** ao óculos e ainda **apagava** a configuração salva pelo app | Web passou a usar `update()` em `configuracoes/usuario_id` |
| 2 | 🔴 | Firmware só aceitava o alcance se o tipo fosse `double`/`float`; o Firebase grava `1.0` como inteiro `1` | Modos **Perto (1,00 m)** e **2,00 m** eram ignorados pelo óculos | `getFloat` aceita int/float/double; valor limitado a 0,5–2,0 m |
| 3 | 🔴 | O app Android não lia nada do Firebase (`simulateSensorReading` nunca era chamada) e não gerava notificação | O app não mostrava o sensor nem tinha como vibrar o relógio | `MonitorService` (serviço em 1º plano) + notificações com vibração por nível; tela lê o estado ao vivo |
| 4 | 🟠 | Regras de vibração diferentes: firmware 50 %/75 %, app/web 40 %/70 % e faixas fixas por modo | A tela dizia uma coisa e o óculos fazia outra | Regra única 40 %/70 % em `alerta.h`, `AlertaVibracao.kt` e `alerta.js`, com os mesmos testes |
| 5 | 🟠 | `conectado: true` nunca voltava a `false` | Web mostrava "Conectado" com o óculos desligado | Firmware grava `ultima_atualizacao` (hora do servidor); app/web consideram offline após 5 s sem sinal |
| 6 | 🟡 | Sem obstáculo o firmware enviava `999`, e a web "adivinhava" cm × m (`> 20 → ÷100`) | Exibia 9,99 m | Valor `-1` = sem obstáculo, exibido como "Livre" |

## Firmware (ESP32-C3)

| # | Sev. | Falha | Correção |
|---|---|---|---|
| 7 | 🟠 | Estado enviado só 1×/s, em 2 requisições separadas | Envio **imediato quando o nível muda** (mín. 150 ms) + heartbeat 1 s, numa única requisição atômica (`updateNodeSilent`) |
| 8 | 🟠 | VL53L0X no modo padrão (~1,2 m), mas o app permite até 2,00 m | Modo longo alcance (exemplo oficial Pololu) + leitura contínua |
| 9 | 🟠 | Sem Wi-Fi o código seguia para o Firebase mesmo no portal de configuração | Firebase só inicia com Wi-Fi conectado |
| 10 | 🟡 | Se o roteador caísse no boot, ficava no portal para sempre | Portal reinicia após 3 min quando há rede salva |
| 11 | 🟡 | Falha no sensor → `while(1);` (trava sem aviso) | 3 tentativas e mensagem de diagnóstico; depois (rodada beta, ID 92) o óculos deixou de reiniciar e passou a avisar `sensor_ok: false` — ver seção abaixo |
| 12 | 🟡 | Senha do Wi-Fi e chave do Firebase escritas no código público | Movidas para `secrets.h` (fora do Git); exemplo em `secrets.example.h` |
| 13 | ⚪ | Login anônimo sem esperar o token (escritas iniciais falhavam) | `tokenStatusCallback` + envio só quando `Firebase.ready()` |

## App Android

| # | Sev. | Falha | Correção |
|---|---|---|---|
| 14 | 🟠 | App sem login no Firebase: com regras seguras, toda escrita falharia | Login anônimo (`firebase-auth`) |
| 15 | 🟡 | Texto com `&lt;` literal na tela ("• &lt; 0,60m") | Textos gerados em `AlertaVibracao.textoFaixas` |
| 16 | 🟡 | Escolher "Perto/Médio" mudava o SeekBar, que chamava `clearCheck()` e desmarcava o modo (e mostrava "Modo Médio selecionado" errado) | SeekBar só reage a toque do usuário (`fromUser`) |
| 17 | 🟡 | SeekBar começava em 0 (alcance 0 m → divisão por zero na barra) | `android:min="50"` + `limitarAlcance` |
| 18 | ⚪ | App sempre abria em 1,00 m, ignorando o valor salvo | Lê e acompanha `configuracoes/usuario_id/alcance_maximo` |
| 19 | ⚪ | Mensagens de feedback sumiam antes do tempo (timers acumulados) | Timer único |
| 24 | 🟠 | Os RadioButtons ficavam dentro de cartões, fora do controle do `RadioGroup`: tocar em **Médio** marcava o botão mas não mudava o alcance, e os dois modos ficavam marcados (achado pelos testes de interface) | Toque tratado em cada botão; exclusão mútua no código |
| 25 | 🟠 | Acessibilidade: o controle de alcance não tinha rótulo; o TalkBack lia só "barra de busca, 33%" (achado pelo Accessibility Test Framework) | Rótulo "Alcance máximo de detecção" e valor falado em metros |

## Web

| # | Sev. | Falha | Correção |
|---|---|---|---|
| 20 | 🟠 | Cartão "Conectar via Wi-Fi" gravava **SSID e senha em texto puro** no banco (`credenciais_wifi`), que o óculos nem lia | Removido; substituído pelas instruções do portal `GuiaSense-Setup` |
| 21 | 🟡 | Botão "Conectar ao Óculos" só trocava o texto (falso) | Indicador real de conexão (online/offline/último sinal) |
| 22 | ⚪ | Barra crescia com a distância (cheia = longe) | Cheia = perto, com cor por nível |
| 23 | ⚪ | Acessibilidade: sem `aria-live`, foco, `label` | Leitores de tela anunciam status e intensidade |

## Achados pelos testes ponta a ponta do site (27/11/2026)

| # | Sev. | Falha | Correção |
|---|---|---|---|
| 26 | 🟡 | Com o óculos offline, a distância do controle de simulação aparecia como leitura real | Marcada como "(simulado)" |
| 27 | 🟠 | O site publicado (GitHub Pages) roda um código diferente deste repositório e lê `configuracoes/alcance_maximo`, caminho que ninguém mais usa | Publicar a versão corrigida (ver pendências) |

## Rodada de testes beta — 4 grupos, 43 falhas (planilha `GUIASENSE - TESTES CONSOLIDADOS`)

Os "IDs" abaixo são os da aba *Itens Reportados* da planilha. Cada correção tem teste automático que a reproduz
(site: `npm test`; firmware: `pio test -e native`; app: `./gradlew testDebugUnitTest`).

### Corrigidas no código

| IDs | Sev. | Falha | Correção | Onde |
|---|---|---|---|---|
| 92 | 🔴 | Sensor sem responder (fio solto) virava "sem obstáculo": o óculos dizia "caminho livre" e ninguém era avisado | Firmware conta timeouts seguidos; 3 seguidos → `sensor_ok: false` (e tenta religar o sensor a cada 5 s). Web mostra "Sensor com falha"; app vibra um aviso próprio (nunca "livre"). Regras do banco aceitam `sensor_ok` | `alerta.h`, `GuiaSense.ino`, `script.js`, `MonitorService.kt`, `database.rules.json` |
| 93 | 🔴 | App só vibrava o Forte 3 s depois de um Leve (limite de repetição); e a notificação seguia "Conectado" se o óculos desligasse (só reavaliava com dado novo) | `DecisorAlerta`: nível mais grave ignora o intervalo mínimo e o último nível só muda quando o alerta é emitido; temporizador de 1 s reavalia mesmo sem dado | `AlertaVibracao.kt`, `MonitorService.kt` |
| 87, 111, 128, 159, 172 (e a observação do 112) | 🟠 | Com o óculos offline a tela/notificação seguia mostrando a última distância e "Forte" como se fosse atual | Web: ao perder o sinal a leitura antiga sai e a tela vira o simulador, marcado "(simulado)". App: notificação "óculos desconectado" com vibração própria; tela mostra `---` | `script.js`, `MainActivity.kt`, `MonitorService.kt` |
| 79 | 🔴 | Estado com `ultima_atualizacao` uma hora no futuro deixava o painel "ao vivo" para sempre | `estaOnline` (web e app) rejeita horário além de 2 s no futuro; regras do banco exigem `<= now`. (A parte "qualquer um escreve" está em *Limitações*) | `alerta.js`, `AlertaVibracao.kt`, `database.rules.json` |
| 91 | ⚪ | 14 divergências na divisa entre níveis (ex.: alcance 1,50 m e 0,60 m: "Média" no óculos, "Forte" no site) | Os três códigos comparam **milímetros inteiros**. Conferido em 1,5 milhão de combinações: idêntico | `alerta.h`, `alerta.js`, `AlertaVibracao.kt` |
| 33, 88, 136, 171 | 🟠 | Perto/Médio (e o alcance que chega do banco) não recalculavam a intensidade e a barra com o óculos offline | `aplicarAlcanceNaTela` sempre redesenha a leitura | `script.js` |
| 26, 27 | 🟡 | Depois de salvar, Perto/Médio perdiam a seleção e a barra ia para 2,00 m | Teste reproduz o fluxo (botão → salvar → eco do banco) e passa a garantir que a seleção e a barra ficam no valor salvo | `script.js`, `tests/painel.test.js` |
| 60 | 🟡 | Distância simulada não sobrevivia ao F5 | Guardada no navegador (`sim_distancia`) | `script.js` |
| 86 | 🟠 | Salvar sem internet: nenhuma mensagem, a tela mostrava 1,50 m como se tivesse dado certo | "Salvando…"; após 5 s sem resposta: "Sem resposta do servidor… o óculos ainda não recebeu"; confirma quando a resposta chega | `script.js` |
| 89 | ⚪ | 50 cliques em Salvar = 50 gravações iguais | Botão desligado durante o envio, não grava valor igual ao do banco, e mexer no controle durante o envio manda só o último valor depois | `script.js` |
| 121 | 🟡 | Controle deslizante: o `change` pode não disparar em alguns gestos no celular e o botão Salvar ficava redundante | "Alteração não salva: …" aparece até a confirmação do banco; o Salvar sempre reenvia | `script.js`, `index.html` |
| 115 | ⚪ | Botões ativos antes do fim do login anônimo (erro de permissão) | Controles desligados até o login concluir; se o login falhar, o painel segue como simulador e mostra o erro | `script.js` |
| 122 | ⚪ | O celular do acompanhante vibrava a cada mudança de distância, sem como desligar | Caixa "Vibrar este celular…", lembrada no navegador | `script.js`, `index.html` |
| 18 | 🟡 | Limites do controle (min/max) alterados no DevTools eram aceitos | O valor é limitado a 0,50–2,00 m antes de gravar; as regras do banco também rejeitam (ver 103 em *Ações manuais*) | `script.js`, `database.rules.json` |
| 95, 112 | 🟠 | Contraste abaixo de WCAG AA (2,78:1 no Salvar e na confirmação) e alvos de toque < 48 px; acessibilidade do app | Web: `--success:#2E7D32`, `--muted:#666`, `--aviso`, `min-height:48px`. App: cores com contraste ≥ 4,5:1, acentos corrigidos nos textos, botões ≥ 48 dp | `styles.css`, `activity_main.xml`, `colors.xml` |
| 82, 108 | 🟡 | Painel abria dentro de outro site (clickjacking), sem CSP; SDK do Firebase 8.10.1 (legado) sem verificação de integridade | CSP por `<meta>` (só o próprio site e o Firebase); `anti-iframe.js` esconde a página se embutida; SDK 13.5.0 copiado para `vendor/firebase/` com `SHA384SUMS` conferido em teste. *Não usei o atributo `integrity`:* ele quebra a abertura do `index.html` por `file://` | `index.html`, `anti-iframe.js`, `vendor/`, `tests/vendor.test.js` |
| 107 | 🟠 | Portal Wi-Fi `GuiaSense-Setup` aberto, qualquer um por perto podia trocar a rede do óculos | Rede protegida por WPA2 com `PORTAL_SENHA` (obrigatória; o firmware não compila sem ela nem com tamanho inválido) | `GuiaSense.ino`, `secrets.example.h` |
| 109 (parte do app) | 🟠 | App não tratava Doze, economia de bateria nem "Não perturbe" | Botão **Garantir alertas com a tela apagada** (isenção de bateria + acesso ao "Não perturbe"); canais de alerta com `setBypassDnd` | `MainActivity.kt`, `MonitorService.kt`, `AndroidManifest.xml` |
| 94, 173 | 🟠 | O CI pulava o teste do site (sem `package.json`) e aparecia verde sem testar nada | Criado `package.json`; CI reescrito: site (`npm test`), firmware (`pio test -e native`), app (`testDebugUnitTest`) | `.github/workflows/github_actions.yml`, `package.json` |
| 169, 170 | ⚪ | Teste ponta a ponta esperava a leitura antiga com o óculos offline e a regra antiga (50 %/75 %) | Aceita "(simulado)" e lê os percentuais do próprio `alerta.h` | `tests/e2e/teste-site.mjs` |

### Não corrigidas no código (limitações ou ações manuais)

| IDs | Falha | Por quê / o que fazer |
|---|---|---|
| 11, 12, 13, 118, 119 (e a parte "forjar" do 79) | Login anônimo + `auth != null`: qualquer visitante lê e grava `estado_dispositivo` e `configuracoes`, e todos compartilham os mesmos nós (`usuario_id`) | É decisão de arquitetura: exige conta própria para o óculos (custom token), nós por usuário/dispositivo e/ou App Check, e mexe em firmware, app, site e regras ao mesmo tempo. Não dá para validar sem o projeto Firebase real, então **não implementei às cegas**. Caminho descrito em [ARQUITETURA.md](ARQUITETURA.md) (*Limitações*). As validações de tipo/faixa/horário já limitam o estrago |
| 14 | `database.rules.json` é servido pelo GitHub Pages | Regras não são segredo (a proteção está nelas, não em escondê-las). Não é uma falha de código |
| 78, 103, 168 | `credenciais_wifi` com senha legível e escrita de `10` aceita no banco | **Ação manual no console do Firebase:** apagar o nó `credenciais_wifi` e **publicar** as regras de `database.rules.json` (o arquivo do repositório já rejeita `10`; as regras publicadas é que estão defasadas) |
| 80 | Senha do hotspot no histórico do Git (commits `22b7a5b`, `a76b26d`) | **Trocar a senha do hotspot.** Limpar o histórico (`git filter-repo`) é opcional e não substitui a troca |
| 109 (parte do hardware) | Sem Wi-Fi/Firebase o óculos não emite nenhum alerta local | Exige hardware novo (buzzer/vibracall no óculos ou BLE para a pulseira). Registrado como a maior limitação do projeto |
| 107 (parte) | O formulário do portal usa HTTP e não há botão físico para ligar o modo de configuração | A rede agora é WPA2 (o tráfego fica cifrado no ar); botão físico exige alterar a placa |
| 61 | B6-01: sem aviso visual adicional no painel | Reprovação só do critério visual testado; o projeto alerta por vibração, que não falhou. Sem alteração |

## Segurança e repositório

- **Regras do banco**: criado [database.rules.json](../database.rules.json) (só usuários autenticados; valida tipos e faixas; bloqueia o resto).
- `.idea/` saiu do Git; `.pio/` e `secrets.h` no `.gitignore`.

## Ações manuais pendentes (precisam de acesso ao console Firebase)

0. O site passou a ser publicado pelo GitHub Pages **deste repositório** (https://guiasense.github.io/GuiaSense/). **Desativar o site antigo** (`edineysantos/GuiaSense_N.Ediney`), que continua apagando a configuração a cada clique, e **recriar `configuracoes/usuario_id/alcance_maximo`** (basta salvar o alcance uma vez pelo app ou pelo site novo). Hoje esse nó não existe e o óculos fica preso em 1,00 m.
1. **Apagar o nó `credenciais_wifi`** do Realtime Database — pode conter senha real em texto puro.
2. Publicar as regras de `database.rules.json`.
3. A senha do hotspot continua no **histórico do Git** (commits antigos). Troque a senha do hotspot.
4. (Opcional) restringir a API key no Google Cloud Console aos apps/domínios do projeto.
5. Rodada beta — **ordem importa: primeiro publique as regras, depois regrave o firmware.** As regras de [database.rules.json](../database.rules.json) agora aceitam `sensor_ok` e exigem horários `<= now`; o firmware novo grava `sensor_ok` e exige `PORTAL_SENHA` em `secrets.h`. Se o firmware novo rodar com regras antigas que rejeitam campos desconhecidos, a gravação inteira do estado é recusada e o óculos aparece "offline".
6. Publicar o painel atualizado (a pasta `vendor/` e os arquivos `anti-iframe.js` e `firebase-config.js` precisam ir junto para o GitHub Pages) e abrir o site uma vez com o console (F12) aberto para conferir que a CSP não bloqueou nada.
