// GuiaSense — firmware do "Óculos Sensorial"
// Placa: ESP32-C3 Super Mini | Sensor: VL53L0X (ToF laser, I2C)
//
// Fluxo:
//   1. Mede a distância à frente do usuário (~30 leituras/s).
//   2. Classifica em Nenhuma / Leve / Media / Forte (regras em alerta.h).
//   3. Publica o estado no Firebase Realtime Database:
//        - imediatamente quando o nível (ou a saúde do sensor) muda, para o
//          alerta chegar rápido;
//        - a cada 1 s como "batimento" (heartbeat), para o app saber que está online.
//      Se o sensor para de responder, publica sensor_ok = false: o app avisa
//      "sensor com falha" em vez de mostrar "caminho livre".
//   4. Lê o alcance máximo configurado pelo app/web a cada 2 s (e o guarda na
//      memória do óculos, para valer mesmo reiniciando sem internet).
//   5. Transmite o mesmo estado por Bluetooth (BLE) direto para o celular: o
//      alerta chega ao relógio MESMO SEM INTERNET.
//
// Funcionamento offline: a medição e o Bluetooth rodam sempre, no loop principal.
// Wi-Fi, Firebase e portal rodam numa tarefa separada (tarefaRede), que pode
// esperar a rede à vontade sem atrasar o alerta. Ao reconectar, o estado atual
// é enviado ao banco na hora.
//
// Compila no Arduino IDE (abra esta pasta) ou no PlatformIO (pasta firmware/).

#include <Arduino.h>
#include <WiFi.h>
#include <WebServer.h>
#include <Preferences.h>
#include <Wire.h>
#include <VL53L0X.h>
#include <Firebase_ESP_Client.h>
#include "addons/TokenHelper.h"
#ifndef SEM_BLE
#include <NimBLEDevice.h>
#endif

#include "alerta.h"

#if __has_include("secrets.h")
#include "secrets.h"
#else
#error "Crie GuiaSense/secrets.h copiando secrets.example.h e preenchendo suas credenciais."
#endif

// A rede "GuiaSense-Setup" (portal de configuração do Wi-Fi) é protegida por senha:
// sem isso, qualquer pessoa por perto poderia se conectar e trocar a rede do óculos.
#ifndef PORTAL_SENHA
#error "Defina PORTAL_SENHA (8 a 63 caracteres) em secrets.h. Veja secrets.example.h."
#endif
static_assert(sizeof(PORTAL_SENHA) - 1 >= 8 && sizeof(PORTAL_SENHA) - 1 <= 63,
              "PORTAL_SENHA precisa ter de 8 a 63 caracteres (exigência do WPA2).");

using namespace guiasense;

// ---------------------------------------------------------------- Hardware
#define I2C_SDA 8
#define I2C_SCL 9   // GPIO9 também é o pino de BOOT do C3: mantenha o pull-up do I2C.

#ifdef SENSOR_SIMULADO
// No simulador Wokwi não existe VL53L0X: um potenciômetro no GPIO0 faz o papel
// do sensor (0 a 2500 mm; perto do máximo = "sem obstáculo").
#define PINO_POT_SIMULADO 0
#endif

// ---------------------------------------------------------------- Firebase
static const char* PATH_ALCANCE = "configuracoes/usuario_id/alcance_maximo";
static const char* PATH_CONFIG  = "configuracoes/usuario_id";
static const char* PATH_ESTADO  = "estado_dispositivo";

// ---------------------------------------------------------------- Tempos
static const unsigned long PORTAL_APOS_MS         = 180000;  // 3 min sem conseguir a rede salva -> abre também o portal
static const unsigned long INTERVALO_HEARTBEAT_MS = 1000;
static const unsigned long INTERVALO_MIN_ENVIO_MS = 150;     // limita rajadas quando o nível oscila
static const unsigned long INTERVALO_CONFIG_MS    = 2000;
static const unsigned long INTERVALO_RETENTAR_SENSOR_MS = 5000;  // tenta religar o sensor com falha

// ---------------------------------------------------------------- Objetos
FirebaseData fbdo;
FirebaseAuth auth;
FirebaseConfig fbConfig;
VL53L0X sensor;
Preferences prefs;      // rede Wi-Fi salva pelo portal
Preferences prefsCfg;   // alcance máximo (vale offline e após reiniciar)
WebServer server(80);
#ifndef SEM_BLE
NimBLECharacteristic* chEstado = nullptr;
#endif

// ---------------------------------------------------------------- Estado
bool portalAberto = false;
String ssidRede, senhaRede;   // rede que a tarefaRede tenta (vazia = só portal)

volatile int32_t alcanceMaximo_mm = ALCANCE_PADRAO_MM;  // fonte da verdade (mm inteiros)
// Alcance ajustado por Bluetooth: vale na hora e fica "pendente" até ser gravado no
// banco, para o valor antigo do banco não desfazer o ajuste quando a internet voltar.
portMUX_TYPE muxAlcance = portMUX_INITIALIZER_UNLOCKED;
volatile int32_t alcanceRecebidoBle = -1;   // o callback do BLE escreve; o loop aplica
volatile bool alcancePendente = false;
volatile bool firebaseOnline = false;                  // a tarefaRede atualiza; o loop só lê

// Última leitura do sensor: o loop escreve, a tarefaRede lê (seção crítica).
struct Leitura { int32_t distancia_mm; Nivel nivel; bool sensorOk; };
portMUX_TYPE muxLeitura = portMUX_INITIALIZER_UNLOCKED;
Leitura leituraAtual = {SEM_OBSTACULO_MM, Nivel::Nenhuma, false};
Leitura lerLeituraAtual() { portENTER_CRITICAL(&muxLeitura); Leitura l = leituraAtual; portEXIT_CRITICAL(&muxLeitura); return l; }

// Bluetooth
Nivel ultimoNivelBle = Nivel::Nenhuma;
bool ultimoSensorOkBle = true;
unsigned long ultimoEnvioBle = 0;
Nivel ultimoNivelEnviado = Nivel::Nenhuma;
bool ultimoSensorOkEnviado = true;
bool jaEnviouAlgo = false;
SaudeSensor saudeSensor;
FiltroDistancia filtro;       // descarta leituras fantasmas (ver alerta.h)
bool sensorIniciado = false;
unsigned long ultimaTentativaSensor = 0;
unsigned long ultimoEnvio = 0;
unsigned long ultimaLeituraConfig = 0;
unsigned long ultimoLog = 0;

// =================================================================== Sensor
// Uma tentativa de iniciar o VL53L0X. Devolve true se o sensor respondeu.
bool tentarIniciarSensor() {
#ifdef SENSOR_SIMULADO
  pinMode(PINO_POT_SIMULADO, INPUT);
  return true;
#else
  Wire.begin(I2C_SDA, I2C_SCL);
  sensor.setTimeout(500);
  if (!sensor.init()) return false;
  // Modo "longo alcance" (exemplo oficial da Pololu): necessário para
  // alcances perto de 2 m. No modo padrão o VL53L0X vai só até ~1,2 m.
  sensor.setSignalRateLimit(0.1);
  sensor.setVcselPulsePeriod(VL53L0X::VcselPeriodPreRange, 18);
  sensor.setVcselPulsePeriod(VL53L0X::VcselPeriodFinalRange, 14);
  sensor.startContinuous();
  return true;
#endif
}

void iniciarSensor() {
#ifdef SENSOR_SIMULADO
  Serial.println("[Sensor] Modo SIMULADO (potenciometro no GPIO0).");
#endif
  // Tenta algumas vezes antes de desistir (mau contato, sensor ligando).
  for (int tentativa = 1; tentativa <= 3; tentativa++) {
    if (tentarIniciarSensor()) {
      sensorIniciado = true;
      saudeSensor = SaudeSensor();
      Serial.println("[Sensor] Pronto.");
      return;
    }
    Serial.printf("[Sensor] Falha ao iniciar VL53L0X (tentativa %d/3)\r\n", tentativa);
    delay(300);
  }
  // Antes o óculos reiniciava para sempre aqui, e o app só via "offline" sem
  // saber o motivo. Agora segue ligado, avisa "sensor com falha" (sensor_ok =
  // false) e tenta religar o sensor a cada poucos segundos.
  Serial.println("[Sensor] ERRO: VL53L0X nao respondeu. Verifique SDA=8, SCL=9, 3V3, GND.");
  sensorIniciado = false;
  saudeSensor.marcarFalha();
  ultimaTentativaSensor = millis();
}

// Lê a distância em mm (SEM_OBSTACULO_MM = sem alvo ou leitura inválida) e
// atualiza a saúde do sensor. Um timeout NÃO significa "caminho livre".
int32_t lerDistancia_mm() {
  if (!sensorIniciado) {
    // Sensor com falha: tenta religar de tempos em tempos.
    if (millis() - ultimaTentativaSensor >= INTERVALO_RETENTAR_SENSOR_MS) {
      ultimaTentativaSensor = millis();
      if (tentarIniciarSensor()) {
        sensorIniciado = true;
        Serial.println("[Sensor] Religado.");
      } else {
        Serial.println("[Sensor] Ainda sem resposta.");
      }
    }
    if (!sensorIniciado) {
      delay(100);  // não gira a 100% da CPU esperando o sensor
      return SEM_OBSTACULO_MM;
    }
  }
#ifdef SENSOR_SIMULADO
  uint16_t mm = map(analogRead(PINO_POT_SIMULADO), 0, 4095, 0, 2500);
  bool timeout = false;
  uint16_t sinal = SINAL_FORTE;
#else
  uint16_t mm = sensor.readRangeContinuousMillimeters();
  bool timeout = sensor.timeoutOccurred();
  // Força do retorno do laser (1/128 MCPS): separa obstáculo real de leitura fantasma.
  uint16_t sinal = timeout ? 0 : sensor.readReg16Bit(VL53L0X::RESULT_RANGE_STATUS + 6);
#endif
  if (saudeSensor.registrar(timeout) && !saudeSensor.ok()) {
    Serial.println("[Sensor] ERRO: varios timeouts seguidos. Marcando sensor com falha.");
  }
  // Só desiste do sensor (e passa a tentar religar) quando ele já foi dado como falho.
  if (!saudeSensor.ok()) {
    sensorIniciado = false;
    filtro.reiniciar();
    return SEM_OBSTACULO_MM;
  }
  return filtro.filtrar(leituraParaMm(mm, timeout), sinal);
}

// =================================================================== Wi-Fi
// Abre a rede "GuiaSense-Setup". Com rede salva, fica em AP+STA: continua tentando
// a rede salva enquanto o portal está aberto (e o óculos segue alertando).
void iniciarPortal(bool manterEstacao) {
  portalAberto = true;
  WiFi.mode(manterEstacao ? WIFI_AP_STA : WIFI_AP);
  WiFi.softAP("GuiaSense-Setup", PORTAL_SENHA);  // WPA2: a senha é a PORTAL_SENHA do secrets.h
  Serial.printf("[Portal] Conecte-se a rede \"GuiaSense-Setup\" (senha PORTAL_SENHA do secrets.h) e abra http://%s\r\n",
                WiFi.softAPIP().toString().c_str());

  server.on("/", HTTP_GET, []() {
    String page = F("<!doctype html><html><head><meta charset=\"utf-8\">"
                    "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                    "<title>GuiaSense - Wi-Fi</title></head>"
                    "<body style=\"font-family:Arial,sans-serif;padding:16px;max-width:420px\">"
                    "<h2>Configurar Wi-Fi do GuiaSense</h2>"
                    "<form method=\"POST\" action=\"/save\">"
                    "<label>Rede (SSID)<br><input name=\"ssid\" maxlength=\"32\" required></label><br><br>"
                    "<label>Senha<br><input name=\"pass\" type=\"password\" maxlength=\"64\"></label><br><br>"
                    "<input type=\"submit\" value=\"Salvar e reiniciar\">"
                    "</form><p>Use uma rede 2,4 GHz. O dispositivo reinicia ap&oacute;s salvar.</p>"
                    "</body></html>");
    server.send(200, "text/html; charset=utf-8", page);
  });

  server.on("/save", HTTP_POST, []() {
    String ssid = server.arg("ssid");
    String pass = server.arg("pass");
    ssid.trim();
    if (ssid.length() == 0 || ssid.length() > 32 || pass.length() > 64) {
      server.send(400, "text/plain; charset=utf-8", "SSID ou senha invalidos");
      return;
    }
    prefs.putString("ssid", ssid);
    prefs.putString("pass", pass);
    server.send(200, "text/html; charset=utf-8",
                "<html><body><h3>Salvo! Reiniciando...</h3></body></html>");
    delay(1000);
    ESP.restart();
  });

  server.begin();
}

// ================================================================ Firebase
void iniciarFirebase() {
  fbConfig.api_key = FIREBASE_API_KEY;
  fbConfig.database_url = FIREBASE_DATABASE_URL;
  fbConfig.token_status_callback = tokenStatusCallback;  // log do token no Serial
  // Falhar rápido quando a internet cai (roda na tarefaRede, mas evita filas longas).
  fbConfig.timeout.socketConnection = 5 * 1000;
  fbConfig.timeout.serverResponse = 5 * 1000;

  // Login anônimo (precisa estar habilitado em Authentication > Sign-in method).
  if (Firebase.signUp(&fbConfig, &auth, "", "")) {
    Serial.println("[Firebase] Autenticado anonimamente.");
  } else {
    Serial.printf("[Firebase] Erro na autenticacao: %s\r\n",
                  fbConfig.signer.signupError.message.c_str());
  }

  fbdo.setBSSLBufferSize(4096, 1024);
  fbdo.setResponseSize(2048);
  Firebase.begin(&fbConfig, &auth);
  Firebase.reconnectWiFi(true);
}

void enviarEstado(int32_t distancia_mm, Nivel nivel, bool sensorOk) {
  FirebaseJson json;
  json.set("ultima_distancia", distancia_mm < 0 ? SEM_OBSTACULO : distancia_mm / 1000.0f);  // -1 = sem obstáculo
  json.set("vibracao_atual", nomeNivel(nivel));
  json.set("alcance_maximo", alcanceMaximo_mm / 1000.0f);
  json.set("conectado", true);
  json.set("sensor_ok", sensorOk);  // false = sensor sem resposta: NÃO é "caminho livre"
  json.set("ultima_atualizacao/.sv", "timestamp");  // hora do servidor (ms)

  // Uma única requisição atualiza todos os campos de uma vez (atômico).
  if (Firebase.RTDB.updateNodeSilent(&fbdo, PATH_ESTADO, &json)) {
    ultimoNivelEnviado = nivel;
    ultimoSensorOkEnviado = sensorOk;
    jaEnviouAlgo = true;
  } else {
    Serial.printf("[Firebase] Falha ao enviar estado: %s\r\n", fbdo.errorReason().c_str());
  }
  ultimoEnvio = millis();
}

// Leva ao banco o alcance ajustado por Bluetooth (o banco e o site ficam iguais ao óculos).
void enviarAlcancePendente() {
  ultimaLeituraConfig = millis();
  const int32_t valor = alcanceMaximo_mm;
  FirebaseJson json;
  json.set("alcance_maximo", valor / 1000.0f);
  json.set("timestamp/.sv", "timestamp");
  if (!Firebase.RTDB.updateNodeSilent(&fbdo, PATH_CONFIG, &json)) {
    Serial.printf("[Config] Falha ao enviar o alcance ao banco: %s\r\n", fbdo.errorReason().c_str());
    return;  // continua pendente: tenta de novo
  }
  bool concluido = false;
  portENTER_CRITICAL(&muxAlcance);
  // Só conclui se ninguém ajustou de novo enquanto enviava.
  if (alcanceMaximo_mm == valor && alcanceRecebidoBle < 0) { alcancePendente = false; concluido = true; }
  portEXIT_CRITICAL(&muxAlcance);
  if (concluido) {
    prefsCfg.putBool("alc_pend", false);
    Serial.printf("[Config] Alcance %ld mm enviado ao banco.\r\n", (long)valor);
  }
}

void lerAlcanceConfigurado() {
  ultimaLeituraConfig = millis();
  // getFloat aceita int, float e double. Importante: o RTDB grava 1.0 como "1"
  // (inteiro); a versão anterior só aceitava double e ignorava 1,00 m e 2,00 m.
  if (Firebase.RTDB.getFloat(&fbdo, PATH_ALCANCE)) {
    int32_t novo = alcanceParaMm(fbdo.to<float>());
    const int32_t antigo = alcanceMaximo_mm;
    bool mudou = false;
    portENTER_CRITICAL(&muxAlcance);
    // Um ajuste por Bluetooth que chegou durante esta leitura tem prioridade.
    if (!alcancePendente && alcanceRecebidoBle < 0 && novo != alcanceMaximo_mm) { alcanceMaximo_mm = novo; mudou = true; }
    portEXIT_CRITICAL(&muxAlcance);
    if (mudou) {
      Serial.printf("[Config] Alcance alterado: %ld mm -> %ld mm\r\n", (long)antigo, (long)novo);
      prefsCfg.putInt("alcance_mm", novo);  // vale também offline e após reiniciar
    }
  }
}

// ================================================================ Bluetooth
#ifndef SEM_BLE
// Roda na tarefa do Bluetooth: só guarda o valor; quem aplica e salva é o loop.
class AoEscreverAlcance : public NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic* ch) override {
    NimBLEAttValue v = ch->getValue();
    const int32_t mm = lerPacoteAlcance(v.data(), v.length());
    if (mm < 0) return;  // inválido: mantém o alcance atual
    portENTER_CRITICAL(&muxAlcance);
    alcanceRecebidoBle = mm;
    portEXIT_CRITICAL(&muxAlcance);
  }
};

void iniciarBle() {
  NimBLEDevice::init("GuiaSense");
  NimBLEServer* servidor = NimBLEDevice::createServer();
  NimBLEService* servico = servidor->createService(GUIASENSE_BLE_SERVICO);
  chEstado = servico->createCharacteristic(GUIASENSE_BLE_ESTADO,
                                           NIMBLE_PROPERTY::READ | NIMBLE_PROPERTY::NOTIFY);
  NimBLECharacteristic* chAlcance = servico->createCharacteristic(GUIASENSE_BLE_ALCANCE, NIMBLE_PROPERTY::WRITE);
  static AoEscreverAlcance aoEscreverAlcance;
  chAlcance->setCallbacks(&aoEscreverAlcance);
  servico->start();
  NimBLEAdvertising* anuncio = NimBLEDevice::getAdvertising();
  anuncio->addServiceUUID(GUIASENSE_BLE_SERVICO);
  anuncio->setScanResponse(true);
  anuncio->start();  // volta a anunciar sozinho quando o celular desconecta
  Serial.println("[BLE] Anunciando como \"GuiaSense\".");
}
#endif

// Aplica o alcance recebido por Bluetooth: vale já, e continua valendo após reiniciar.
void aplicarAlcanceBle() {
  bool mudou = false;
  int32_t novo = -1;
  portENTER_CRITICAL(&muxAlcance);
  if (alcanceRecebidoBle >= 0) {
    novo = alcanceRecebidoBle;
    alcanceRecebidoBle = -1;
    mudou = novo != alcanceMaximo_mm;
    if (mudou) { alcanceMaximo_mm = novo; alcancePendente = true; }
  }
  portEXIT_CRITICAL(&muxAlcance);
  if (novo < 0) return;
  if (mudou) {
    prefsCfg.putInt("alcance_mm", novo);
    prefsCfg.putBool("alc_pend", true);
    Serial.printf("[Config] Alcance alterado por Bluetooth: %ld mm\r\n", (long)novo);
  }
  ultimoEnvioBle = 0;  // confirma na hora: o próximo pacote já leva o alcance novo
}

// Envia o estado por Bluetooth quando o nível muda (na hora) e a cada 1 s.
void publicarBle(int32_t distancia_mm, Nivel nivel, bool sensorOk) {
#ifndef SEM_BLE
  unsigned long agora = millis();
  bool mudou = nivel != ultimoNivelBle || sensorOk != ultimoSensorOkBle;
  if (!(mudou && agora - ultimoEnvioBle >= INTERVALO_MIN_ENVIO_MS) &&
      agora - ultimoEnvioBle < INTERVALO_HEARTBEAT_MS) return;
  uint8_t pacote[BLE_TAMANHO];
  montarPacoteBle(pacote, nivel, distancia_mm, sensorOk, firebaseOnline, alcanceMaximo_mm);
  chEstado->setValue(pacote, BLE_TAMANHO);
  chEstado->notify();
  ultimoNivelBle = nivel;
  ultimoSensorOkBle = sensorOk;
  ultimoEnvioBle = agora;
#endif
}

// ============================================================ Tarefa de rede
// Wi-Fi, Firebase e portal. Pode demorar ou falhar sem afetar o alerta (loop).
void tarefaRede(void*) {
  if (ssidRede.length() == 0) {
    iniciarPortal(false);  // sem rede salva: só o portal (o óculos alerta por Bluetooth)
  } else {
    Serial.printf("[WiFi] Tentando \"%s\" em segundo plano...\r\n", ssidRede.c_str());
    WiFi.mode(WIFI_STA);
    WiFi.setAutoReconnect(true);
    WiFi.begin(ssidRede.c_str(), senhaRede.c_str());
  }
  bool firebaseIniciado = false;
  bool estavaOnline = false;
  unsigned long semRedeDesde = millis();

  wl_status_t ultimoStatus = WL_IDLE_STATUS;
  unsigned long ultimoAvisoWifi = millis();
  for (;;) {
    if (portalAberto) server.handleClient();
    wl_status_t st = WiFi.status();
    if (ssidRede.length() > 0 && st != ultimoStatus) {
      // 0 ocioso, 1 rede nao encontrada, 3 conectado, 4 falha, 5 perdida, 6 desconectado
      Serial.printf("[WiFi] status %d%s\r\n", (int)st, st == WL_CONNECTED ? (" | IP " + WiFi.localIP().toString()).c_str() : "");
      ultimoStatus = st;
    }
    bool wifi = ssidRede.length() > 0 && st == WL_CONNECTED;
    if (!wifi && ssidRede.length() > 0 && millis() - ultimoAvisoWifi >= 10000) {
      ultimoAvisoWifi = millis();
      Serial.printf("[WiFi] ainda sem conexao com \"%s\" (status %d); alerta segue pelo Bluetooth\r\n", ssidRede.c_str(), (int)st);
    }

    if (wifi) {
      semRedeDesde = millis();
      if (!firebaseIniciado) { iniciarFirebase(); firebaseIniciado = true; }
    } else if (ssidRede.length() > 0 && !portalAberto && millis() - semRedeDesde > PORTAL_APOS_MS) {
      Serial.println("[WiFi] Rede salva indisponivel ha 3 min: abrindo tambem o portal.");
      iniciarPortal(true);
    }

    bool online = wifi && firebaseIniciado && Firebase.ready();
    if (online && !estavaOnline) {
      Serial.println("[Firebase] Online: enviando o estado atual ao banco.");
      jaEnviouAlgo = false;  // força o envio imediato ao (re)conectar
    } else if (!online && estavaOnline) {
      Serial.println("[Firebase] Offline: o alerta continua pelo Bluetooth.");
    }
    estavaOnline = online;
    firebaseOnline = online;

    if (online) {
      Leitura l = lerLeituraAtual();
      unsigned long agora = millis();
      bool mudou = !jaEnviouAlgo || l.nivel != ultimoNivelEnviado || l.sensorOk != ultimoSensorOkEnviado;
      if ((mudou && agora - ultimoEnvio >= INTERVALO_MIN_ENVIO_MS) ||
          agora - ultimoEnvio >= INTERVALO_HEARTBEAT_MS) {
        enviarEstado(l.distancia_mm, l.nivel, l.sensorOk);
      }
      if (millis() - ultimaLeituraConfig >= INTERVALO_CONFIG_MS) {
        if (alcancePendente) enviarAlcancePendente();
        else lerAlcanceConfigurado();
      }
    }
    vTaskDelay(pdMS_TO_TICKS(20));
  }
}

// =================================================================== Setup
void setup() {
  Serial.begin(115200);
  delay(200);
  Serial.println("\n=== GuiaSense ===");

  iniciarSensor();

  // Alcance salvo: o óculos já começa alertando com o último valor cadastrado.
  prefsCfg.begin("cfg", false);
  alcanceMaximo_mm = alcanceParaMm(prefsCfg.getInt("alcance_mm", ALCANCE_PADRAO_MM) / 1000.0f);
  alcancePendente = prefsCfg.getBool("alc_pend", false);
  Serial.printf("[Config] Alcance salvo: %.2f m\r\n", alcanceMaximo_mm / 1000.0f);

#ifndef SEM_BLE
  iniciarBle();
#endif

  prefs.begin("wifi", false);
  ssidRede = prefs.getString("ssid", "");
  senhaRede = prefs.getString("pass", "");
#ifdef SENSOR_SIMULADO
  // Simulador Wokwi: rede virtual aberta com acesso à internet.
  if (ssidRede.length() == 0) { ssidRede = "Wokwi-GUEST"; senhaRede = ""; }
#endif
#ifdef SIMULAR_SEM_INTERNET
  ssidRede = "rede-que-nao-existe";  // teste: óculos sem internet nenhuma
#endif
  if (ssidRede.length() == 0 && strlen(WIFI_SSID_PADRAO) > 0) {
    ssidRede = WIFI_SSID_PADRAO;
    senhaRede = WIFI_SENHA_PADRAO;
  }

  // A rede fica numa tarefa própria: o loop (sensor + alerta) nunca espera por ela.
  xTaskCreate(tarefaRede, "rede", 12288, nullptr, 1, nullptr);
}

// ==================================================================== Loop
// Só sensor e alerta: roda sempre, com ou sem internet.
void loop() {
  aplicarAlcanceBle();
  int32_t distancia_mm = lerDistancia_mm();
  bool sensorOk = saudeSensor.ok();
  Nivel nivel = sensorOk ? classificarMm(distancia_mm, alcanceMaximo_mm) : Nivel::Nenhuma;

  portENTER_CRITICAL(&muxLeitura);
  leituraAtual = {distancia_mm, nivel, sensorOk};
  portEXIT_CRITICAL(&muxLeitura);

  publicarBle(distancia_mm, nivel, sensorOk);

  unsigned long agora = millis();
  if (agora - ultimoLog >= 1000) {
    ultimoLog = agora;
    Serial.printf("Dist: %.2fm | Alcance: %.2fm | Alerta: %s | Sensor: %s | Firebase: %s\r\n",
                  distancia_mm < 0 ? SEM_OBSTACULO : distancia_mm / 1000.0f,
                  alcanceMaximo_mm / 1000.0f, nomeNivel(nivel),
                  sensorOk ? "ok" : "FALHA",
                  firebaseOnline ? "online" : "OFFLINE (alerta segue pelo Bluetooth)");
  }

#ifdef SENSOR_SIMULADO
  delay(30);  // o sensor real já leva ~33 ms por medição
#endif
}
