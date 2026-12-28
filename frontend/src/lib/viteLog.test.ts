import { expect, it, vi } from 'vitest';
import { semRepetir } from '../../vite-log';

it('falha de ligação repetida sai uma vez por minuto; os outros erros saem sempre', () => {
  let t = 0;
  const escrever = vi.fn((_msg: string) => {});
  const erro = semRepetir(escrever, () => t);
  erro('http proxy error: /v1/ultron/stats');
  erro('http proxy error: /v1/ultron/presence');
  erro('Internal server error');
  erro('Internal server error');
  expect(escrever).toHaveBeenCalledTimes(3);
  t = 60_000;
  erro('ws proxy socket error:');
  expect(escrever).toHaveBeenCalledTimes(4);
});
