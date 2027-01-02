import { describe, expect, it } from 'vitest';
import { Diretor, Giro, Inicio, roteiro, saudacao } from './direcao';
import { DESENHOS, segmentos } from './hologramas';

describe('roteiro', () => {
  it('escreve o resultado que veio na resposta', () => {
    expect(roteiro('apaga a luz do quarto', 'Luz do quarto apagada.')).toMatchObject({ desenho: 'luz', palavras: ['LUZ', 'APAGADA'], liga: false });
    expect(roteiro('liga o ar em vinte graus', 'Ar ligado em 20 graus.')).toMatchObject({ desenho: 'ar', palavras: ['AR', '20 GRAUS'], liga: true });
    expect(roteiro('pausa a música', 'Música pausada.')?.palavras).toEqual(['SOM', 'PAUSADO']);
  });
  it('cada aparelho tem o desenho dele', () => {
    for (const [fala, d] of [['desliga o projetor', 'projetor'], ['liga a TV', 'tv'], ['pausa o filme no Android TV', 'tvbox'], ['acende a fita de led', 'fita'], ['acende a lâmpada', 'luz'], ['manda o robô aspirar', 'robo'], ['desliga o notebook', 'computador'], ['liga a tomada das impressoras', 'tomada'], ['mostra a câmera das impressoras', 'camera'], ['aumenta o som do projetor', 'projetor']]) expect(roteiro(fala)?.desenho, fala).toBe(d);
    expect(roteiro('desliga o projetor', 'Projetor desligado.')?.palavras).toEqual(['PROJETOR', 'DESLIGADO']);
    expect(roteiro('pausa o filme no projetor', 'Filme pausado.')?.palavras).toEqual(['PROJETOR', 'PAUSADO']);
    expect(roteiro('continua a música', 'Tocando de novo.')?.palavras).toEqual(['SOM', 'TOCANDO']);
  });
  it('antes da resposta não afirma que deu certo', () => expect(roteiro('acende a luz')?.palavras).toEqual(['LUZ']));
  it('mostra a falha', () => expect(roteiro('acende a luz', 'Não consegui ligar a luz.')).toMatchObject({ falhou: true, palavras: ['LUZ', 'NÃO DEU'] }));
  it('nunca mostra portão, tranca nem palavra-chave', () => {
    for (const t of ['abre o portão e acende a luz', 'acende a luz da garagem', 'tranca a fechadura', 'a palavra-chave da luz']) expect(roteiro(t, 'Feito.')).toBeNull();
    expect(roteiro('acende a luz', 'Qual portão?')).toBeNull();
  });
  it('assunto sem aparelho fica só com a bola', () => expect(roteiro('quem descobriu o Brasil?', 'Cabral.')).toBeNull());
});

describe('Diretor', () => {
  const anda = (d: Diretor, s: number, fase: string, holo: boolean, r = roteiro('apaga a luz', 'Luz apagada.')) => { let c = d.passo(0, fase, holo, r); for (let i = 0; i < s * 30; i++) c = d.passo(1 / 30, fase, holo, r); return c; };
  it('abre, escreve e fecha', () => {
    const d = new Diretor();
    expect(anda(d, 1.6, 'thinking', true)).toMatchObject({ abre: 1, palavra: '', mostra: 'luz' });
    expect(anda(d, 1, 'speaking', true).palavra).toBe('LUZ');
    const fim = anda(d, 2, 'speaking', true); expect(fim.palavra).toBe('APAGADA'); expect(fim.aceso).toBeLessThan(0.1);
    expect(anda(d, 3, 'listening', true)).toMatchObject({ abre: 0, mostra: null, palavra: '' });
  });
  it('desligado, a bola nunca sai do lugar', () => expect(anda(new Diretor(), 4, 'speaking', false)).toMatchObject({ abre: 0, mostra: null, palavra: '' }));
  it('sem aparelho também não abre', () => expect(anda(new Diretor(), 3, 'speaking', true, null).abre).toBe(0));
});

it('todo desenho cabe na cena e risca de 0 a 1', () => {
  for (const d of DESENHOS) {
    const s = segmentos(d); expect(s.length % 10).toBe(0); expect(s.length / 10).toBeLessThan(16000);
    for (let i = 0; i < s.length; i += 10) { expect(Number.isFinite(s[i] + s[i + 1] + s[i + 2] + s[i + 8])).toBe(true); expect(s[i + 7]).toBeLessThanOrEqual(1.0001); expect(Math.hypot(s[i], s[i + 1], s[i + 2])).toBeLessThan(2.6); }
  }
});

describe('Inicio', () => {
  const anda = (i: Inicio, s: number, on: boolean, pula = false) => { let a = i.passo(0, on, pula); for (let k = 0; k < s * 30; k++) a = i.passo(1 / 30, on, pula); return a; };
  it('só diz 100% depois que o servidor responde', () => {
    const i = new Inicio(); const a = anda(i, 6, false); expect(a.pronta).toBe(false); expect(a.pct).toBeLessThan(100);
    expect(anda(i, 0.7, true)).toMatchObject({ pronta: true, pct: 100 }); expect(anda(i, 2.2, true).fim).toBe(true);
  });
  it('sem servidor, não prende a tela para sempre', () => expect(anda(new Inicio(), 13, false).fim).toBe(true));
  it('um toque pula', () => expect(anda(new Inicio(), 0.4, false, true).fim).toBe(true));
  it('saúda pela hora', () => { expect(saudacao(3)).toBe('Boa noite'); expect(saudacao(8, 'Ana')).toBe('Bom dia, Ana'); expect(saudacao(15)).toBe('Boa tarde'); });
});

describe('Giro', () => {
  const frente = (g: Giro) => [g.m[2], g.m[5], g.m[8]]; // onde foi parar o ponto da frente
  it('acompanha a mão: direita vai para a direita, baixo vai para baixo', () => {
    const d = new Giro(); d.segura(); d.arrasta(0.4, 0); d.passo(1 / 30); expect(frente(d)[0]).toBeGreaterThan(0.3); expect(Math.abs(frente(d)[1])).toBeLessThan(0.01);
    const b = new Giro(); b.segura(); b.arrasta(0, 0.4); b.passo(1 / 30); expect(frente(b)[1]).toBeLessThan(-0.3);
  });
  it('segue no embalo, para e não deforma', () => {
    const g = new Giro(); g.segura(); for (let i = 0; i < 10; i++) { g.arrasta(0.1, 0.05); g.passo(1 / 30); } const antes = frente(g)[0]; g.solta(); g.passo(1 / 30); expect(frente(g)[0]).not.toBeCloseTo(antes, 3);
    for (let i = 0; i < 400; i++) g.passo(1 / 30); expect(g.mexendo).toBe(false); expect(Math.hypot(g.m[0], g.m[1], g.m[2])).toBeCloseTo(1); expect(Math.abs(g.m[0] * g.m[3] + g.m[1] * g.m[4] + g.m[2] * g.m[5])).toBeLessThan(0.01);
  });
});
