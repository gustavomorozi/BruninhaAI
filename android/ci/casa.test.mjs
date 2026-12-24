// A trava de portões da página da casa, com uma casa de mentira: node --test android/ci/casa.test.mjs
import assert from 'node:assert';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const estados = {
  'cover.cortina_sala': { attributes: { friendly_name: 'Cortina da sala', device_class: 'curtain' } },
  'cover.motor': { attributes: { friendly_name: 'Motor', device_class: 'garage' } },
  'button.rele_3': { attributes: { friendly_name: 'Portão social' } },
  'switch.cafeteira': { attributes: { friendly_name: 'Cafeteira' } },
};
const hass = { states: estados, devices: { m: { area_id: 'frente' } }, entities: {
  'cover.motor': { device_id: 'm' }, 'switch.cafeteira': { device_id: 'c', area_id: 'cozinha' },
} };

function abrir() {
  const foi = [], voltou = [], ponte = [];
  class WebSocket { send(d) { foi.push(d); } dispatchEvent(e) { voltou.push(JSON.parse(e.data)); } }
  const janela = {
    WebSocket, setTimeout, URL, Request, Response, console, location: { href: 'http://casa.local:8123/' },
    MessageEvent: class { constructor(_, o) { this.data = o.data; } },
    document: { querySelector: () => ({ hass }) }, bruninha: { postMessage: (t) => ponte.push(t) },
    fetch: async (u) => { foi.push(String(u.url ?? u)); return new Response('{}'); },
  };
  janela.window = janela.top = janela;
  vm.runInNewContext(readFileSync(new URL('../app/src/main/assets/casa.js', import.meta.url), 'utf8'), janela);
  return { janela, foi, voltou, ponte, ws: new WebSocket() };
}
const chama = (domain, service, target, service_data) => ({ id: 1, type: 'call_service', domain, service, target, service_data });

const barradas = {
  'fechadura': chama('lock', 'unlock', { entity_id: 'lock.x' }),
  'garagem pela classe': chama('cover', 'open_cover', { entity_id: 'cover.motor' }),
  'botão pelo nome na casa': chama('button', 'press', { entity_id: ['button.rele_3'] }),
  'script pelo nome': chama('script', 'portao_grande'),
  'genérico': chama('homeassistant', 'toggle', { entity_id: 'cover.motor' }),
  'pelos dados': chama('cover', 'toggle', undefined, { entity_id: 'cover.motor' }),
  'pelo aparelho': chama('cover', 'toggle', { device_id: 'm' }),
  'pelo cômodo': chama('homeassistant', 'turn_on', { area_id: 'frente' }),
  'pelo andar': chama('cover', 'open_cover', { floor_id: 'terreo' }),
  'sequência': { id: 1, type: 'execute_script', sequence: [{ if: [], then: [{ action: 'cover.open_cover', target: { entity_id: 'cover.motor' } }] }] },
  'conversa': { id: 1, type: 'assist_pipeline/run', input: { text: 'abre o portão' } },
};
const livres = {
  'luz da garagem': chama('light', 'turn_on', { entity_id: 'light.garagem' }),
  'cortina': chama('cover', 'open_cover', { entity_id: 'cover.cortina_sala' }),
  'tomada': chama('switch', 'turn_on', { entity_id: 'switch.cafeteira' }),
  'cômodo sem portão': chama('homeassistant', 'turn_off', { area_id: 'cozinha' }),
  'ler estados': { id: 1, type: 'subscribe_entities' },
  'conversa': { id: 1, type: 'conversation/process', text: 'liga a luz' },
};
const espera = () => new Promise((r) => setTimeout(r, 5));

for (const [nome, m] of Object.entries(barradas)) test(`barra: ${nome}`, async () => {
  const { ws, foi, voltou } = abrir();
  ws.send(JSON.stringify(m));
  await espera();
  assert.equal(foi.length, 0);
  assert.equal(voltou[0].id, 1);
  assert.equal(voltou[0].success, false);
});
for (const [nome, m] of Object.entries(livres)) test(`passa: ${nome}`, () => {
  const { ws, foi } = abrir();
  ws.send(JSON.stringify(m));
  assert.deepEqual(foi, [JSON.stringify(m)]);
});
test('num grupo, só a barrada fica', () => {
  const { ws, foi } = abrir();
  ws.send(JSON.stringify([barradas.fechadura, livres.tomada]));
  assert.deepEqual(JSON.parse(foi[0]), [JSON.parse(JSON.stringify(livres.tomada))]);
});
test('pelo endereço da API', async () => {
  const { janela, foi } = abrir();
  const manda = (u, corpo) => janela.fetch(`http://casa.local:8123${u}`, { method: 'POST', body: JSON.stringify(corpo) });
  assert.equal((await manda('/api/services/cover/open_cover', { entity_id: 'cover.motor' })).status, 403);
  assert.equal(foi.length, 0);
  assert.equal((await manda('/api/services/switch/turn_on', { entity_id: 'switch.cafeteira' })).status, 200);
});
test('entra com a chave do cofre', async () => {
  const { janela, ponte } = abrir();
  let veio, bus;
  janela.externalAuthSetToken = (ok, d) => { veio = [ok, d.access_token]; };
  janela.externalBus = (m) => { bus = m; };
  janela.externalApp.getExternalAuth('{"callback":"externalAuthSetToken"}');
  assert.equal(ponte.length, 1);
  janela.bruninha.onmessage({ data: '{"ok":true,"dados":{"access_token":"x","expires_in":9}}' });
  assert.deepEqual(veio, [true, 'x']);
  janela.externalApp.externalBus('{"id":4,"type":"config/get"}');
  await espera();
  assert.equal(bus.success, true);
});
