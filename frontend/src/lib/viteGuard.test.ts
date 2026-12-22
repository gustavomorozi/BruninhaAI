import { describe, expect, it } from 'vitest';
import { cspFor, omniAllowed } from '../../vite-guard';

const tela = {
  host: 'localhost:5173', origin: 'http://localhost:5173',
  'sec-fetch-site': 'same-origin', 'content-type': 'application/json',
};
const ROTA = '/omni/v1/chat/completions';

describe('proxy /omni, que leva a chave do OmniRoute', () => {
  it('aceita só o pedido que a tela faz', () => {
    expect(omniAllowed('POST', ROTA, tela)).toBe(true);
    expect(omniAllowed('POST', ROTA, { ...tela, host: '127.0.0.1:5180', origin: 'http://127.0.0.1:5180' })).toBe(true);
    expect(omniAllowed('POST', ROTA, { ...tela, 'sec-fetch-site': undefined })).toBe(true);
  });

  it.each([
    { origin: 'https://ruim.example' }, { origin: 'null' }, { origin: undefined },
    { origin: 'http://localhost:3000' }, { origin: 'http://127.0.0.1:5173' },
    { host: 'ruim.example:5173', origin: 'http://ruim.example:5173' },
    { host: 'localhost.ruim.example', origin: 'http://localhost.ruim.example' },
    { 'sec-fetch-site': 'cross-site' }, { 'sec-fetch-site': 'same-site' },
    { 'content-type': 'text/plain' }, { 'content-type': undefined },
  ])('recusa %o', (troca) => {
    expect(omniAllowed('POST', ROTA, { ...tela, ...troca })).toBe(false);
  });

  it.each([
    ['GET', ROTA], ['DELETE', ROTA], ['OPTIONS', ROTA], ['POST', '/omni/v1/models'], ['POST', '/omni/api/keys'],
    ['POST', '/omnix'], ['POST', `${ROTA}/../../api/keys`], ['POST', `${ROTA}?x=1`], ['POST', '/omni/v1/chat%2Fcompletions'],
  ])('recusa %s %s', (metodo, url) => expect(omniAllowed(metodo, url, tela)).toBe(false));
});

describe('CSP servida pelo Vite', () => {
  const parte = (csp: string, nome: string) => csp.split('; ').find((p) => p.startsWith(`${nome} `)) ?? '';

  it('a tela não carrega imagem de fora, e mantém voz, WebSocket e o iframe do humanoide', () => {
    const csp = cspFor('/ultron?x=/sentinel/');
    expect(parte(csp, 'img-src')).toBe("img-src 'self' data: blob:");
    expect(parte(csp, 'media-src')).toContain('blob:');
    expect(parte(csp, 'connect-src')).toContain('ws://localhost:*');
    expect(parte(csp, 'frame-src')).toContain('http://127.0.0.1:*');
    expect(csp).not.toContain('https:');
  });

  it('só as duas páginas em iframe alcançam a CDN, e VITE_API_URL entra sozinho', () => {
    expect(cspFor('/sentinel/index.html')).toContain('https://cdn.jsdelivr.net');
    expect(cspFor('/vision-tracker/index.html')).toContain('https://storage.googleapis.com');
    expect(parte(cspFor('/', 'https://pc.exemplo.com/v1'), 'connect-src')).toContain(' https://pc.exemplo.com wss://pc.exemplo.com');
  });
});
