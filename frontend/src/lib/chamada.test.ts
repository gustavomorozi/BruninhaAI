import { expect, it, vi } from 'vitest';
import { esperaChamadas, segundosDeContinuacao } from './chamada';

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
      undefined,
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

it('avisa quando a fala do microfone do controle chega, uma vez por fala', async () => {
  const respostas = [
    { n: 3, fora: false, som: 1 },
    { n: 4, fora: true, som: 1 },
    { n: 4, fora: false, som: 2 },
    { n: 5, fora: false, som: 2 },
  ];
  const passos: string[] = [];
  let parar = () => undefined as void;
  await new Promise<void>((fim) => {
    parar = esperaChamadas(
      async () => {
        const r = respostas.shift();
        if (!r) {
          fim();
          return new Promise<Response>(() => undefined);
        }
        return new Response(JSON.stringify(r));
      },
      (fora) => passos.push(fora ? 'chamou de fora' : 'chamou'),
      () => passos.push('falou'),
      1,
    );
  });
  parar();
  expect(passos).toEqual(['chamou de fora', 'falou', 'chamou']);
});

it('só pede continuação ao controle se ela ainda estiver esperando', () => {
  expect(segundosDeContinuacao('listening', 21000, 1000)).toBe(20);
  expect(segundosDeContinuacao('listening', 2000, 1000)).toBe(0);
  expect(segundosDeContinuacao('listening', 0, 1000)).toBe(0);
  expect(segundosDeContinuacao('speaking', 21000, 1000)).toBe(0);
});
