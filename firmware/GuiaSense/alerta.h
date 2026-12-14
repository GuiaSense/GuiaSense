// alerta.h — Regras de alerta do GuiaSense (lógica pura, sem dependência de hardware).
//
// Este arquivo é compilado tanto no ESP32 quanto no PC (testes unitários em
// firmware/test). As MESMAS regras estão replicadas em:
//   - web:     alerta.js
//   - Android: AlertaVibracao.kt
// Se alterar algo aqui, altere lá também (e rode os testes dos três).
//
// A classificação compara MILÍMETROS INTEIROS (como o sensor mede), e não
// frações de metro em ponto flutuante: assim os três códigos dão exatamente a
// mesma resposta, inclusive na divisa entre dois níveis (ex.: alcance 1,50 m e
// distância 0,60 m é sempre "Média"; em float, 1.5f * 0.40f deixava o valor
// cair de um lado ou de outro conforme a linguagem).
#pragma once

#include <math.h>
#include <stdint.h>

namespace guiasense {

// Faixas de alerta em % do alcance máximo configurado (inteiros: conta exata).
constexpr int32_t PERCENTUAL_FORTE = 40;  // d < 40% do alcance  -> Forte
constexpr int32_t PERCENTUAL_MEDIA = 70;  // d < 70% do alcance  -> Média
                                          // d < 100% do alcance -> Leve

// Mesmas faixas como fração (só para exibir/registrar; NÃO use para comparar).
constexpr float FRACAO_FORTE = PERCENTUAL_FORTE / 100.0f;
constexpr float FRACAO_MEDIA = PERCENTUAL_MEDIA / 100.0f;

// Limites do alcance configurável pelo app (metros e milímetros).
constexpr float ALCANCE_MIN_M = 0.50f;
constexpr float ALCANCE_MAX_M = 2.00f;
constexpr float ALCANCE_PADRAO_M = 1.00f;
constexpr int32_t ALCANCE_MIN_MM = 500;
constexpr int32_t ALCANCE_MAX_MM = 2000;
constexpr int32_t ALCANCE_PADRAO_MM = 1000;

// Acima disso o VL53L0X não é confiável (mesmo em modo longo alcance);
// a biblioteca Pololu devolve ~8190 mm quando não há alvo.
constexpr uint16_t LEITURA_MAX_VALIDA_MM = 2200;

// Valor enviado ao banco quando não há obstáculo detectável.
constexpr float SEM_OBSTACULO = -1.0f;
constexpr int32_t SEM_OBSTACULO_MM = -1;

// Quantos timeouts SEGUIDOS do sensor bastam para declará-lo com falha.
// (Um timeout isolado acontece com sol forte/superfície espelhada; vários
// seguidos significam fio solto ou sensor travado.)
constexpr uint8_t LIMITE_TIMEOUTS_SEGUIDOS = 3;

enum class Nivel : uint8_t { Nenhuma = 0, Leve = 1, Media = 2, Forte = 3 };

// Converte a leitura bruta do sensor em mm, ou SEM_OBSTACULO_MM se inválida.
inline int32_t leituraParaMm(uint16_t mm, bool timeout) {
  if (timeout || mm > LEITURA_MAX_VALIDA_MM) return SEM_OBSTACULO_MM;
  return (int32_t)mm;
}

// Mesma leitura em metros (valor gravado em estado_dispositivo/ultima_distancia).
inline float leituraParaMetros(uint16_t mm, bool timeout) {
  int32_t v = leituraParaMm(mm, timeout);
  return v < 0 ? SEM_OBSTACULO : v / 1000.0f;
}

// Metros -> milímetros inteiros (arredonda; igual ao Math.round do JS e do Kotlin).
inline int32_t metrosParaMm(float metros) {
  return (int32_t)lround((double)metros * 1000.0);
}

// Garante que o alcance vindo do banco esteja dentro da faixa suportada.
// Valores não finitos ou <= 0 voltam ao padrão.
inline float limitarAlcance(float alcance_m) {
  if (!(alcance_m > 0.0f) || alcance_m != alcance_m || isinf(alcance_m)) return ALCANCE_PADRAO_M;
  if (alcance_m < ALCANCE_MIN_M) return ALCANCE_MIN_M;
  if (alcance_m > ALCANCE_MAX_M) return ALCANCE_MAX_M;
  return alcance_m;
}

// Alcance do banco (metros, qualquer valor) -> milímetros dentro da faixa suportada.
inline int32_t alcanceParaMm(float alcance_m) { return metrosParaMm(limitarAlcance(alcance_m)); }

// Classificação exata, em milímetros inteiros. Sem obstáculo = distancia_mm < 0.
inline Nivel classificarMm(int32_t distancia_mm, int32_t alcance_mm) {
  if (distancia_mm < 0 || alcance_mm <= 0) return Nivel::Nenhuma;
  if (distancia_mm * 100 < alcance_mm * PERCENTUAL_FORTE) return Nivel::Forte;
  if (distancia_mm * 100 < alcance_mm * PERCENTUAL_MEDIA) return Nivel::Media;
  if (distancia_mm < alcance_mm) return Nivel::Leve;
  return Nivel::Nenhuma;
}

// Versão em metros (testes e uso geral): converte para mm e usa classificarMm.
inline Nivel classificar(float distancia_m, float alcance_m) {
  if (!(distancia_m >= 0.0f) || isinf(distancia_m)) return Nivel::Nenhuma;  // negativo, NaN, inf
  if (!(alcance_m > 0.0f) || isinf(alcance_m)) return Nivel::Nenhuma;
  return classificarMm(metrosParaMm(distancia_m), metrosParaMm(alcance_m));
}

// Texto gravado em estado_dispositivo/vibracao_atual (contrato com app e web:
// ASCII, sem acento).
inline const char* nomeNivel(Nivel n) {
  switch (n) {
    case Nivel::Forte: return "Forte";
    case Nivel::Media: return "Media";
    case Nivel::Leve:  return "Leve";
    default:           return "Nenhuma";
  }
}

// Saúde do sensor: antes, um VL53L0X desconectado/travado só dava "timeout",
// que virava "sem obstáculo" => o óculos dizia "caminho livre" com o sensor
// morto. Agora timeouts seguidos marcam o sensor como com falha (sensor_ok =
// false no banco) e o app avisa o usuário.
class SaudeSensor {
 public:
  explicit SaudeSensor(uint8_t limite = LIMITE_TIMEOUTS_SEGUIDOS) : limite_(limite) {}

  // Registra o resultado de UMA leitura. Devolve true se ok() mudou por causa dela.
  bool registrar(bool timeout) {
    bool antes = ok();
    if (timeout) {
      if (seguidos_ < 255) seguidos_++;
    } else {
      seguidos_ = 0;
    }
    return antes != ok();
  }

  // Sensor nem chegou a iniciar (ex.: não respondeu no boot): já é falha.
  void marcarFalha() { seguidos_ = limite_; }

  bool ok() const { return seguidos_ < limite_; }
  uint8_t seguidos() const { return seguidos_; }

 private:
  uint8_t limite_;
  uint8_t seguidos_ = 0;
};

// ----------------------------------------------------------------------------
// Pacote Bluetooth (BLE): caminho direto óculos → celular, que funciona SEM
// internet. O app decodifica em ProtocoloBle.kt (mesmos casos de teste).
//   byte 0      versão do protocolo (1)
//   byte 1      nível (0 Nenhuma, 1 Leve, 2 Média, 3 Forte)
//   byte 2      bit 0 = sensor ok | bit 1 = conectado ao Firebase
//   byte 3      reservado (0)
//   bytes 4..5  distância em mm, int16 little-endian (-1 = sem obstáculo)
//   bytes 6..7  alcance máximo em mm, uint16 little-endian
constexpr uint8_t BLE_VERSAO = 1;
constexpr size_t BLE_TAMANHO = 8;
// UUIDs do serviço e da característica (o app procura o óculos por este serviço).
#define GUIASENSE_BLE_SERVICO "6e8f0001-5a1d-4b2c-9f3e-6d7a0c1b2e40"
#define GUIASENSE_BLE_ESTADO  "6e8f0002-5a1d-4b2c-9f3e-6d7a0c1b2e40"

inline void montarPacoteBle(uint8_t out[BLE_TAMANHO], Nivel nivel, int32_t distancia_mm,
                            bool sensorOk, bool online, int32_t alcance_mm) {
  int32_t d = distancia_mm;
  if (d < 0) d = -1;
  if (d > 32767) d = 32767;
  int32_t a = alcance_mm < 0 ? 0 : (alcance_mm > 65535 ? 65535 : alcance_mm);
  out[0] = BLE_VERSAO;
  out[1] = static_cast<uint8_t>(nivel);
  out[2] = (sensorOk ? 0x01 : 0) | (online ? 0x02 : 0);
  out[3] = 0;
  const uint16_t du = static_cast<uint16_t>(static_cast<int16_t>(d));
  out[4] = du & 0xFF;
  out[5] = du >> 8;
  out[6] = a & 0xFF;
  out[7] = (a >> 8) & 0xFF;
}

}  // namespace guiasense
