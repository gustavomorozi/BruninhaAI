import { expect, it } from 'vitest';
import { OuvidoMudo, picoRecente } from './ouvidoMudo';

const roda = (o: OuvidoMudo, de: number, ate: number, pico: number) => {
  const s: number[] = [];
  for (let t = de; t < ate; t++) if (o.mede(t * 1000, pico)) s.push(t);
  return s;
};

it('silêncio absoluto reabre, e insiste cada vez menos', () => {
  expect(roda(new OuvidoMudo(), 1, 120, 0)).toEqual([9, 24, 54, 114]);
});
it('sala quieta tem ruído: nunca reabre', () => {
  expect(roda(new OuvidoMudo(), 1, 600, 0.0005)).toEqual([]);
});
it('voltou o som: recomeça do zero', () => {
  const o = new OuvidoMudo();
  roda(o, 1, 60, 0);
  o.mede(60000, 0.01);
  expect(roda(o, 61, 75, 0)).toEqual([69]);
});
it('tempo sem ouvir não conta', () => {
  const o = new OuvidoMudo();
  roda(o, 1, 7, 0);
  o.pausa();
  expect(roda(o, 30, 37, 0)).toEqual([]);
});
it('pico olha só o trecho pedido do buffer circular', () => {
  const b = new Float32Array([0, 0.5, 0, -0.2]);
  expect(picoRecente(b, 6, 2)).toBeCloseTo(0.5);
  expect(picoRecente(b, 4, 1)).toBeCloseTo(0.2);
  expect(picoRecente(b, 0, 3)).toBe(0);
});
