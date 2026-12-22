import { afterEach, expect, it, vi } from 'vitest';
// @ts-expect-error módulo sem tipos
import { salvoNoServidor } from '../../ha-ponte.mjs';

afterEach(() => (vi.unstubAllGlobals(), vi.unstubAllEnvs()));

it('a ponte segue o endereço salvo na tela, não o do início', async () => {
  vi.stubEnv('HOME_ASSISTANT_URL', 'http://antiga.exemplo:8123');
  const responder = (valor: string) =>
    vi.stubGlobal('fetch', async () => new Response(JSON.stringify({ opcoes: [{ chave: 'HOME_ASSISTANT_URL', valor }] })));
  responder('http://casa.exemplo:8123');
  expect((await salvoNoServidor('http://localhost:8000')).host).toBe('casa.exemplo:8123');
  responder('');
  expect(await salvoNoServidor('http://localhost:8000')).toBeNull();
  vi.stubGlobal('fetch', async () => Promise.reject(new Error('fora')));
  expect((await salvoNoServidor('http://localhost:8000')).host).toBe('antiga.exemplo:8123');
});
