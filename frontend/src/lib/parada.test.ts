import { describe, expect, it } from 'vitest';

import { PALAVRA_PARAR, ouviuParada } from './parada';

const FALA = 'A previsão para amanhã é de sol, com máxima de trinta graus.';
const para = (ouvido: string, escolha = PALAVRA_PARAR, comNome: string | null = null, falando = FALA) => ouviuParada(ouvido, falando, escolha, comNome);

describe('palavra que faz ela parar de falar', () => {
  it('sozinha, repetida ou colada na voz dela', () => {
    for (const s of ['stop', 'Stop!', 'stop stop', 'a previsão para amanhã stop', 'a previsão stop para amanhã é de sol']) expect(para(s), s).toBe(true);
  });
  it('do jeito que o reconhecimento em português escreve', () => {
    for (const s of ['istop', 'estop', 'amanhã é de sol estope']) expect(para(s), s).toBe(true);
  });
  it('a voz dela sozinha, ou conversa da sala, não para', () => {
    for (const s of [FALA, 'a previsão para', 'vamos para o estopim', 'nonstop', '']) expect(para(s), s).toBe(false);
  });
  it('se a resposta dela tem a palavra, pode ser eco', () => {
    expect(para('a música é stop', PALAVRA_PARAR, null, 'A música é Stop, dos anos 90.')).toBe(false);
  });
  it('com o nome: só quando o pedido é parar', () => {
    expect(para('Bruninha stop', PALAVRA_PARAR, 'stop')).toBe(true);
    expect(para('Bruninha toca Stop', PALAVRA_PARAR, 'toca Stop')).toBe(false);
  });
  it('outra palavra escolhida na tela, ou várias', () => {
    expect(para('amanhã é de sol já chega', 'já chega, silêncio')).toBe(true);
    expect(para('silencio', 'já chega, silêncio')).toBe(true);
    expect(para('stop', 'já chega')).toBe(false);
    expect(para('stop', '  ,')).toBe(true);
  });
});
