import { expect, it, vi } from 'vitest';
import { AvisoDoNome, pediuEscuta, seguraEscuta, SO_NOME_DEPOIS_MS, SO_NOME_MS, SOM_SO_NOME_MS, tocarSomDoNome } from './somNome';
import { pedido } from './marca';

function falso(state = 'running') {
  const param = () => ({ value: 0, setValueAtTime: vi.fn(), exponentialRampToValueAtTime: vi.fn() });
  const oscs: { frequency: { value: number }; start: ReturnType<typeof vi.fn>; stop: ReturnType<typeof vi.fn> }[] = [];
  const ganhos: { gain: { value: number } }[] = [];
  const ctx = {
    state, currentTime: 0, destination: {}, resume: vi.fn(async () => undefined),
    createGain: () => { const g = { gain: param(), connect: vi.fn() }; ganhos.push(g); return g; },
    createOscillator: () => { const o = { type: '', frequency: { value: 0 }, connect: vi.fn(), start: vi.fn(), stop: vi.fn() }; oscs.push(o); return o; },
  };
  return { ctx: ctx as unknown as AudioContext, oscs, ganhos, resume: ctx.resume };
}

it('falando tudo direto, não toca no meio da frase', () => {
  vi.useFakeTimers();
  const tocar = vi.fn();
  const a = new AvisoDoNome(tocar, vi.fn());
  expect(a.ouviu(true, 1600)).toBe(SO_NOME_MS); // "Bruninha"
  vi.advanceTimersByTime(500);
  expect(a.ouviu(false, 1600)).toBe(1600); // "Bruninha liga"
  vi.advanceTimersByTime(3000);
  expect(tocar).not.toHaveBeenCalled();
  expect(a.fim()).toBe(false); // quem recebe toca agora, no fim
  vi.useRealTimers();
});

it('só o nome e uma pausa: toca uma vez e espera o pedido', () => {
  vi.useFakeTimers();
  const tocar = vi.fn();
  const esperar = vi.fn();
  const a = new AvisoDoNome(tocar, esperar);
  a.ouviu(true, 1600);
  vi.advanceTimersByTime(SOM_SO_NOME_MS);
  expect(tocar).toHaveBeenCalledTimes(1);
  expect(esperar).toHaveBeenCalledTimes(1);
  a.ouviu(false, 1600); // o pedido chegou depois
  expect(a.fim()).toBe(true);
  expect(a.fim()).toBe(false); // a próxima fala começa do zero
  vi.useRealTimers();
});

it('é curto e sobe de tom', () => {
  const { ctx, oscs, ganhos } = falso();
  tocarSomDoNome(ctx);
  expect(oscs).toHaveLength(4);
  expect(oscs[2].frequency.value).toBeGreaterThan(oscs[0].frequency.value);
  expect(Math.max(...oscs.map((o) => o.stop.mock.calls[0][0] as number))).toBeLessThan(0.5);
  expect(ganhos[0].gain.value).toBeLessThan(0.3);
});

it('acorda o áudio que o navegador deixou parado', () => {
  const { ctx, resume } = falso('suspended');
  tocarSomDoNome(ctx);
  expect(resume).toHaveBeenCalled();
});

it('só a resposta "Pode falar." abre a escuta', () => {
  expect(pediuEscuta('Pode falar.')).toBe(true);
  expect(pediuEscuta(' Pode falar.\n')).toBe(true);
  expect(pediuEscuta('Você pode falar com o suporte.')).toBe(false);
  expect(pediuEscuta('')).toBe(false);
});

it('"Bruninha, me escuta" chega ao servidor sem o nome', () => {
  for (const f of ['Bruninha me escuta', 'Bruninha, me escuta.', 'oi Bruninha me escuta', 'me escuta Bruninha'])
    expect(pedido(f)?.toLowerCase().replace(/\W+$/, '')).toBe('me escuta');
});

it('uma resposta comprida não perde o prazo no meio', () => {
  let ate = 12000; // ela perguntou no instante 0
  for (let t = 10000; t <= 40000; t += 1000) ate = seguraEscuta(ate, 10000, t);
  expect(ate).toBe(46000);
  expect(seguraEscuta(12000, 12500, 12500)).toBe(12000); // começou tarde demais
  expect(seguraEscuta(80000, 0, 70000)).toBe(80000); // passou de um minuto falando: não estica mais
});

it('só o nome, pausa e um pedido comprido: o pedido vale', () => {
  let ate = SO_NOME_DEPOIS_MS; // o nome foi aceito no instante 0
  for (let t = 300; t <= 9500; t += 400) ate = seguraEscuta(ate, 300, t);
  expect(ate).toBeGreaterThan(9500);
});
