# Arquitetura

## Componentes

| Componente | Tecnologia | Responsabilidade |
|---|---|---|
| Óculos | ESP32-C3 Super Mini, VL53L0X, C++/Arduino | Medir, classificar o risco e publicar o estado |
| Banco | Firebase Realtime Database + Auth anônima | Canal em tempo real entre óculos, app e web |
| App Android | Kotlin, Material 3, Foreground Service | Alertar o usuário (notificação → relógio vibra) e configurar o alcance |
| Relógio | Galaxy Watch / Wear OS (espelho de notificações) | Vibrar no pulso |
| Painel web | HTML/CSS/JS + Firebase JS SDK 13 (versão *compat*, copiada em [vendor/firebase](../vendor/firebase/)) | Acompanhar ao vivo e configurar (familiares, demonstração) |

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

- **Firebase em vez de Bluetooth direto**: o óculos funciona com qualquer celular/navegador e permite o painel web; custo: depende de internet (ver limitações).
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

- **Depende de internet** nos dois lados (óculos e celular): sem Wi-Fi o óculos **não emite nenhum alerta local**. É a maior limitação de segurança do projeto. Futuro: BLE direto óculos → pulseira, ou um vibracall/buzzer no próprio óculos.
- **Login anônimo + `auth != null`** deixa qualquer visitante ler e escrever nos dois nós (as regras validam tipos e faixas, mas não distinguem o óculos de um estranho). Futuro: conta própria para o óculos (custom token), `estado_dispositivo` gravável só por ela e `configuracoes/$uid` só pelo dono (`auth.uid === $uid`), ou Firebase App Check.
- **O portal Wi-Fi do óculos** usa HTTP (o ESP32 não tem TLS nesse servidor); a proteção é a rede WPA2 `GuiaSense-Setup` com `PORTAL_SENHA`. Futuro: botão físico para ligar o modo de configuração.
- **O painel não pode ser protegido contra *iframe* por cabeçalho** no GitHub Pages (`frame-ancestors` não funciona em `<meta>`): há um script (`anti-iframe.js`) que esconde a página quando embutida. Hospedagem com cabeçalhos (ex.: Firebase Hosting) resolve de vez.
- Latência típica de 300 ms a 1 s (rede + Firebase + espelhamento do relógio).
- O relógio pode usar o próprio padrão de vibração em vez do padrão do canal (depende do fabricante).
- Um único usuário (`usuario_id` fixo): todos que abrirem o site configuram o mesmo óculos. Futuro: um nó por dispositivo/usuário (`dispositivos/$device_id`).
- O VL53L0X sofre com luz solar intensa e superfícies muito escuras/transparentes; detecta só o que está à frente (cone de ~25°).
