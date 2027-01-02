/**
 * O que o palco mostra enquanto a assistente trabalha: qual aparelho desenhar, quais
 * palavras escrever e quando abrir. Sem DOM e sem WebGL, para testar direto.
 */
import type { Tema } from './assunto';
import type { Desenho } from './hologramas';

/** um dos aparelhos desenhados à mão, ou `ic:` mais o nome de um desenho do conjunto geral */
export type Figura = Desenho | `ic:${string}`;

export type Roteiro = { desenho: Figura; nome: string; palavras: string[]; liga: boolean | null; falhou: boolean };

const simples = (s: string) => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();
/** Portão, tranca e palavra-chave são segredo: nada disso vai para a tela. */
const SEGREDO = /\b(port(ao|oes|aozinho)|garagem|fechaduras?|trancas?|trancar|destrancar|palavra.chave|senha)\b/;
const APARELHOS: [RegExp, Desenho, string, 'a' | 'o'][] = [
  [/\b(ventilador(es)?|climatizador)\b/, 'ventilador', 'VENTILADOR', 'o'],
  [/\b(ar.condicionado|(liga|ligar|ligue|desliga|desligar|desligue|no|do|o) ar)\b/, 'ar', 'AR', 'o'],
  [/\b(camera|cameras)\b/, 'camera', 'CÂMERA', 'a'],
  [/\b(piscina|bomba|irrigacao|torneira)\b/, 'agua', 'ÁGUA', 'a'],
  [/\b(tomadas?|interruptor)\b/, 'tomada', 'TOMADA', 'a'],
  [/\b(aspirador|robo)\b/, 'robo', 'ASPIRADOR', 'o'],
  [/\b(impressoras?)\b/, 'impressora', 'IMPRESSORA', 'a'],
  [/\b(fitas?|leds?|neon)\b/, 'fita', 'FITA', 'a'],
  [/\b(luz|luzes|lampadas?|luminarias?|abajur)\b/, 'luz', 'LUZ', 'a'],
  [/\b(projetor)\b/, 'projetor', 'PROJETOR', 'o'],
  [/\b(musicas?|som|caixas? de som|caixinha|volume|playlist|jbl)\b/, 'musica', 'SOM', 'o'],
  [/\b(android ?tv|tv ?box|btv|receptor|chromecast|fire ?tv)\b/, 'tvbox', 'TV BOX', 'a'],
  [/\b(tv|televisao|filme|serie|monitor)\b/, 'tv', 'TV', 'a'],
  [/\b(computador|notebook|pc)\b/, 'computador', 'PC', 'o'],
];
const FALHA = /\b(nao (consegui|respondeu|foi possivel|encontrei|deu|pude)|falh(ou|a)|erro|indisponivel)\b/;
const DESLIGA = /\b(apag|deslig|par(a|e|ar|ou|ei)\b|paus)/;
const LIGA = /\b(acend|lig|abr|toc(a|o|ue|ar|ando)\b|coloc|continu)/;

const PAUSA = /\b(paus|par(ei|ou)\b)/, TOCA = /\b(toc(a|o|ue|ar|ando|ou)|continu)/;

/** O que não pode ir para a tela nem ser perguntado à IA. */
export const secreto = (t: string) => SEGREDO.test(simples(t));
/** O pedido é sobre um aparelho que já tem desenho próprio. */
export const temAparelho = (pedido: string) => { const p = simples(pedido); return APARELHOS.some(([re]) => re.test(p)); };

/** O dado principal da resposta, curto o bastante para ser lido de longe. */
export function destaque(resposta: string): string {
  const acha = (re: RegExp) => re.exec(resposta), v = acha(/R\$\s?(\d[\d.]*(?:,\d+)?)/) ?? null; if (v) return `R$ ${v[1]}`;
  const g = acha(/(-?\d{1,2})(?:[.,]\d+)?\s*(?:graus|°)/); if (g) return `${g[1]} GRAUS`;
  const h = acha(/\b([01]?\d|2[0-3])(?:h|:)([0-5]\d)\b/); if (h) return `${h[1]}:${h[2]}`;
  const p = acha(/\b(\d+(?:[.,]\d+)?)\s?%/); if (p) return `${p[1]}%`;
  const u = acha(/\b(\d+(?:[.,]\d+)?)\s?(km|quil[oô]metros|minutos|horas|dias|reais)\b/i); if (u) return `${u[1]} ${u[2].toUpperCase().replace(/^QUIL.*/, 'KM')}`;
  const s = resposta.trim().replace(/[.!]$/, ''); return /^\d[\d.,]*$/.test(s) && s.length < 12 ? s : '';
}

/** Do pedido e da resposta sai o roteiro; null: conversa sem objeto (ou secreta), a bola fala sozinha. */
export function roteiro(pedido: string, resposta = '', tema: Tema | null = null): Roteiro | null {
  const p = simples(pedido), r = simples(resposta), t = `${p} ${r}`;
  if (SEGREDO.test(t)) return null;
  const achado = APARELHOS.find(([re]) => re.test(p));
  if (!achado) {
    if (!tema) return null;
    const falhou = FALHA.test(r), dado = falhou ? 'NÃO DEU' : destaque(resposta);
    return { desenho: `ic:${tema.icone}`, nome: tema.nome, palavras: [tema.nome, dado].filter(Boolean), liga: null, falhou };
  }
  const [, desenho, nome, g] = achado, falhou = FALHA.test(r), de = (x: string) => (DESLIGA.test(x) ? false : LIGA.test(x) ? true : null);
  // o resultado vem da resposta; o pedido só diz para que lado vai o desenho
  const feito = de(r), liga = feito ?? de(p), graus = /\b(\d{2})\s*(?:graus|°)/.exec(resposta) ?? null;
  const palavras = [nome];
  if (falhou) palavras.push('NÃO DEU');
  else if (graus && feito !== false) palavras.push(`${graus[1]} GRAUS`);
  else if (feito !== null) {
    const G = g.toUpperCase(), midia = PAUSA.test(r) ? `PAUSAD${G}` : TOCA.test(r) ? 'TOCANDO' : '';
    palavras.push(midia || `${feito ? 'LIGAD' : desenho === 'luz' || desenho === 'fita' ? 'APAGAD' : 'DESLIGAD'}${G}`);
  }
  return { desenho, nome, palavras, liga, falhou };
}

const suave = (x: number) => { const k = Math.min(1, Math.max(0, x)); return k * k * k * (k * (6 * k - 15) + 10); };
const ABRE_S = 1.4, FECHA_S = 1.1, RISCA_S = 1.8, PALAVRA_S = 1.5, SOBRA_S = 1.2;
export type Cena = { abre: number; desenho: number; aceso: number; erro: number; palavra: string; mostra: Figura | null };

/** Anda a cena a cada quadro. Abre ao pensar num aparelho e fecha pouco depois da fala. */
export class Diretor {
  private a = 0; private d = 0; private ac = 0; private e = 0; private fala = 0; private sobra = 0; private atual: Roteiro | null = null;
  passo(dt: number, fase: string, hologramas: boolean, r: Roteiro | null): Cena {
    const ativa = fase === 'thinking' || fase === 'speaking';
    if (ativa && r) {
      if (!this.atual || this.atual.desenho !== r.desenho) { this.d = 0; this.fala = 0; this.ac = r.liga === false ? 1 : 0; }
      this.atual = r; this.sobra = SOBRA_S;
    } else if (ativa) this.sobra = 0; // novo assunto, sem aparelho
    else this.sobra -= dt;
    if (!hologramas) this.sobra = 0;
    const abrir = !!this.atual && this.sobra > 0;
    this.a = Math.min(1, Math.max(0, this.a + (abrir ? dt / ABRE_S : -dt / FECHA_S)));
    if (abrir && this.a > 0.6) this.d = Math.min(1, this.d + dt / RISCA_S);
    if (abrir && fase === 'speaking' && this.a > 0.75) this.fala += dt;
    const c = this.atual, n = c ? Math.min(c.palavras.length - 1, Math.floor(this.fala / PALAVRA_S)) : 0, disse = this.fala > 0 && n > 0;
    const quer = !c ? 0 : c.falhou || !disse ? (c.liga === false ? 1 : 0) : c.liga === false ? 0 : 1;
    this.ac += (quer - this.ac) * (1 - Math.exp(-5 * dt)); this.e += ((abrir && disse && c?.falhou ? 1 : 0) - this.e) * (1 - Math.exp(-5 * dt));
    const cena: Cena = { abre: suave(this.a), desenho: 1 - (1 - this.d) ** 2, aceso: this.ac, erro: this.e, palavra: abrir && this.fala > 0 && c ? c.palavras[n] : '', mostra: abrir && this.a > 0.6 && c ? c.desenho : null };
    if (!this.a) { this.atual = null; this.d = 0; this.fala = 0; }
    return cena;
  }
}

const ABRE_MIN = 3.2, ABRE_MAX = 9, SEGURA = 2.7;
export type Abertura = { jato: number; bola: number; pct: number; clarao: number; pronta: boolean; fim: boolean };
/** Ligando: dois jatos de luz tecem a bola. Perto do fim ela espera o servidor responder (até um limite). */
export class Inicio {
  private s = 0; private total = 0; private depois = -1;
  /** Segundos até o encontro, se o servidor já tiver respondido. */
  get falta() { return Math.max(0.3, ABRE_MIN - this.s); }
  passo(dt: number, conectado: boolean, pula = false): Abertura {
    this.total += dt; this.s += dt;
    if (this.s > SEGURA && !conectado && this.total < ABRE_MAX) this.s = SEGURA;
    const antes = this.depois; if (this.s >= ABRE_MIN || pula) this.depois = Math.max(0, this.depois) + dt;
    const p = Math.min(1, this.s / ABRE_MIN), on = this.depois >= 0;
    return { jato: on ? 1 : 0.95 * p, bola: on ? 1 : suave((p - 0.3) / 0.7) * 0.85, pct: on ? 100 : Math.min(99, Math.round(100 * p * p * (3 - 2 * p))), clarao: on && antes < 0 ? 1 : 0, pronta: on, fim: this.depois > (pula ? 0.2 : 2) };
  }
}
/** Saudação pela hora do relógio. */
export const saudacao = (hora: number, nome = '') => `${hora < 5 || hora >= 18 ? 'Boa noite' : hora < 12 ? 'Bom dia' : 'Boa tarde'}${nome.trim() ? `, ${nome.trim()}` : ''}`;

/** Gira a bola com o dedo ou o mouse: segue a mão, continua no embalo ao soltar e fica onde parou. */
export class Giro {
  m = [1, 0, 0, 0, 1, 0, 0, 0, 1];
  tomba: [number, number] = [0, 0];
  private vx = 0; private vy = 0; private preso = false; private px = 0; private py = 0;
  segura() { this.preso = true; this.vx = this.vy = 0; }
  solta() { this.preso = false; }
  /** quanto a mão andou, em raios da bola */
  arrasta(dx: number, dy: number) { this.px += dx; this.py += dy; }
  get mexendo() { return this.preso || Math.hypot(this.vx, this.vy) > 0.02 || Math.hypot(...this.tomba) > 0.004; }
  passo(dt: number) {
    if (!dt) return;
    let dx = this.px, dy = this.py; this.px = this.py = 0;
    if (this.preso) { const k = Math.min(1, dt * 14); this.vx += (dx / dt - this.vx) * k; this.vy += (dy / dt - this.vy) * k; }
    else { const k = Math.exp(-1.5 * dt); this.vx *= k; this.vy *= k; dx += this.vx * dt; dy += this.vy * dt; }
    this.vira(dx, dy);
    const mola = Math.exp(-(this.preso ? 0.4 : 2.2) * dt), lim = (v: number) => Math.max(-1, Math.min(1, v));
    this.tomba = [lim(this.tomba[0] * mola + dy * 0.7), lim(this.tomba[1] * mola + dx * 0.7)];
  }
  private vira(a: number, b: number) {
    const c = Math.cos(a), s = Math.sin(a), d = Math.cos(b), e = Math.sin(b), m = this.m;
    // primeiro em torno da vertical, depois da horizontal: sempre em relação à tela
    const r = [c, 0, s, e * s, d, -e * c, -d * s, e, d * c], n = m.slice();
    for (let i = 0; i < 3; i++) for (let j = 0; j < 3; j++) n[i * 3 + j] = r[i * 3] * m[j] + r[i * 3 + 1] * m[3 + j] + r[i * 3 + 2] * m[6 + j];
    for (let i = 0; i < 9; i += 3) { const h = Math.hypot(n[i], n[i + 1], n[i + 2]) || 1; n[i] /= h; n[i + 1] /= h; n[i + 2] /= h; } // não deforma com o tempo
    this.m = n;
  }
}
