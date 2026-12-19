// Testes da lógica de alerta (rodam no PC): pio test -e native
#include <math.h>
#include <unity.h>
#include "alerta.h"

using namespace guiasense;

void setUp() {}
void tearDown() {}

void test_faixas_com_alcance_1m() {
  TEST_ASSERT_EQUAL(Nivel::Forte, classificar(0.00f, 1.00f));
  TEST_ASSERT_EQUAL(Nivel::Forte, classificar(0.39f, 1.00f));
  TEST_ASSERT_EQUAL(Nivel::Media, classificar(0.40f, 1.00f));  // limite: 40% já é Média
  TEST_ASSERT_EQUAL(Nivel::Media, classificar(0.69f, 1.00f));
  TEST_ASSERT_EQUAL(Nivel::Leve, classificar(0.70f, 1.00f));
  TEST_ASSERT_EQUAL(Nivel::Leve, classificar(0.99f, 1.00f));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(1.00f, 1.00f));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(1.80f, 1.00f));
}

void test_faixas_escalam_com_alcance() {
  // Alcance 1,50 m -> Forte < 0,60 | Média < 1,05 | Leve < 1,50
  TEST_ASSERT_EQUAL(Nivel::Forte, classificar(0.59f, 1.50f));
  TEST_ASSERT_EQUAL(Nivel::Media, classificar(1.00f, 1.50f));
  TEST_ASSERT_EQUAL(Nivel::Leve, classificar(1.20f, 1.50f));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(1.60f, 1.50f));
}

void test_sem_obstaculo_nunca_alerta() {
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(SEM_OBSTACULO, 2.00f));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(0.10f, 0.0f));
}

void test_leitura_do_sensor() {
  TEST_ASSERT_EQUAL_FLOAT(0.5f, leituraParaMetros(500, false));
  TEST_ASSERT_EQUAL_FLOAT(SEM_OBSTACULO, leituraParaMetros(500, true));    // timeout
  TEST_ASSERT_EQUAL_FLOAT(SEM_OBSTACULO, leituraParaMetros(8190, false));  // sem alvo
  TEST_ASSERT_EQUAL_FLOAT(SEM_OBSTACULO, leituraParaMetros(2201, false));
  TEST_ASSERT_EQUAL_FLOAT(2.2f, leituraParaMetros(2200, false));
}

void test_limitar_alcance() {
  TEST_ASSERT_EQUAL_FLOAT(1.0f, limitarAlcance(1.0f));
  TEST_ASSERT_EQUAL_FLOAT(ALCANCE_MIN_M, limitarAlcance(0.1f));
  TEST_ASSERT_EQUAL_FLOAT(ALCANCE_MAX_M, limitarAlcance(5.0f));
  TEST_ASSERT_EQUAL_FLOAT(ALCANCE_PADRAO_M, limitarAlcance(0.0f));
  TEST_ASSERT_EQUAL_FLOAT(ALCANCE_PADRAO_M, limitarAlcance(-3.0f));
}

void test_nomes_do_contrato_com_app() {
  TEST_ASSERT_EQUAL_STRING("Forte", nomeNivel(Nivel::Forte));
  TEST_ASSERT_EQUAL_STRING("Media", nomeNivel(Nivel::Media));
  TEST_ASSERT_EQUAL_STRING("Leve", nomeNivel(Nivel::Leve));
  TEST_ASSERT_EQUAL_STRING("Nenhuma", nomeNivel(Nivel::Nenhuma));
}

// Regressão do ID 91: em float, alcance 1,50 m e distância 0,60 m (exatamente 40%)
// caía de um lado ou do outro conforme a conta. Em mm inteiros é sempre Média.
void test_divisas_exatas_em_mm() {
  // Alcance 1500 mm: Forte < 600 | Média < 1050 | Leve < 1500
  TEST_ASSERT_EQUAL(Nivel::Forte, classificarMm(599, 1500));
  TEST_ASSERT_EQUAL(Nivel::Media, classificarMm(600, 1500));
  TEST_ASSERT_EQUAL(Nivel::Media, classificarMm(1049, 1500));
  TEST_ASSERT_EQUAL(Nivel::Leve, classificarMm(1050, 1500));
  TEST_ASSERT_EQUAL(Nivel::Leve, classificarMm(1499, 1500));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificarMm(1500, 1500));
  // Mesma divisa pela versão em metros (a conversão arredonda para mm).
  TEST_ASSERT_EQUAL(Nivel::Media, classificar(0.60f, 1.50f));
  TEST_ASSERT_EQUAL(Nivel::Leve, classificar(1.05f, 1.50f));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(1.50f, 1.50f));
  // Alcances nos extremos permitidos
  TEST_ASSERT_EQUAL(Nivel::Media, classificarMm(200, 500));   // 40% de 500
  TEST_ASSERT_EQUAL(Nivel::Forte, classificarMm(199, 500));
  TEST_ASSERT_EQUAL(Nivel::Leve, classificarMm(1400, 2000));  // 70% de 2000
  TEST_ASSERT_EQUAL(Nivel::Media, classificarMm(1399, 2000));
}

void test_classificar_mm_entradas_invalidas() {
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificarMm(SEM_OBSTACULO_MM, 1000));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificarMm(100, 0));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificarMm(100, -5));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(NAN, 1.0f));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(0.5f, NAN));
  TEST_ASSERT_EQUAL(Nivel::Nenhuma, classificar(INFINITY, 1.0f));
}

void test_alcance_do_banco_em_mm() {
  TEST_ASSERT_EQUAL_INT32(1000, alcanceParaMm(1.0f));
  TEST_ASSERT_EQUAL_INT32(1500, alcanceParaMm(1.5f));
  TEST_ASSERT_EQUAL_INT32(ALCANCE_MIN_MM, alcanceParaMm(0.1f));
  TEST_ASSERT_EQUAL_INT32(ALCANCE_MAX_MM, alcanceParaMm(9.0f));
  TEST_ASSERT_EQUAL_INT32(ALCANCE_PADRAO_MM, alcanceParaMm(NAN));
  TEST_ASSERT_EQUAL_INT32(ALCANCE_PADRAO_MM, alcanceParaMm(INFINITY));
  TEST_ASSERT_EQUAL_INT32(ALCANCE_PADRAO_MM, alcanceParaMm(-1.0f));
}

void test_leitura_em_mm() {
  TEST_ASSERT_EQUAL_INT32(500, leituraParaMm(500, false));
  TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, leituraParaMm(500, true));
  TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, leituraParaMm(8190, false));
  TEST_ASSERT_EQUAL_INT32(2200, leituraParaMm(2200, false));
  TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, leituraParaMm(2201, false));
}

// Regressão: sensor desconectado virava "sem obstáculo" (caminho livre) para sempre.
void test_saude_do_sensor() {
  SaudeSensor s;
  TEST_ASSERT_TRUE(s.ok());
  TEST_ASSERT_FALSE(s.registrar(true));   // 1º timeout: ainda ok
  TEST_ASSERT_FALSE(s.registrar(true));   // 2º
  TEST_ASSERT_TRUE(s.ok());
  TEST_ASSERT_TRUE(s.registrar(true));    // 3º seguido: passa a falha (mudou)
  TEST_ASSERT_FALSE(s.ok());
  TEST_ASSERT_FALSE(s.registrar(true));   // continua falho (não "mudou" de novo)
  TEST_ASSERT_TRUE(s.registrar(false));   // uma leitura boa recupera (mudou)
  TEST_ASSERT_TRUE(s.ok());
}

void test_timeouts_nao_seguidos_nao_derrubam_o_sensor() {
  SaudeSensor s;
  for (int i = 0; i < 50; i++) {
    s.registrar(true);
    s.registrar(true);
    s.registrar(false);  // uma boa no meio zera a contagem
  }
  TEST_ASSERT_TRUE(s.ok());
}

void test_sensor_que_nao_iniciou_e_falha() {
  SaudeSensor s;
  s.marcarFalha();
  TEST_ASSERT_FALSE(s.ok());
  s.registrar(false);
  TEST_ASSERT_TRUE(s.ok());
}

// Pacote BLE: os MESMOS vetores estão em ProtocoloBleTest.kt (app).
void test_pacote_ble() {
  uint8_t p[BLE_TAMANHO];
  montarPacoteBle(p, Nivel::Forte, 350, true, false, 1500);
  const uint8_t a[] = {1, 3, 0x01, 0, 0x5E, 0x01, 0xDC, 0x05};
  TEST_ASSERT_EQUAL_UINT8_ARRAY(a, p, BLE_TAMANHO);
  montarPacoteBle(p, Nivel::Nenhuma, SEM_OBSTACULO_MM, true, true, 1000);
  const uint8_t b[] = {1, 0, 0x03, 0, 0xFF, 0xFF, 0xE8, 0x03};
  TEST_ASSERT_EQUAL_UINT8_ARRAY(b, p, BLE_TAMANHO);
  montarPacoteBle(p, Nivel::Nenhuma, SEM_OBSTACULO_MM, false, false, 2000);  // sensor com falha
  const uint8_t c[] = {1, 0, 0x00, 0, 0xFF, 0xFF, 0xD0, 0x07};
  TEST_ASSERT_EQUAL_UINT8_ARRAY(c, p, BLE_TAMANHO);
}

// Mesmos vetores em ProtocoloBleTest.kt (app).
void test_pacote_alcance_ble() {
  const uint8_t a[] = {1, 0xDC, 0x05};
  TEST_ASSERT_EQUAL_INT32(1500, lerPacoteAlcance(a, 3));
  const uint8_t min[] = {1, 0xF4, 0x01}, max[] = {1, 0xD0, 0x07};
  TEST_ASSERT_EQUAL_INT32(500, lerPacoteAlcance(min, 3));
  TEST_ASSERT_EQUAL_INT32(2000, lerPacoteAlcance(max, 3));
  const uint8_t baixo[] = {1, 0xF3, 0x01}, alto[] = {1, 0xD1, 0x07}, versao[] = {2, 0xDC, 0x05};
  TEST_ASSERT_EQUAL_INT32(-1, lerPacoteAlcance(baixo, 3));
  TEST_ASSERT_EQUAL_INT32(-1, lerPacoteAlcance(alto, 3));
  TEST_ASSERT_EQUAL_INT32(-1, lerPacoteAlcance(versao, 3));
  TEST_ASSERT_EQUAL_INT32(-1, lerPacoteAlcance(a, 2));
  TEST_ASSERT_EQUAL_INT32(-1, lerPacoteAlcance(nullptr, 3));
}

// Fantasmas reais medidos com o caminho livre (mm, sinal fraco): nunca viram alerta.
void test_filtro_ignora_fantasmas() {
  const int32_t f[] = {292, 250, 143, 433, 305, 351, 158, 971, 52, 343, 122, 69, 327, 93, 186, 508, 0, 22};
  FiltroDistancia filtro;
  for (int volta = 0; volta < 20; volta++)
    for (int32_t mm : f) {
      TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, filtro.filtrar(mm, 15));
      for (int i = 0; i < 2; i++) TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, filtro.filtrar(SEM_OBSTACULO_MM, 5));
    }
}

void test_filtro_confirma_obstaculo_forte_em_2_leituras() {
  FiltroDistancia f;
  TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, f.filtrar(553, 105));
  TEST_ASSERT_EQUAL_INT32(496, f.filtrar(496, 157));
  TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, FiltroDistancia().filtrar(0, 500));  // uma só nunca basta
}

// Segurança: objeto escuro (sinal fraco) tem de ser avisado, mesmo se aproximando.
void test_filtro_confirma_objeto_escuro_em_5_leituras() {
  FiltroDistancia f;
  int32_t d = SEM_OBSTACULO_MM;
  for (int i = 0; i < 5; i++) {
    TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, d);
    d = f.filtrar(900 - i * 50, 15);
  }
  TEST_ASSERT_EQUAL_INT32(700, d);
}

void test_filtro_segura_falha_curta_e_depois_libera() {
  FiltroDistancia f;
  f.filtrar(400, 200);
  TEST_ASSERT_EQUAL_INT32(400, f.filtrar(400, 200));
  for (int i = 0; i < 3; i++) TEST_ASSERT_EQUAL_INT32(400, f.filtrar(SEM_OBSTACULO_MM, 0));
  for (int i = 0; i < 10; i++) f.filtrar(SEM_OBSTACULO_MM, 0);
  TEST_ASSERT_EQUAL_INT32(SEM_OBSTACULO_MM, f.filtrar(SEM_OBSTACULO_MM, 0));
}

int main(int, char**) {
  UNITY_BEGIN();
  RUN_TEST(test_faixas_com_alcance_1m);
  RUN_TEST(test_faixas_escalam_com_alcance);
  RUN_TEST(test_sem_obstaculo_nunca_alerta);
  RUN_TEST(test_leitura_do_sensor);
  RUN_TEST(test_limitar_alcance);
  RUN_TEST(test_nomes_do_contrato_com_app);
  RUN_TEST(test_divisas_exatas_em_mm);
  RUN_TEST(test_classificar_mm_entradas_invalidas);
  RUN_TEST(test_alcance_do_banco_em_mm);
  RUN_TEST(test_leitura_em_mm);
  RUN_TEST(test_saude_do_sensor);
  RUN_TEST(test_timeouts_nao_seguidos_nao_derrubam_o_sensor);
  RUN_TEST(test_sensor_que_nao_iniciou_e_falha);
  RUN_TEST(test_pacote_ble);
  RUN_TEST(test_pacote_alcance_ble);
  RUN_TEST(test_filtro_ignora_fantasmas);
  RUN_TEST(test_filtro_confirma_obstaculo_forte_em_2_leituras);
  RUN_TEST(test_filtro_confirma_objeto_escuro_em_5_leituras);
  RUN_TEST(test_filtro_segura_falha_curta_e_depois_libera);
  return UNITY_END();
}
