import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { guardarLugar, lerLugar, ligarArrasto, lugarDe } from './arrastarViva';

const memoria = new Map<string, string>();
beforeEach(() => {
  memoria.clear();
  vi.stubGlobal('localStorage', {
    getItem: (k: string) => memoria.get(k) ?? null,
    setItem: (k: string, v: string) => void memoria.set(k, v),
    removeItem: (k: string) => void memoria.delete(k),
  });
  vi.stubGlobal('window', { innerWidth: 1000, innerHeight: 600 });
});
afterEach(() => vi.unstubAllGlobals());

/** Ela de mentira, 100x100, no canto de baixo à direita (centro em 950, 550). */
function montar() {
  const estilo: Record<string, string> = {};
  const alca = Object.assign(new EventTarget(), {
    offsetWidth: 100, offsetHeight: 100, setPointerCapture: () => {},
    getBoundingClientRect: () => {
      const x = estilo['--vx'] === undefined ? 900 : Number(estilo['--vx']) * 900;
      const y = estilo['--vy'] === undefined ? 500 : Number(estilo['--vy']) * 500;
      return { left: x, top: y, width: 100, height: 100 };
    },
  });
  const ela = { dataset: {} as Record<string, string>, style: { setProperty: (k: string, v: string) => (estilo[k] = v) }, querySelector: () => alca };
  const desligar = ligarArrasto(ela as unknown as HTMLElement);
  const toques = vi.fn();
  const manda = (tipo: string, d: object = {}) => {
    let parou = false;
    const e = Object.assign(new Event(tipo, { cancelable: true }), { pointerId: 1, button: 0, detail: 1, ...d });
    e.stopPropagation = () => void (parou = true);
    alca.dispatchEvent(e);
    if (tipo === 'click' && !parou) toques(); // quem ouve o toque está mais acima
  };
  const gesto = (x: number, y: number) => {
    manda('pointerdown', { clientX: 950, clientY: 550 });
    manda('pointermove', { clientX: x, clientY: y });
    manda('lostpointercapture');
    manda('click');
  };
  return { ela, estilo, gesto, manda, toques, desligar };
}

describe('ela pequena vai para onde arrastam', () => {
  it('nunca sai da tela', () => {
    expect(lugarDe({ x: -500, y: 9999 }, 100, 100, 1000, 600)).toEqual({ x: 0, y: 1 });
    expect(lugarDe({ x: 500, y: 300 }, 100, 100, 1000, 600)).toEqual({ x: 0.5, y: 0.5 });
    expect(lugarDe({ x: 10, y: 10 }, 300, 300, 200, 200)).toEqual({ x: 0.5, y: 0.5 }); // maior que a janela
  });

  it('arrastar muda e guarda o lugar, sem contar como toque', () => {
    const { ela, estilo, gesto, toques } = montar();
    expect(ela.dataset.solta).toBeUndefined();
    gesto(50, 50);
    expect(estilo).toEqual({ '--vx': '0', '--vy': '0' });
    expect(ela.dataset).toEqual({ solta: 'esquerda alto' });
    expect(lerLugar()).toEqual({ x: 0, y: 0 });
    expect(toques).not.toHaveBeenCalled();
    expect(montar().ela.dataset.solta).toBe('esquerda alto'); // abre no mesmo lugar
  });

  it('dedo que treme um pouco ainda é toque', () => {
    const { ela, gesto, toques } = montar();
    gesto(955, 546);
    expect(toques).toHaveBeenCalledTimes(1);
    expect(ela.dataset.solta).toBeUndefined();
    expect(lerLugar()).toBeNull();
  });

  it('as setas do teclado também movem', () => {
    const { ela, manda } = montar();
    manda('keydown', { key: 'ArrowLeft' });
    expect(lerLugar()!.x).toBeCloseTo(868 / 900);
    expect(ela.dataset.solta).toBe('direita baixo');
  });

  it('voltar ao canto e lugar estragado', () => {
    guardarLugar({ x: 0.2, y: 0.3 });
    guardarLugar(null);
    expect(lerLugar()).toBeNull();
    for (const ruim of ['{', '{"x":"a","y":1}', '[]', '{"x":null,"y":0}']) {
      memoria.set('bruninha.vivaLugar', ruim);
      expect(lerLugar()).toBeNull();
    }
  });
});
