/**
 * Holograma de qualquer assunto: acha o objeto que representa o pedido e transforma o
 * contorno dele (conjunto Lucide, em public/tracos.json) em traços 3D de luz.
 * Assunto comum sai da lista abaixo, na hora; o resto a IA escolhe (/v1/ultron/desenho).
 */
import { paraSegmentos, type Traco } from './hologramas';

export type Tema = { icone: string; nome: string };
type P2 = [number, number];
const simples = (s: string) => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();

const TEMAS: [RegExp, string, string][] = [
  [/\b(vai chover|chuvas?|chover|guarda.?chuva)\b/, 'cloud-rain', 'CHUVA'],
  [/\b(previsao|tempo (em|no|na|hoje|amanha|la fora)|clima|temperatura)\b/, 'cloud-sun', 'TEMPO'],
  [/\b(alarmes?|despertador|me acord[ae])\b/, 'alarm-clock', 'ALARME'],
  [/\b(timer|cronometro|temporizador)\b/, 'timer', 'TIMER'],
  [/\b(que horas|horario)\b/, 'clock', 'HORA'],
  [/\b(lembretes?|lembr[ae] (me|de))\b|\bme lembr/, 'bell-ring', 'LEMBRETE'],
  [/\b(agenda|calendario|compromissos?|reuniao|reunioes|que dia|feriados?)\b/, 'calendar-days', 'AGENDA'],
  [/\b(e.?mails?)\b/, 'mail', 'E-MAIL'],
  [/\b(whatsapp|mensage(m|ns))\b/, 'message-circle-more', 'MENSAGEM'],
  [/\b(noticias?|jornal|manchetes?)\b/, 'newspaper', 'NOTÍCIAS'],
  [/\b(transito|rota|caminho (para|pra|ate)|como chego|mapa|endereco)\b/, 'map-pinned', 'ROTA'],
  [/\b(receita (de|para|do|da)|cozinhar|cozinho|almoco|jantar)\b/, 'chef-hat', 'RECEITA'],
  [/\b(pizza)\b/, 'pizza', 'PIZZA'], [/\b(bolo|aniversario)\b/, 'cake', 'BOLO'], [/\b(cafe)\b/, 'coffee', 'CAFÉ'], [/\b(cerveja|chope?)\b/, 'beer', 'CERVEJA'],
  [/\b(dolar|euro|cotacao|cambio)\b/, 'circle-dollar-sign', 'COTAÇÃO'],
  [/\b(acoes|bolsa de valores|investimentos?)\b/, 'chart-candlestick', 'MERCADO'],
  [/\b(dinheiro|salario|conta de|contas a pagar|preco|quanto custa)\b/, 'banknote', 'VALOR'],
  [/\b(lista de compras|mercado|supermercado|compras)\b/, 'shopping-cart', 'COMPRAS'],
  [/\b(quanto e|calcul[ae]r?|somar?|raiz quadrada|multiplic\w+|dividid[oa])\b/, 'calculator', 'CONTA'],
  [/\b(traduz\w*|em ingles|em espanhol|idiomas?)\b/, 'languages', 'TRADUÇÃO'],
  [/\b(futebol|jogo do|campeonato|brasileirao|placar|gols?)\b/, 'trophy', 'JOGO'],
  [/\b(videogame|jogar|game)\b/, 'gamepad-2', 'JOGO'],
  [/\b(treino|academia|exercicios?|musculacao)\b/, 'dumbbell', 'TREINO'],
  [/\b(remedios?|comprimidos?)\b/, 'pill', 'REMÉDIO'], [/\b(medic[oa]|saude|sintomas?|doenca)\b/, 'stethoscope', 'SAÚDE'],
  [/\b(viagem|viajar|voo|aeroporto|aviao)\b/, 'plane-takeoff', 'VIAGEM'],
  [/\b(carro|gasolina|combustivel)\b/, 'car', 'CARRO'], [/\b(onibus)\b/, 'bus', 'ÔNIBUS'], [/\b(moto|motocicleta)\b/, 'motorbike', 'MOTO'],
  [/\b(cachorro|cao|cadela)\b/, 'dog', 'CACHORRO'], [/\b(gat[oa]s?)\b/, 'cat', 'GATO'],
  [/\b(planetas?|sistema solar|astronomia)\b/, 'orbit', 'ESPAÇO'], [/\b(foguete|nasa|lua)\b/, 'rocket', 'ESPAÇO'],
  [/\b(livros?|leitura|resumo d[oae])\b/, 'book-open-text', 'LIVRO'],
  [/\b(codigo|programar|programacao|python|javascript)\b/, 'code-xml', 'CÓDIGO'],
  [/\b(wi.?fi|internet|roteador)\b/, 'wifi', 'INTERNET'],
  [/\b(piada|charada)\b/, 'face-grinning', 'PIADA'], [/\b(bateria)\b/, 'battery-charging', 'BATERIA'],
  [/\b(fotos?|imagem)\b/, 'image', 'FOTO'], [/\b(lavar roupa|maquina de lavar)\b/, 'washing-machine', 'ROUPA'],
  [/\b(geladeira)\b/, 'refrigerator', 'GELADEIRA'], [/\b(plantas?|jardim|horta)\b/, 'sprout', 'PLANTA'],
];

/** O assunto comum, sem consultar ninguém. */
export function temaConhecido(pedido: string): Tema | null {
  const p = simples(pedido), t = TEMAS.find(([re]) => re.test(p));
  return t ? { icone: t[1], nome: t[2] } : null;
}

/** O primeiro nome da IA que existe no conjunto; sem igual exato, o mais parecido por palavra inteira. */
export function escolhe(nomes: string[], existe: Record<string, unknown>): string | null {
  for (const n of nomes) if (Object.prototype.hasOwnProperty.call(existe, n)) return n;
  for (const n of nomes) {
    const q = n.split('-').filter((x) => x.length > 2), achados = Object.keys(existe).filter((k) => k.split('-').some((x) => q.includes(x)));
    // mais palavras em comum primeiro; empate, o desenho de nome mais curto (o mais geral)
    const nota = (k: string) => k.split('-').filter((x) => q.includes(x)).length * 100 - k.length;
    if (achados.length) return achados.reduce((a, b) => (nota(b) > nota(a) ? b : a));
  }
  return null;
}

const NUM = /^[+-]?(?:\d+\.?\d*|\.\d+)(?:e[+-]?\d+)?/i;
/** Um caminho de SVG vira polilinhas: uma por traço contínuo, com as curvas lisas. */
export function polilinhas(d: string): P2[][] {
  const out: P2[][] = []; let i = 0, cmd = '', x = 0, y = 0, x0 = 0, y0 = 0, cx = 0, cy = 0, antes = '', at: P2[] = [];
  const pula = () => { while (i < d.length && /[\s,]/.test(d[i])) i++; };
  const num = () => { pula(); const m = NUM.exec(d.slice(i)); if (!m) throw new Error(`caminho: ${d.slice(i, i + 12)}`); i += m[0].length; return +m[0]; };
  const marca = () => { pula(); return d[i++] === '1'; }; // as marcas do arco vêm grudadas: "a2 2 0 0 0-2-2"
  const vai = (a: number, b: number) => { at.push([a, b]); x = a; y = b; };
  const bez = (x1: number, y1: number, x2: number, y2: number, x3: number, y3: number) => {
    const ax = x, ay = y; for (let k = 1; k <= 14; k++) { const t = k / 14, u = 1 - t; at.push([u * u * u * ax + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3, u * u * u * ay + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3]); } x = x3; y = y3;
  };
  const arco = (rx: number, ry: number, rot: number, gr: boolean, sent: boolean, fx: number, fy: number) => {
    rx = Math.abs(rx); ry = Math.abs(ry); if (!rx || !ry || (fx === x && fy === y)) return vai(fx, fy);
    const f = (rot * Math.PI) / 180, c = Math.cos(f), s = Math.sin(f), dx = (x - fx) / 2, dy = (y - fy) / 2, X = c * dx + s * dy, Y = -s * dx + c * dy, l = (X / rx) ** 2 + (Y / ry) ** 2;
    if (l > 1) { rx *= Math.sqrt(l); ry *= Math.sqrt(l); }
    const q = Math.sqrt(Math.max(0, (rx * rx * ry * ry - rx * rx * Y * Y - ry * ry * X * X) / (rx * rx * Y * Y + ry * ry * X * X))) * (gr === sent ? -1 : 1), A = (q * rx * Y) / ry, B = (-q * ry * X) / rx;
    const mx = c * A - s * B + (x + fx) / 2, my = s * A + c * B + (y + fy) / 2, a0 = Math.atan2((Y - B) / ry, (X - A) / rx); let da = Math.atan2((-Y - B) / ry, (-X - A) / rx) - a0;
    if (sent && da < 0) da += 2 * Math.PI; if (!sent && da > 0) da -= 2 * Math.PI;
    const n = Math.max(3, Math.ceil(Math.abs(da) / 0.13)); for (let k = 1; k <= n; k++) { const a = a0 + (da * k) / n, u = rx * Math.cos(a), v = ry * Math.sin(a); at.push([mx + c * u - s * v, my + s * u + c * v]); } x = fx; y = fy;
  };
  for (;;) {
    pula(); if (i >= d.length) break;
    if (/[a-z]/i.test(d[i])) cmd = d[i++];
    const C = cmd.toUpperCase(), r = cmd !== C, bx = r ? x : 0, by = r ? y : 0;
    if (C === 'M') { if (at.length > 1) out.push(at); const a = num() + bx, b = num() + by; at = []; vai(a, b); x0 = a; y0 = b; cmd = r ? 'l' : 'L'; }
    else if (C === 'L') { const a = num() + bx; vai(a, num() + by); }
    else if (C === 'H') vai(num() + bx, y);
    else if (C === 'V') vai(x, num() + by);
    else if (C === 'C') { const v = [num() + bx, num() + by, num() + bx, num() + by, num() + bx, num() + by]; bez(v[0], v[1], v[2], v[3], v[4], v[5]); cx = v[2]; cy = v[3]; }
    else if (C === 'S') { const px = /[CS]/.test(antes) ? 2 * x - cx : x, py = /[CS]/.test(antes) ? 2 * y - cy : y, v = [num() + bx, num() + by, num() + bx, num() + by]; bez(px, py, v[0], v[1], v[2], v[3]); cx = v[0]; cy = v[1]; }
    else if (C === 'Q' || C === 'T') {
      const qx = C === 'Q' ? num() + bx : /[QT]/.test(antes) ? 2 * x - cx : x, qy = C === 'Q' ? num() + by : /[QT]/.test(antes) ? 2 * y - cy : y, a = num() + bx, b = num() + by;
      bez(x + (2 / 3) * (qx - x), y + (2 / 3) * (qy - y), a + (2 / 3) * (qx - a), b + (2 / 3) * (qy - b), a, b); cx = qx; cy = qy;
    } else if (C === 'A') { const rx = num(), ry = num(), rot = num(), g = marca(), s = marca(), a = num() + bx; arco(rx, ry, rot, g, s, a, num() + by); }
    else if (C === 'Z') { if (x !== x0 || y !== y0) vai(x0, y0); if (at.length > 1) out.push(at); at = [[x0, y0]]; x = x0; y = y0; }
    else throw new Error(`comando ${cmd}`);
    antes = C;
  }
  if (at.length > 1) out.push(at);
  return out;
}

const FUNDO = 0.17; // meia espessura da peça
/** O contorno plano vira uma peça de luz: frente forte, fundo fraco e as quinas que os ligam. */
export function emRelevo(caminhos: string[]): Float32Array {
  const linhas = caminhos.flatMap(polilinhas), todos = linhas.flat(), xs = todos.map((p) => p[0]), ys = todos.map((p) => p[1]);
  const lx = Math.min(...xs), hx = Math.max(...xs), ly = Math.min(...ys), hy = Math.max(...ys), k = Math.min(2.05 / Math.max(hy - ly, 1), 2.5 / Math.max(hx - lx, 1));
  const em = ([x, y]: P2, z: number, e = 1): [number, number, number] => [(x - (lx + hx) / 2) * k * e, ((ly + hy) / 2 - y) * k * e, z];
  const t: Traco[] = [], poe = (pts: Traco['pts'], ini: number, dur: number, luz: number, larg: number) => t.push({ pts, ini, dur, luz, larg, aceso: false, cai: 0 });
  linhas.forEach((l, i) => {
    const ini = (i / linhas.length) * 0.55, comp = l.reduce((s, p, j) => (j ? s + Math.hypot(p[0] - l[j - 1][0], p[1] - l[j - 1][1]) : 0), 0);
    poe(l.map((p) => em(p, FUNDO)), ini, 0.4, 1.5, 2.3);
    poe(l.map((p) => em(p, -FUNDO)), ini + 0.12, 0.4, 0.5, 1.1);
    for (const z of [0.33, -0.33]) poe(l.map((p) => em(p, FUNDO * z)), ini + 0.2, 0.4, 0.16, 1); // lateral
    // quinas: nos cantos e, nas curvas, a cada trecho igual
    const passo = Math.max(1.3, comp / 26); let anda = passo;
    l.forEach((p, j) => {
      if (j) anda += Math.hypot(p[0] - l[j - 1][0], p[1] - l[j - 1][1]);
      const a = l[j - 1], b = l[j + 1], canto = !a || !b || Math.abs(Math.atan2((p[0] - a[0]) * (b[1] - p[1]) - (p[1] - a[1]) * (b[0] - p[0]), (p[0] - a[0]) * (b[0] - p[0]) + (p[1] - a[1]) * (b[1] - p[1]))) > 0.5;
      if (canto || anda >= passo) { poe([em(p, FUNDO), em(p, -FUNDO)], ini + 0.3, 0.2, canto ? 0.6 : 0.26, 1); anda = 0; }
    });
  });
  // recheio: linhas de varredura só na parte de dentro dos contornos fechados (ou quase)
  const perto = (a: P2, b: P2) => Math.hypot(a[0] - b[0], a[1] - b[1]);
  const cheios = linhas.filter((l) => l.length > 3 && perto(l[0], l[l.length - 1]) < 0.37 * l.reduce((s, p, j) => (j ? s + perto(p, l[j - 1]) : 0), 0));
  for (let y = ly + 0.21; y < hy; y += 0.42) {
    const x: number[] = [];
    for (const l of cheios) for (let j = 0; j < l.length; j++) { const a = l[j], b = l[(j + 1) % l.length]; if (a[1] > y !== b[1] > y) x.push(a[0] + ((y - a[1]) / (b[1] - a[1])) * (b[0] - a[0])); }
    x.sort((a, b) => a - b); for (let j = 0; j + 1 < x.length; j += 2) if (x[j + 1] - x[j] > 0.3) poe([em([x[j], y], 0), em([x[j + 1], y], 0)], 0.5 + ((y - ly) / (hy - ly)) * 0.4, 0.15, 0.2, 1);
  }
  return paraSegmentos(t);
}

let conjunto: Promise<Record<string, string[]>> | null = null;
const pronto = new Map<string, Float32Array>();
const lista = () => (conjunto ??= fetch('/tracos.json').then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status))))).catch((e) => { conjunto = null; throw e; }));
/** O desenho já carregado, ou null enquanto não estiver pronto. */
export const pecaDe = (icone: string) => pronto.get(icone) ?? null;

/** Do pedido ao desenho pronto; null: conversa sem objeto, ou ninguém soube dizer. */
export async function descobre(pedido: string, pergunta: (p: string) => Promise<{ nome?: string; icones?: string[] } | null>): Promise<Tema | null> {
  const perto = temaConhecido(pedido), [todos, dito] = await Promise.all([lista(), perto ? null : pergunta(pedido)]);
  const icone = escolhe(perto ? [perto.icone] : (dito?.icones ?? []), todos);
  if (!icone) return null;
  if (!pronto.has(icone)) pronto.set(icone, emRelevo(todos[icone]));
  return { icone, nome: perto?.nome ?? (dito?.nome || '').toUpperCase() };
}
