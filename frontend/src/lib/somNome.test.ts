import { expect, it, vi } from 'vitest';
import { tocarSomDoNome } from './somNome';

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
