import { expect, it, vi } from 'vitest';
import { esperaChamadas } from './chamada';

const roda = async (respostas: (number | 'erro')[]) => {
  const chamou = vi.fn();
  const vistos: number[] = [];
  let parar = () => undefined as void;
  await new Promise<void>((fim) => {
    parar = esperaChamadas(
      async (visto) => {
        vistos.push(visto);
        const r = respostas.shift();
        if (r === undefined) {
          fim();
          return new Promise<Response>(() => undefined);
        }
        if (r === 'erro') throw new Error('sem servidor');
        return new Response(JSON.stringify({ n: r }));
      },
      chamou,
      1,
    );
  });
  parar();
  return { chamadas: chamou.mock.calls.length, vistos };
};

it('aperto de antes de abrir a tela não vale; cada aperto novo chama uma vez', async () => {
  expect(await roda([7, 7, 8, 8, 9])).toEqual({ chamadas: 2, vistos: [-1, 7, 7, 8, 8, 9] });
});

it('servidor reiniciado ou fora do ar não chama sozinho, e volta a funcionar', async () => {
  expect((await roda([5, 'erro', 0, 1])).chamadas).toBe(1);
});
