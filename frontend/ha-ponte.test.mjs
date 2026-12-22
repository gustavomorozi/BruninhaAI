import http from 'node:http';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';

import { endereco, haPonte } from './ha-ponte.mjs';

const ouvir = (s) => new Promise((ok) => s.listen(0, '127.0.0.1', () => ok(s.address().port)));
let casa, ponte, porta, recebido;

beforeAll(async () => {
  casa = http.createServer((req, res) => {
    recebido = req.headers;
    res.writeHead(200, { 'x-frame-options': 'SAMEORIGIN', 'content-security-policy': "img-src 'self'; frame-ancestors 'none'" });
    res.end('ha');
  });
  const alvo = endereco(`http://127.0.0.1:${await ouvir(casa)}`);
  ponte = haPonte({ target: () => alvo, hud: () => ['http://localhost:5173'] });
  porta = await ouvir(ponte);
});
afterAll(() => {
  casa.close();
  ponte.close();
});

const pedir = (headers) =>
  new Promise((ok, falha) =>
    http.get({ host: '127.0.0.1', port: porta, path: '/', headers }, (r) => (r.resume(), ok(r))).on('error', falha),
  );

describe('ha-ponte', () => {
  it('deixa só a tela emoldurar e mantém as outras regras do HA', async () => {
    const r = await pedir({ cookie: 'outro=1; ingress_session=x' });
    expect(r.statusCode).toBe(200);
    expect(r.headers['x-frame-options']).toBeUndefined();
    expect(r.headers['content-security-policy']).toBe("img-src 'self', frame-ancestors 'self' http://localhost:5173");
    expect(recebido.cookie).toBe('ingress_session=x');
  });
  it.each([{ host: 'evil.example' }, { origin: 'http://evil.example' }, { 'sec-fetch-site': 'cross-site' }])(
    'recusa %o',
    async (headers) => expect((await pedir(headers)).statusCode).toBe(403),
  );
  it('só aceita endereço http(s)', () => {
    expect(endereco('file:///c:/x')).toBeNull();
    expect(endereco('')).toBeNull();
  });
});
