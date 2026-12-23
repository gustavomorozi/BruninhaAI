import { expect, it } from 'vitest';
import { recorta } from './diarioEscuta';

it('copia a fala mesmo quando o buffer deu a volta', () => {
  const buf = Float32Array.from([0.4, 0.5, 0.2, 0.3]); // posições 4 e 5 já por cima das 0 e 1
  const t = recorta({ buf, rate: 16000 }, 3, 6);
  expect(Array.from(t.pcm, (v) => Math.round((v / 32767) * 10))).toEqual([3, 4, 5]);
  expect(recorta({ buf, rate: 16000 }, 0, 6).pcm).toHaveLength(4); // o que passou foi sobrescrito
});
