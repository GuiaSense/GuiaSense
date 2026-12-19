# Arquitetura

## Componentes

| Componente | Tecnologia | Responsabilidade |
|---|---|---|
| Óculos | ESP32-C3 Super Mini, VL53L0X, C++/Arduino, NimBLE | Medir, classificar o risco e publicar o estado por **Bluetooth (sempre)** e pelo Firebase (quando há internet) |
| Banco | Firebase Realtime Database + Auth anônima | Canal em tempo real entre óculos, app e web |
| App Android | Kotlin, Material 3, Foreground Service, BLE | Alertar o usuário (notificação → relógio vibra) e configurar o alcance |
| Relógio | Galaxy Watch / Wear OS (espelho de notificações) | Vibrar no pulso |
| Painel web | HTML/CSS/JS + Firebase JS SDK 13 (versão *compat*, copiada em [vendor/firebase](../vendor/firebase/)) | Acompanhar ao vivo e configurar (familiares, demonstração) |

## Funcionamento offline

O alerta **não depende de internet**. São dois caminhos em paralelo, e o app usa o que
chegar primeiro:

```text
                 ┌──── Bluetooth (BLE) ─── sempre, mesmo sem internet ────┐
 Sensor → ESP32 ─┤                                                        ├→ App → notificação → relógio
                 └──── Wi-Fi → Firebase ── quando há internet ────────────┘
```

| Parte | Com internet | Sem internet |
|---|---|---|
| Medição e classificação (loop principal do firmware) | ✔ | ✔ (não espera a rede) |
| Alerta ao relógio | ✔ por Bluetooth e Firebase | ✔ por **Bluetooth** |
| Alcance usado | o do banco, lido a cada 2 s | o **último salvo** na memória do óculos (NVS) |
| Estado no banco / site ao vivo | ✔ | ✘ — ao reconectar, o óculos envia o estado atual na hora |
| Tela do app ao vivo | ✔ | ✔ por Bluetooth |
| Mudar o alcance | ✔ app e site | ✔ pelo app, por Bluetooth (o site precisa de internet) |

No firmware, Wi-Fi, Firebase e portal rodam numa **tarefa separada** (`tarefaRede`): uma
chamada de rede lenta ou sem resposta nunca atrasa a medição nem o Bluetooth. No app, o
dado do Bluetooth vale como "agora"; o do Firebase só é usado se for **mais novo**, então os
dois caminhos não geram alerta duplicado (e o `DecisorAlerta` repete Média/Forte a cada 3 s
como antes).

### Protocolo Bluetooth (BLE)

Serviço `6e8f0001-5a1d-4b2c-9f3e-6d7a0c1b2e40`, característica de estado
`6e8f0002-…` (leitura + notificação), anunciado como **GuiaSense**. Pacote de 8 bytes,
enviado na hora em que o nível muda e a cada 1 s:

| Byte | Conteúdo |
|---|---|
| 0 | versão (1) |
| 1 | nível: 0 Nenhuma, 1 Leve, 2 Média, 3 Forte |
| 2 | bit 0 = sensor ok · bit 1 = óculos conectado ao Firebase |
| 3 | reservado |
| 4–5 | distância em mm, int16 little-endian (−1 = sem obstáculo) |
| 6–7 | alcance em mm, uint16 little-endian |

Ajuste do alcance (celular → óculos): característica `6e8f0003-…` (escrita), 3 bytes: versão (1)
+ alcance em mm, uint16 little-endian, de 500 a 2000; fora disso o óculos ignora. O ajuste vale
na hora, fica salvo e marcado como **pendente** até o óculos gravá-lo no banco: ao reconectar,
o valor ajustado por Bluetooth prevalece sobre o do banco. A escrita não exige pareamento.

No app, `CentralBle` mantém uma só conexão, dividida entre a tela e o serviço de alertas.

### Filtro de leituras fantasmas

Com o caminho livre, o VL53L0X em longo alcance inventa distâncias fracas e aleatórias, que ele
mesmo marca como válidas. O `FiltroDistancia` (`alerta.h`) só confirma um obstáculo com leituras
que concordam entre si: 2 em 3 com sinal forte (~60 ms) ou 5 em 7 com sinal fraco (~160 ms).

Codificação em `alerta.h` (`montarPacoteBle`) e decodificação em `ProtocoloBle.kt`, com os
mesmos vetores de teste nos dois lados.

## Fluxo de um alerta

```mermaid
sequenceDiagram
    participant S as VL53L0X
    participant E as ESP32-C3
    participant F as Firebase RTDB
    participant A as App (MonitorService)
    participant W as Relógio
    S->>E: distância (mm), ~30x/s
    E->>E: classificar(d, alcance) → Forte/Media/Leve/Nenhuma
    alt nível mudou
        E->>F: update estado_dispositivo (imediato)
    else a cada 1 s
        E->>F: update estado_dispositivo (heartbeat)
    end
    F-->>A: onDataChange
    A->>A: descarta se ultima_atualizacao > 5 s (ou no futuro)
    A->>W: notificação no canal do nível (padrão de vibração)
    W->>W: vibra no pulso
    Note over A: a cada 1 s reavalia mesmo sem dado novo:<br/>óculos mudo > 5 s → aviso "óculos desconectado";<br/>sensor_ok = false → aviso "sensor com falha"
    A->>W: aviso de falha (vibração própria, diferente dos alertas)
```

## Contrato de dados (Realtime Database)

```text
estado_dispositivo/                 ← escrito pelo óculos
  ultima_distancia     number   metros; -1 = sem obstáculo
  vibracao_atual       string   "Nenhuma" | "Leve" | "Media" | "Forte"
  alcance_maximo       number   alcance em uso pelo óculos (eco)
  conectado            boolean  sempre true (use ultima_atualizacao para saber se está online)
  sensor_ok            boolean  false = o VL53L0X parou de responder (3 timeouts seguidos). NÃO é
                                "caminho livre": app e web avisam "sensor com falha". Ausente em firmware antigo.
  ultima_atualizacao   number   ms, hora do SERVIDOR ({".sv":"timestamp"}); as regras rejeitam horário no futuro

configuracoes/usuario_id/           ← escrito pelo app/web, lido pelo óculos a cada 2 s
  alcance_maximo       number   0,50 a 2,00
  timestamp            number   ms (servidor)
```

Regras de acesso e validação: [database.rules.json](../database.rules.json).

## Decisões técnicas

- **Bluetooth + Firebase**: o Bluetooth garante o alerta sem internet (celular perto do usuário); o Firebase permite configurar o alcance de qualquer lugar e acompanhar pelo site.
- **Classificação no firmware**: o nível é calculado perto do sensor e vai em `vibracao_atual`; o app usa esse nível, e a web o recalcula a partir de distância e alcance para o modo simulado. Por isso as três implementações precisam dar a MESMA resposta.
- **Comparação em milímetros inteiros** (`d·100 < alcance·40`, `d·100 < alcance·70`, `d < alcance`): em float/double o limite exato (ex.: 0,60 m com alcance 1,50 m) caía em níveis diferentes no firmware e no site. Os três códigos foram conferidos em 1,5 milhão de combinações de alcance × distância (resultado idêntico).
- **Sensor com falha é um estado, não "livre"**: um timeout do VL53L0X deixou de virar "sem obstáculo". Três timeouts seguidos publicam `sensor_ok: false`; o firmware tenta religar o sensor a cada 5 s e o app avisa com vibração própria.
- **Painel e app não mostram leitura velha**: sem sinal do óculos por 5 s, a tela volta ao simulador (marcado "(simulado)") e o app troca a notificação para "óculos desconectado". O app reavalia por temporizador, não só quando chega dado.
- **Site sem dependência externa de scripts**: o SDK do Firebase fica em `vendor/firebase/` (com `SHA384SUMS`, conferido por `tests/vendor.test.js`) e a CSP por `<meta>` só libera a origem do próprio site e do Firebase.
- **Envio por mudança + heartbeat**: reduz a latência do alerta sem enviar 30 requisições/s.
- **Hora do servidor** para detectar offline: não depende do relógio do celular nem do ESP32 (que não tem RTC).
- **Notificações em vez de app de relógio**: qualquer smartwatch que espelhe notificações funciona, sem desenvolver app para Wear OS/Tizen.
- **Foreground Service**: o Android encerra listeners de apps em segundo plano; o serviço mantém os alertas com a tela desligada.

## Limitações conhecidas (trabalhos futuros)

- **Sem internet, o alerta depende do celular por perto** (Bluetooth). Se o celular ficar longe ou com o Bluetooth desligado, não há aviso. Futuro: motor de vibração no próprio óculos, ou pulseira BLE falando direto com o óculos.
- O Bluetooth não exige pareamento: qualquer celular por perto com o app pode **ler** os alertas (não pode alterar nada).
- **Login anônimo + `auth != null`** deixa qualquer visitante ler e escrever nos dois nós (as regras validam tipos e faixas, mas não distinguem o óculos de um estranho). Futuro: conta própria para o óculos (custom token), `estado_dispositivo` gravável só por ela e `configuracoes/$uid` só pelo dono (`auth.uid === $uid`), ou Firebase App Check.
- **O portal Wi-Fi do óculos** usa HTTP (o ESP32 não tem TLS nesse servidor); a proteção é a rede WPA2 `GuiaSense-Setup` com `PORTAL_SENHA`. Futuro: botão físico para ligar o modo de configuração.
- **O painel não pode ser protegido contra *iframe* por cabeçalho** no GitHub Pages (`frame-ancestors` não funciona em `<meta>`): há um script (`anti-iframe.js`) que esconde a página quando embutida. Hospedagem com cabeçalhos (ex.: Firebase Hosting) resolve de vez.
- Latência típica de 300 ms a 1 s (rede + Firebase + espelhamento do relógio).
- O relógio pode usar o próprio padrão de vibração em vez do padrão do canal (depende do fabricante).
- Um único usuário (`usuario_id` fixo): todos que abrirem o site configuram o mesmo óculos. Futuro: um nó por dispositivo/usuário (`dispositivos/$device_id`).
- O VL53L0X sofre com luz solar intensa e superfícies muito escuras/transparentes; detecta só o que está à frente (cone de ~25°).
