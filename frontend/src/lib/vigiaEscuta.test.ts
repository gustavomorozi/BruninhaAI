import { describe, expect, it } from 'vitest';
import { aindaFala, FimDaFala, nomeSolto, Freio, inventado, Recuo, Reserva, Socorro, VigiaEscuta, volumeRecente, wav } from './vigiaEscuta';
import { pedido } from './marca';

const FALA = 0.05;
const SALA = 0.002;

/** Mede a cada segundo e devolve quando pediu para reabrir (e abre de novo, como a tela faz). */
function roda(v: VigiaEscuta, de: number, ate: number, rms: (s: number) => number, texto = (_: number) => false) {
  const saida: [number, string][] = [];
  for (let s = de; s < ate; s++) {
    const m = v.mede(s * 1000, rms(s));
    if (texto(s)) v.ouviu(s * 1000);
    if (m) {
      saida.push([s, m]);
      v.abriu(s * 1000);
    }
  }
  return saida;
}

describe('vigia da escuta', () => {
  it('reabre quando há fala e não chega texto', () => {
    const v = new VigiaEscuta();
    v.abriu(1000);
    const r = roda(v, 2, 40, (s) => (s > 10 ? FALA : SALA));
    expect(r[0][1]).toBe('travou');
    expect(r[0][0]).toBeLessThan(22);
  });
  it('não mexe enquanto o texto chega', () => {
    const v = new VigiaEscuta();
    v.abriu(1000);
    expect(roda(v, 2, 600, () => FALA, (s) => s % 3 === 0)).toEqual([]);
  });
  it('troca a sessão velha só com a sala quieta', () => {
    const v = new VigiaEscuta();
    v.abriu(1000);
    const r = roda(v, 2, 280, (s) => (s > 200 && s < 260 ? FALA : SALA), (s) => s > 200 && s < 260);
    expect(r).toHaveLength(1);
    expect(r[0][1]).toBe('velha');
    expect(r[0][0]).toBeGreaterThanOrEqual(262);
  });
  it('com música tocando reabre cada vez menos', () => {
    const v = new VigiaEscuta();
    v.abriu(1000);
    v.mede(2000, SALA);
    expect(roda(v, 3, 240, (s) => (s % 4 ? FALA : SALA)).length).toBeLessThanOrEqual(5);
  });
  it('mede o volume através da volta do buffer', () => {
    const b = new Float32Array([1, 1, 0, 0]);
    expect(volumeRecente(b, 6, 2)).toBeCloseTo(1);
    expect(volumeRecente(b, 4, 2)).toBe(0);
    expect(volumeRecente(b, 0, 2)).toBe(0);
  });
});

describe('escuta caindo em laço', () => {
  it('espera cada vez mais, até 8 s, e volta ao normal quando ouve', () => {
    const r = new Recuo();
    expect([1, 2, 3, 4, 5].map(() => r.fim(50, false))).toEqual([0, 0, 250, 500, 1000]);
    for (let i = 0; i < 20; i++) r.fim(50, false);
    expect(r.fim(50, false)).toBe(8000);
    expect(r.fim(50, true)).toBe(0);
    expect(r.fim(50, false)).toBe(0);
  });
  it('sessão longa que acaba reabre na hora', () => {
    const r = new Recuo();
    for (let i = 0; i < 9; i++) r.fim(50, false);
    expect(r.fim(60000, false)).toBe(0);
  });
});

describe('navegador surdo enquanto ela espera a resposta', () => {
  /** Sala quieta, fala de 2 s até 4 s, sala quieta. */
  const roda = (esperando: (t: number) => boolean, ouviuEm: (t: number) => number, dura = 2000) => {
    const s = new Socorro();
    const achou: number[] = [];
    for (let t = 1000; t <= 9000; t += 200) {
      const de = s.mede(t, t >= 2000 && t < 2000 + dura ? FALA : SALA, esperando(t), ouviuEm(t));
      if (de !== null) achou.push(de);
    }
    return achou;
  };
  it('acha a fala que o navegador perdeu, uma vez', () => expect(roda(() => true, () => 0)).toEqual([2000]));
  it('não repete o que o navegador já ouviu', () => expect(roda(() => true, (t) => (t > 3000 ? 3000 : 0))).toEqual([]));
  it('fora da espera não grava nada', () => expect(roda(() => false, () => 0)).toEqual([]));
  it('estalo não é fala', () => expect(roda(() => true, () => 0, 200)).toEqual([]));
  it('começou a falar no fim do prazo: vale', () => expect(roda((t) => t < 2500, () => 0)).toEqual([2000]));
});

it('descarta o que o modelo inventa no ruído', () => {
  expect(inventado('...')).toBe(true);
  expect(inventado('Legendas pela comunidade')).toBe(true);
  expect(inventado('5, 6, 7')).toBe(false);
});

it('monta o WAV', async () => {
  const b = new DataView(await new Response(wav(new Int16Array([1, -1]), 16000)).arrayBuffer());
  expect([b.byteLength, b.getUint32(24, true), b.getUint32(40, true), b.getInt16(46, true)]).toEqual([48, 16000, 4, -1]);
});

it('fora da espera, o modelo local descansa quando a conversa não é com ela', () => {
  const f = new Freio();
  f.ocupado = true;
  expect(f.livre(0)).toBe(false);
  for (let i = 0; i < 2; i++) f.acabou(0, false);
  expect(f.livre(0)).toBe(true);
  f.acabou(0, false);
  expect([f.livre(4900), f.livre(5000)]).toEqual([false, true]);
  for (let i = 0; i < 20; i++) f.acabou(0, false);
  expect([f.livre(59000), f.livre(60000)]).toEqual([false, true]);
  f.acabou(0, true); // chamou: volta a ficar atento
  expect(f.livre(0)).toBe(true);
});

it('nome inventado no barulho não acorda ninguém', () => {
  for (const t of ['Bruninha', 'Bruninha Bruninha Bruninha.', 'e aí, tudo bem?', '']) expect(nomeSolto(pedido(t))).toBe(true);
  expect(nomeSolto(pedido('Bruninha, desliga a TV'))).toBe(false);
});

describe('fim da fala', () => {
  it('o mesmo texto reenviado não recomeça a pausa; texto novo recomeça', () => {
    const f = new FimDaFala();
    expect(f.ouviu('Bruninha ligar a luz', 1000, 1600)).toBe(1600);
    expect(f.ouviu('bruninha, ligar a luz.', 2200, 1600)).toBe(400);
    expect(f.ouviu('Bruninha ligar a luz do quarto', 2300, 1600)).toBe(1600);
  });
  it('voz atrasada segura a decisão, com teto', () => {
    const f = new FimDaFala();
    f.ouviu('ligar', 0, 1600);
    expect(f.segura(1600, true)).toBeGreaterThan(0);
    expect(f.segura(1600, false)).toBe(0);
    expect(f.segura(1600 + FimDaFala.TETO_MS, true)).toBe(0);
  });
  it('texto final que chega depois da decisão não vira outro pedido', () => {
    const f = new FimDaFala();
    expect(f.novo(0, 'Bruninha ligar ar-condicionado', false)).toBe('Bruninha ligar ar-condicionado');
    f.decidiu();
    expect(f.novo(0, 'Bruninha ligar ar condicionado', true)).toBe('');
    expect(f.novo(1, 'desligar a TV', false)).toBe('desligar a TV');
  });
  it('o que foi dito a mais continua valendo', () => {
    const f = new FimDaFala();
    f.novo(0, 'Bruninha ligar luz', false);
    f.decidiu();
    expect(f.novo(0, 'Bruninha ligar luz do quarto', false)).toBe('do quarto');
  });
  it('chiado já decidido que vira outra frase não leva o nome junto', () => {
    const f = new FimDaFala();
    f.novo(0, 'fitas', false);
    f.decidiu();
    expect(f.novo(0, 'Bruninha cheguei', false)).toBe('Bruninha cheguei');
    expect(f.novo(0, 'Bruninha cheguei tô em casa', true)).toBe('Bruninha cheguei tô em casa');
  });
  it('a frase decidida, corrigida de leve no fim, não vira outro pedido', () => {
    const f = new FimDaFala();
    f.novo(0, 'Bruninha tô saindo', false);
    f.decidiu();
    expect(f.novo(0, 'Bruninha estou saindo', true)).toBe('');
  });
  it('sabe se ainda há voz no microfone', () => {
    const som = (fim: number) => Float32Array.from({ length: 16000 * 4 }, (_, i) => (i > 16000 && i < fim ? 0.1 : 0.001) * (i % 2 ? 1 : -1));
    expect(aindaFala(som(64000), 64000, 16000)).toBe(true);
    expect(aindaFala(som(48000), 64000, 16000)).toBe(false);
  });
});

it('ouvido reserva: tenta voltar ao navegador, com esperas cada vez maiores', () => {
  const r = new Reserva();
  expect(r.podeTentar(1e9)).toBe(false); // a pessoa escolheu o servidor de voz: fica nele
  r.entrou(0);
  expect(r.podeTentar(59000)).toBe(false);
  expect(r.podeTentar(60000)).toBe(true);
  r.entrou(60000);
  expect(r.podeTentar(179000)).toBe(false);
  expect(r.podeTentar(180000)).toBe(true);
  for (let i = 0; i < 9; i++) r.entrou(0);
  expect(r.podeTentar(900000)).toBe(true);
  r.voltou();
  expect(r.podeTentar(1e9)).toBe(false);
  r.entrou(0);
  expect(r.podeTentar(60000)).toBe(true);
});
