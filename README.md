# GuiaSense — Óculos Sensorial

Tecnologia assistiva para pessoas com deficiência visual. Um óculos com sensor
laser (VL53L0X) mede a distância até obstáculos à frente do usuário e envia o
estado ao Firebase. O app Android recebe o alerta e gera uma notificação com
vibração; o smartwatch pareado ao celular espelha a notificação e **vibra no
pulso**, com padrões diferentes para obstáculos próximos, médios e distantes.

> TCC — Técnico em Desenvolvimento de Sistemas · SENAI

```
 ┌──────────────┐   Wi-Fi/HTTPS   ┌────────────────────┐   tempo real   ┌──────────────┐  Bluetooth  ┌──────────┐
 │ Óculos       │ ──────────────▶ │ Firebase Realtime  │ ─────────────▶ │ App Android  │ ──────────▶ │ Relógio  │
 │ ESP32-C3     │ ◀────────────── │ Database + Auth    │ ◀───────────── │ (notificação)│  espelho    │ (vibra)  │
 │ + VL53L0X    │  alcance máx.   └────────────────────┘  configura     └──────────────┘             └──────────┘
 └──────────────┘                          ▲
                                           │  acompanha e configura
                                    ┌──────┴───────┐
                                    │ Painel Web   │
                                    └──────────────┘
```

> **Funciona sem internet:** o alerta vai do óculos ao celular por Bluetooth; o Firebase
> serve para configurar o alcance e acompanhar pelo site quando há conexão.

## Estrutura

| Pasta / arquivo | O que é |
|---|---|
| [firmware/](firmware/) | Firmware do óculos (PlatformIO **e** Arduino IDE), simulação Wokwi e testes |
| [GuiaSense.app/](GuiaSense.app/) | App Android (Kotlin) — monitoramento, alertas e configuração |
| [index.html](index.html), [script.js](script.js), [alerta.js](alerta.js), [styles.css](styles.css) | Painel web (GitHub Pages) |
| [database.rules.json](database.rules.json) | Regras de segurança do Realtime Database |
| [vendor/](vendor/firebase/) | SDK do Firebase usado pelo painel (cópia local, com somas de verificação) |
| [tests/](tests/) | Testes do site (Node): regra de alerta, painel, regras do banco, SDK local; roteiro ponta a ponta em `tests/e2e` |
| [docs/](docs/) | Arquitetura, hardware, testes e relatório de falhas corrigidas |

## Regra de alerta (igual nas três camadas)

| Distância (fração do alcance configurado) | Alerta | Vibração no relógio |
|---|---|---|
| menos de 40 % | **Forte** 🔴 | 3 pulsos longos, repete a cada 3 s |
| de 40 % a 70 % | **Média** 🟠 | 2 pulsos, repete a cada 3 s |
| de 70 % a 100 % | **Leve** 🟡 | 1 pulso curto |
| acima do alcance / sem leitura | Nenhuma ⚪ | — |

Alcance ajustável de 0,50 m a 2,00 m (modos rápidos: Perto 1,00 m e Médio 1,50 m).
A comparação é feita em **milímetros inteiros** nas três camadas (sem arredondamento de float na divisa entre níveis). Se o sensor parar de responder, o óculos publica `sensor_ok: false` e o app/painel avisam "sensor com falha" (nunca "caminho livre"). A lógica está em [alerta.h](firmware/GuiaSense/alerta.h), [AlertaVibracao.kt](GuiaSense.app/app/src/main/java/com/guiasense/dehjp/AlertaVibracao.kt) e [alerta.js](alerta.js), cada uma com os mesmos casos de teste.

## Como rodar

### Firmware
```bash
cd firmware
cp GuiaSense/secrets.example.h GuiaSense/secrets.h   # e preencha (inclusive PORTAL_SENHA, obrigatória)
pio run -e esp32c3 -t upload        # grava na placa
pio device monitor                  # log serial
pio test -e native                  # testes da lógica (precisa de g++ no PATH)
```
No Arduino IDE: abra `firmware/GuiaSense/GuiaSense.ino` e instale as bibliotecas
*Firebase Arduino Client Library for ESP8266 and ESP32* (Mobizt) e *VL53L0X* (Pololu).
Detalhes de ligação e simulação: [docs/HARDWARE.md](docs/HARDWARE.md).

### App Android
Abra `GuiaSense.app/` no Android Studio e rode. Pela linha de comando:
```bash
cd GuiaSense.app
./gradlew testDebugUnitTest assembleDebug
```
No app, toque em **Iniciar alertas no relógio** e permita notificações. Depois toque em **Garantir alertas com a tela apagada** (ignorar otimização de bateria e liberar o "Não perturbe"): sem isso o Android pode atrasar ou silenciar os alertas.

### Painel web
Abra `index.html` no navegador, ou acesse a versão publicada:
https://guiasense.github.io/GuiaSense/ (GitHub Pages deste repositório, publicado a partir da `main`).
O SDK do Firebase vem junto, na pasta [vendor/](vendor/firebase/) (o site não carrega scripts de terceiros).
Testes: `npm install` (uma vez) e `npm test`.

### Firebase
1. Em *Authentication → Sign-in method*, habilite **Anônimo**.
2. Publique as regras de [database.rules.json](database.rules.json) em *Realtime Database → Regras*.

## Documentação
- [**Manual do usuário**](docs/MANUAL-USUARIO.md) — para quem usa o óculos e quem ajuda a configurar
  ([versão ilustrada em PDF](docs/manual/Manual-GuiaSense.pdf))
- [Implantação e manutenção](docs/IMPLANTACAO.md) — Firebase, firmware, site e app do zero
- [Histórico de versões](CHANGELOG.md)
- [Arquitetura e contrato de dados](docs/ARQUITETURA.md)
- [Hardware, ligações e simulação Wokwi](docs/HARDWARE.md)
- [Testes](docs/TESTES.md)
- [Falhas encontradas e corrigidas](docs/FALHAS-CORRIGIDAS.md)
- Slides da pré-banca: fonte em [docs/slides/](docs/slides/)
