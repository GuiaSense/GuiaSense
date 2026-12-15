# Implantação e manutenção

Passo a passo para colocar o GuiaSense no ar do zero e para manter: Firebase, firmware,
site e app. Para o uso no dia a dia, veja o [Manual do usuário](MANUAL-USUARIO.md).

## 1. Firebase (uma vez)

1. No [console do Firebase](https://console.firebase.google.com/), abra o projeto.
2. **Authentication → Sign-in method:** habilite **Anônimo**.
3. **Realtime Database → Regras:** apague o conteúdo, cole o de
   [`database.rules.json`](../database.rules.json) e clique em **Publicar**.
   Teste no simulador de regras (autenticado): gravar `10` em
   `/configuracoes/usuario_id/alcance_maximo` → **Negado**; gravar `1.5` → **Permitido**.
4. **Realtime Database → Dados:** apague nós que não fazem parte do
   [contrato de dados](ARQUITETURA.md#contrato-de-dados-realtime-database) (por exemplo,
   restos de firmwares de teste dentro de `estado_dispositivo`).
5. Salve o alcance uma vez pelo site ou pelo app: isso cria `configuracoes/usuario_id`,
   de onde o óculos lê o alcance.

> Publique as regras e grave o firmware novo **em sequência**: as regras recusam o formato
> do firmware antigo (distância 999), e o óculos para de atualizar o banco até ser regravado.
> O alerta por Bluetooth não depende disso.

## 2. Firmware do óculos

Pré-requisitos: [PlatformIO](https://platformio.org/) (`pip install platformio`).

1. Copie `firmware/GuiaSense/secrets.example.h` para `firmware/GuiaSense/secrets.h` e
   preencha:
   - `FIREBASE_API_KEY` e `FIREBASE_DATABASE_URL` (Configurações do projeto no Firebase);
   - `PORTAL_SENHA` — senha da rede GuiaSense-Setup (8 a 63 caracteres). Anote na etiqueta
     do óculos;
   - `WIFI_SSID_PADRAO` / `WIFI_SENHA_PADRAO` — opcional.
2. Ligue a placa no USB e grave:
   ```bash
   cd firmware
   pio run -e esp32c3 -t upload
   pio device monitor        # log: Dist / Alcance / Alerta / Sensor / Firebase
   ```
3. Confira no log: `[BLE] Anunciando como "GuiaSense"` e, com Wi-Fi,
   `[Firebase] Online: enviando o estado atual ao banco`.

`secrets.h` está no `.gitignore`: **nunca** o envie ao GitHub.

## 3. Site (painel web)

O site é publicado pelo **GitHub Pages** a partir da raiz da branch `main`:
https://guiasense.github.io/GuiaSense/. Basta fazer o merge na `main`.

- O Firebase JS fica em [`vendor/firebase`](../vendor/firebase/README.md), com hashes
  conferidos (SRI). Para atualizar a versão, siga o README dessa pasta.
- Para testar localmente, sirva a pasta (o login do Firebase não funciona em `file://`):
  `python -m http.server 8765 --bind 127.0.0.1` e abra http://localhost:8765.

## 4. App Android

1. Abra `GuiaSense.app/` no Android Studio (ou use a linha de comando com JDK 17–21).
2. O `google-services.json` do projeto Firebase deve estar em `GuiaSense.app/app/`.
3. Gere o APK: `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`.
4. Instale no celular (`adb install -r app-debug.apk` ou copiando o arquivo).
5. No primeiro uso, siga a seção "Primeira configuração" do
   [Manual do usuário](MANUAL-USUARIO.md).

## 5. Verificação final (checklist)

| Verificação | Como | Esperado |
|---|---|---|
| Alerta online | Óculos com Wi-Fi, app aberto, mão a 30 cm do sensor | Relógio: 3 vibrações longas; site "ao vivo" |
| **Alerta offline** | Desligue o roteador (ou tire o Wi-Fi do óculos) e repita | Relógio continua vibrando; notificação fixa "por Bluetooth" |
| Alcance | Mude para 1,50 m no site com internet | Log do óculos: `[Config] Alcance alterado` |
| Alcance após reiniciar sem internet | Desligue o roteador e reinicie o óculos | Log: `[Config] Alcance salvo: 1.50 m` |
| Reconexão | Religue o roteador | Log: `[Firebase] Online: enviando o estado atual ao banco` |
| Falha do sensor | Solte o fio SDA | Em ~2 s: aviso de sensor com falha no relógio |

## 6. Manutenção

- **Trocar a rede Wi-Fi do óculos:** se a rede salva some por 3 min, o óculos abre também a
  rede GuiaSense-Setup (e continua alertando por Bluetooth).
- **Senhas:** troque `PORTAL_SENHA` e regrave se ela vazar. Senhas que já foram para o
  histórico do Git devem ser trocadas na origem (roteador/hotspot).
- **Testes antes de cada entrega:** veja [TESTES.md](TESTES.md).
