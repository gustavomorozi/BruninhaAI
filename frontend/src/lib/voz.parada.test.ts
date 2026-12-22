import { describe, expect, it } from 'vitest';

import { estaParada } from './leve';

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
