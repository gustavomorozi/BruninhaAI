import { describe, expect, it } from 'vitest';
import { EMENDA_MS, ehEmenda } from './emenda';

describe('emenda: o resto do pedido, dito depois da pausa', () => {
  it('aceita a continuação logo em seguida', () => {
    for (const t of ['e desligar o ar condicionado', 'também desliga o ar', 'e depois liga a luz', 'aí apaga a fita'])
      expect(ehEmenda(t, 3000, 1000)).toBe(true);
  });
  it('sem ligação, sem ordem, tarde demais ou sem fala antes: continua exigindo o nome', () => {
    expect(ehEmenda('desliga o ar', 3000, 1000)).toBe(false);
    expect(ehEmenda('e aí ele falou que ligação ruim', 3000, 1000)).toBe(false);
    expect(ehEmenda('e desliga o ar', 1001 + EMENDA_MS, 1000)).toBe(false);
    expect(ehEmenda('e desliga o ar', 3000, 0)).toBe(false);
  });
});
