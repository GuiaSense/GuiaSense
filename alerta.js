// alerta.js — regras de alerta do GuiaSense para a página web.
// Espelho de firmware/GuiaSense/alerta.h e do AlertaVibracao.kt do app.
// Funciona no navegador (window.GuiaSenseAlerta) e no Node (require) para testes.
//
// A classificação compara MILÍMETROS INTEIROS (como o sensor mede), e não
// frações de metro em ponto flutuante: assim os três códigos dão exatamente a
// mesma resposta, inclusive na divisa entre dois níveis (ex.: alcance 1,50 m e
// distância 0,60 m é sempre "Média").
(function (root) {
  'use strict';

  // Faixas em % do alcance configurado (inteiros, para a conta em mm ser exata).
  const PERCENTUAL_FORTE = 40;
  const PERCENTUAL_MEDIA = 70;
  const FRACAO_FORTE = PERCENTUAL_FORTE / 100;
  const FRACAO_MEDIA = PERCENTUAL_MEDIA / 100;
  const ALCANCE_MIN_M = 0.50;
  const ALCANCE_MAX_M = 2.00;
  const ALCANCE_PADRAO_M = 1.00;
  // Sem atualização do dispositivo por mais que isso => consideramos offline.
  const LIMITE_OFFLINE_MS = 5000;
  // Folga para diferença de relógio. Uma "última atualização" mais no futuro do
  // que isso é falsa (ou o relógio do servidor está errado): não vale como ao vivo.
  const TOLERANCIA_FUTURO_MS = 2000;

  const emMm = (metros) => Math.round(metros * 1000);

  /** Classifica em milímetros inteiros. Mesma conta do firmware (classificarMm). */
  function classificarMm(distanciaMm, alcanceMm) {
    if (!Number.isInteger(distanciaMm) || !Number.isInteger(alcanceMm)) return 'Nenhuma';
    if (distanciaMm < 0 || alcanceMm <= 0) return 'Nenhuma';
    if (distanciaMm * 100 < alcanceMm * PERCENTUAL_FORTE) return 'Forte';
    if (distanciaMm * 100 < alcanceMm * PERCENTUAL_MEDIA) return 'Media';
    if (distanciaMm < alcanceMm) return 'Leve';
    return 'Nenhuma';
  }

  /** Retorna 'Forte' | 'Media' | 'Leve' | 'Nenhuma' (mesmo texto que o firmware grava). */
  function classificar(distanciaM, alcanceM) {
    if (typeof distanciaM !== 'number' || !isFinite(distanciaM) || distanciaM < 0) return 'Nenhuma';
    if (typeof alcanceM !== 'number' || !isFinite(alcanceM) || !(alcanceM > 0)) return 'Nenhuma';
    return classificarMm(emMm(distanciaM), emMm(alcanceM));
  }

  function faixas(alcanceM) {
    return { forte: alcanceM * FRACAO_FORTE, media: alcanceM * FRACAO_MEDIA, leve: alcanceM };
  }

  function limitarAlcance(alcanceM) {
    const v = Number(alcanceM);
    if (!isFinite(v) || v <= 0) return ALCANCE_PADRAO_M;
    return Math.min(ALCANCE_MAX_M, Math.max(ALCANCE_MIN_M, v));
  }

  /**
   * Online se a última atualização (hora do servidor, ms) for recente.
   * Horário no futuro (além da tolerância) NÃO conta: um estado forjado com
   * "ultima_atualizacao" adiantada ficaria "ao vivo" para sempre.
   */
  function estaOnline(ultimaAtualizacaoMs, agoraServidorMs, limiteMs) {
    if (typeof ultimaAtualizacaoMs !== 'number' || !isFinite(ultimaAtualizacaoMs)) return false;
    const idade = agoraServidorMs - ultimaAtualizacaoMs;
    return idade >= -TOLERANCIA_FUTURO_MS && idade <= (limiteMs || LIMITE_OFFLINE_MS);
  }

  const ROTULOS = {
    Forte: 'Forte 🔴',
    Media: 'Média 🟠',
    Leve: 'Leve 🟡',
    Nenhuma: 'Nenhuma ⚪',
  };
  function rotulo(nivel) { return ROTULOS[nivel] || ROTULOS.Nenhuma; }

  // Fração de 0 a 1 para a barra de intensidade (quanto mais perto, mais cheia).
  function intensidade(distanciaM, alcanceM) {
    if (typeof distanciaM !== 'number' || distanciaM < 0 || !(alcanceM > 0)) return 0;
    return Math.min(1, Math.max(0, 1 - distanciaM / alcanceM));
  }

  const api = {
    FRACAO_FORTE, FRACAO_MEDIA, PERCENTUAL_FORTE, PERCENTUAL_MEDIA,
    ALCANCE_MIN_M, ALCANCE_MAX_M, ALCANCE_PADRAO_M, LIMITE_OFFLINE_MS, TOLERANCIA_FUTURO_MS,
    classificar, classificarMm, faixas, limitarAlcance, estaOnline, rotulo, intensidade,
  };

  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else root.GuiaSenseAlerta = api;
})(typeof window !== 'undefined' ? window : globalThis);
