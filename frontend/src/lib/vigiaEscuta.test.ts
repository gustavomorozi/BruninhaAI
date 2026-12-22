import { describe, expect, it } from 'vitest';
import { Recuo, VigiaEscuta, volumeRecente } from './vigiaEscuta';

const FALA = 0.05;
const SALA = 0.002;

/** Mede a cada segundo e devolve quando pediu para reabrir (e abre de novo, como a tela faz). */
function roda(v: VigiaEscuta, de: number, ate: number, rms: (s: number) => number, texto = (_: number) => false) {
  const saida: [number, string][] = [];
  for (let s = de; s < ate; s++) {
    const m = v.mede(s * 1000, rms(s));
    if (texto(s)) v.ouviu(s * 1000);
    if (m) {
      saida.push([s, m]);
      v.abriu(s * 1000);
    }
  }
  return saida;
}

describe('vigia da escuta', () => {
  it('reabre quando há fala e não chega texto', () => {
    const v = new VigiaEscuta();
    v.abriu(1000);
    const r = roda(v, 2, 40, (s) => (s > 10 ? FALA : SALA));
    expect(r[0][1]).toBe('travou');
    expect(r[0][0]).toBeLessThan(22);
  });
  it('não mexe enquanto o texto chega', () => {
    const v = new VigiaEscuta();
    v.abriu(1000);
    expect(roda(v, 2, 600, () => FALA, (s) => s % 3 === 0)).toEqual([]);
  });
  it('troca a sessão velha só com a sala quieta', () => {
    const v = new VigiaEscuta();
    v.abriu(1000);
    const r = roda(v, 2, 280, (s) => (s > 200 && s < 260 ? FALA : SALA), (s) => s > 200 && s < 260);
    expect(r).toHaveLength(1);
    expect(r[0][1]).toBe('velha');
    expect(r[0][0]).toBeGreaterThanOrEqual(262);
  });
  it('com música tocando reabre cada vez menos', () => {
    const v = new VigiaEscuta();
    v.abriu(1000);
    v.mede(2000, SALA);
    expect(roda(v, 3, 240, (s) => (s % 4 ? FALA : SALA)).length).toBeLessThanOrEqual(5);
  });
  it('mede o volume através da volta do buffer', () => {
    const b = new Float32Array([1, 1, 0, 0]);
    expect(volumeRecente(b, 6, 2)).toBeCloseTo(1);
    expect(volumeRecente(b, 4, 2)).toBe(0);
    expect(volumeRecente(b, 0, 2)).toBe(0);
  });
});

describe('escuta caindo em laço', () => {
  it('espera cada vez mais, até 8 s, e volta ao normal quando ouve', () => {
    const r = new Recuo();
    expect([1, 2, 3, 4, 5].map(() => r.fim(50, false))).toEqual([0, 0, 250, 500, 1000]);
    for (let i = 0; i < 20; i++) r.fim(50, false);
    expect(r.fim(50, false)).toBe(8000);
    expect(r.fim(50, true)).toBe(0);
    expect(r.fim(50, false)).toBe(0);
  });
  it('sessão longa que acaba reabre na hora', () => {
    const r = new Recuo();
    for (let i = 0; i < 9; i++) r.fim(50, false);
    expect(r.fim(60000, false)).toBe(0);
  });
});
