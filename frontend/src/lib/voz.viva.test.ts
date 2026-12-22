import { describe, expect, it } from 'vitest';

import { bandejaFalando, deveInterromper, estaPresa, nomeInterrompe, soAvisoOnline, toqueNoDesenho } from './voz';

describe('nomeInterrompe', () => {
  const falando = 'Hoje o dia está ensolarado, com poucas nuvens.';
  it('nome com frase curta ou só o nome interrompe', () => {
    expect(nomeInterrompe('Bruninha, que horas são', falando)).toBe(true);
    expect(nomeInterrompe('Bruninha', '')).toBe(true);
  });
  it('TV sem o nome não interrompe', () => {
    expect(nomeInterrompe('e agora as notícias do esporte', falando)).toBe(false);
  });
  it('eco: a resposta dela contém o nome', () => {
    expect(nomeInterrompe('eu sou a Bruninha', 'Eu sou a Bruninha, sua assistente.')).toBe(false);
  });
});

describe('estaPresa', () => {
  it('40 s pensando ou 90 s falando sem progresso', () => {
    expect(estaPresa('thinking', 0, 39_999)).toBe(false);
    expect(estaPresa('thinking', 0, 40_000)).toBe(true);
    expect(estaPresa('speaking', 0, 60_000)).toBe(false);
    expect(estaPresa('speaking', 0, 90_000)).toBe(true);
  });
  it('não conta com ferramenta em uso nem quando está ouvindo', () => {
    expect(estaPresa('thinking', 1, 600_000)).toBe(false);
    expect(estaPresa('listening', 0, 600_000)).toBe(false);
  });
});

describe('toqueNoDesenho', () => {
  it('com mãos livres ouvindo, chama em vez de desligar', () => {
    expect(toqueNoDesenho(true, true, 'listening')).toBe('chamar');
  });
  it('nos outros casos vale o que o botão faz', () => {
    expect(toqueNoDesenho(true, true, 'speaking')).toBe('botao');
    expect(toqueNoDesenho(true, false, 'idle')).toBe('botao');
    expect(toqueNoDesenho(false, true, 'listening')).toBe('botao');
  });
});

describe('interromper desligado, bandeja falando e aviso "online"', () => {
  it('o nome interrompe mesmo com a opção desligada; sem o nome, só com ela ligada', () => {
    expect(deveInterromper('Bruninha, que horas são', 'Hoje faz sol.', false, false)).toBe(true);
    expect(deveInterromper('espera', 'Hoje faz sol.', false, true)).toBe(false);
    expect(deveInterromper('espera', 'Hoje faz sol.', true, true)).toBe(true);
  });
  it('ignora o que chega enquanto a bandeja fala', () => {
    expect(bandejaFalando(1000, 2000)).toBe(true);
    expect(bandejaFalando(1000, 2500)).toBe(false);
  });
  it('só "online" não é pedido', () => {
    expect(soAvisoOnline('online.')).toBe(true);
    expect(soAvisoOnline('o PC está online?')).toBe(false);
  });
});
