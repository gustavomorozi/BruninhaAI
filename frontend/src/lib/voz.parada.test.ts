import { describe, expect, it } from 'vitest';

import { contaComoConversa, estaParada } from './leve';

describe('tela parada', () => {
  it('20 s sem voz, ouvindo ou em espera', () => {
    expect(estaParada('listening', 19_999)).toBe(false);
    expect(estaParada('listening', 20_000)).toBe(true);
    expect(estaParada('idle', 60_000)).toBe(true);
  });
  it('pensando e falando seguem fluidos', () => {
    expect(estaParada('thinking', 60_000)).toBe(false);
    expect(estaParada('speaking', 60_000)).toBe(false);
  });
});

describe('girar sempre', () => {
  it('ligado, nunca repousa', () => {
    expect(estaParada('listening', 60_000, true)).toBe(false);
    expect(estaParada('idle', 60_000, true)).toBe(false);
    expect(estaParada('idle', 60_000, false)).toBe(true);
  });
});

describe('barulho no ambiente', () => {
  it('esperando o nome, música ou TV não seguram a tela acordada', () => {
    expect(contaComoConversa('listening', true, false)).toBe(false);
  });
  it('chamada, falando, pensando ou sem palavra de chamada, conta', () => {
    expect(contaComoConversa('listening', true, true)).toBe(true);
    expect(contaComoConversa('listening', false, false)).toBe(true);
    expect(contaComoConversa('thinking', true, false)).toBe(true);
    expect(contaComoConversa('speaking', true, false)).toBe(true);
  });
});
