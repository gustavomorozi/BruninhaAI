import { describe, expect, it, vi } from 'vitest';
import { descobre, emRelevo, escolhe, pecaDe, polilinhas, temaConhecido } from './assunto';
import conjunto from '../../public/tracos.json?raw';
import fonte from './assunto.ts?raw';
import { destaque, roteiro } from './direcao';

const todos: Record<string, string[]> = JSON.parse(conjunto);

it('todos os desenhos do conjunto viram peça dentro da cena', () => {
  for (const [n, c] of Object.entries(todos)) {
    const s = emRelevo(c); expect(s.length % 10, n).toBe(0); expect(s.length / 10, n).toBeLessThan(16000); expect(s.length, n).toBeGreaterThan(0);
    let ruim = 0; for (let i = 0; i < s.length; i += 10) if (!Number.isFinite(s[i] + s[i + 1] + s[i + 4] + s[i + 5] + s[i + 8]) || Math.hypot(s[i], s[i + 1], s[i + 2]) > 1.7 || s[i + 7] > 1.0001) ruim++;
    expect(ruim, n).toBe(0);
  }
});
it('lê arco com marcas grudadas e fecha o contorno', () => {
  const [l] = polilinhas('M2 12a10 10 0 1020 0 10 10 0 10-20 0z'); // círculo de raio 10
  for (const [x, y] of l) expect(Math.hypot(x - 12, y - 12)).toBeCloseTo(10, 3);
  expect(polilinhas('M1 1h2v2M5 5l1 1')).toHaveLength(2);
});
describe('assunto', () => {
  it('o comum sai na hora e existe no conjunto', () => {
    for (const [fala, icone] of [['como vai estar o tempo amanhã', 'cloud-sun'], ['vai chover hoje?', 'cloud-rain'], ['me acorda às sete', 'alarm-clock'], ['quanto está o dólar', 'circle-dollar-sign'], ['receita de pão', 'chef-hat'], ['tem compromisso na agenda?', 'calendar-days']] as const) expect(temaConhecido(fala)?.icone).toBe(icone);
    const usados = [...fonte.matchAll(/\/, '([a-z0-9-]+)', '/g)].map((m) => m[1]);
    expect(usados.length).toBeGreaterThan(30); for (const u of usados) expect(todos, u).toHaveProperty(u);
  });
  it('aceita nome aproximado da IA, nunca um qualquer', () => {
    expect(escolhe(['soccer-ball', 'trophy'], todos)).toBe('trophy'); expect(escolhe(['volcano', 'snow-mountain'], todos)).toBe('mountain-snow');
    expect(escolhe(['xyzabc'], todos)).toBeNull(); expect(escolhe(['constructor'], todos)).toBeNull();
  });
  it('só pergunta à IA o que não conhece', async () => {
    vi.stubGlobal('fetch', async () => new Response(JSON.stringify(todos)));
    const ia = vi.fn(async () => ({ nome: 'vulcão', icones: ['volcano', 'mountain'] }));
    expect(await descobre('quanto está o dólar', ia)).toEqual({ icone: 'circle-dollar-sign', nome: 'COTAÇÃO' }); expect(ia).not.toHaveBeenCalled();
    expect(await descobre('como nasce um vulcão', ia)).toEqual({ icone: 'mountain', nome: 'VULCÃO' }); expect(pecaDe('mountain')).toBeInstanceOf(Float32Array);
    expect(await descobre('valeu, obrigado', async () => ({}))).toBeNull(); expect(await descobre('blá blá', async () => null)).toBeNull();
    vi.unstubAllGlobals();
  });
});
it('o dado principal da resposta aparece escrito', () => {
  for (const [r, d] of [['O dólar está em R$ 5,43 hoje.', 'R$ 5,43'], ['Amanhã faz 28 graus.', '28 GRAUS'], ['São 15h30.', '15:30'], ['Chance de 80% de chuva.', '80%'], ['Fica a 12,5 km.', '12,5 KM'], ['O Brasil foi descoberto em 1500.', ''], ['56.', '56']]) expect(destaque(r)).toBe(d);
  const t = { icone: 'cloud-sun', nome: 'TEMPO' };
  expect(roteiro('como fica o tempo', 'Vai fazer 28 graus.', t)).toMatchObject({ desenho: 'ic:cloud-sun', palavras: ['TEMPO', '28 GRAUS'] });
  expect(roteiro('acende a luz', 'Luz acesa.', t)?.desenho).toBe('luz'); expect(roteiro('a senha do tempo', '', t)).toBeNull();
});
