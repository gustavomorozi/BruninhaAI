/**
 * Desenhos em 3D que aparecem enquanto a assistente fala: cada um é um conjunto
 * de traços que se riscam na ordem, como luz desenhando o aparelho no ar.
 * Unidades: o desenho cabe numa bola de raio 1. Nada aqui depende de uma casa.
 */
type P = [number, number, number];
/** um traço; `aceso` só aparece quando o aparelho está ligado */
export type Traco = { pts: P[]; ini: number; dur: number; luz: number; larg: number; aceso: boolean; cai: number };
export const DESENHOS = ['luz', 'fita', 'ar', 'ventilador', 'musica', 'tv', 'projetor', 'tvbox', 'camera', 'agua', 'tomada', 'robo', 'computador', 'impressora'] as const;
export type Desenho = (typeof DESENHOS)[number];
const TAU = Math.PI * 2;
const volta = (n: number, f: (a: number) => P): P[] => Array.from({ length: n + 1 }, (_, i) => f((i / n) * TAU));
const linha = (n: number, f: (k: number) => P): P[] => Array.from({ length: n + 1 }, (_, i) => f(i / n));

class Lapis {
  t: Traco[] = [];
  risca(pts: P[], ini: number, dur = 0.3, luz = 0.6, larg = 1, aceso = false, cai = 0) { this.t.push({ pts, ini, dur, luz, larg, aceso, cai }); }
  /** gira um perfil (raio, altura) em volta do eixo: anéis e meridianos */
  torno(perfil: [number, number][], c: P, eixo: 'y' | 'z', ini: number, meridianos = 24, luz = 0.5) {
    const em = (r: number, h: number, a: number): P => eixo === 'y' ? [c[0] + r * Math.cos(a), c[1] + h, c[2] + r * Math.sin(a)] : [c[0] + r * Math.cos(a), c[1] + r * Math.sin(a), c[2] + h];
    perfil.forEach(([r, h], i) => this.risca(volta(72, (a) => em(r, h, a + i)), ini + (i / perfil.length) * 0.35, 0.3, i === 0 || i === perfil.length - 1 ? luz * 2.2 : luz * 0.75, i === 0 || i === perfil.length - 1 ? 1.8 : 1));
    for (let m = 0; m < meridianos; m++) this.risca(perfil.map(([r, h]) => em(r, h, (m / meridianos) * TAU)), ini + 0.15 + (m / meridianos) * 0.35, 0.3, luz * 0.55);
  }
  /** repete um contorno ao longo de um eixo e liga as fatias com nervuras: qualquer corpo de perfil constante */
  corpo(perfil: P2[], eixo: 'x' | 'y' | 'z', fatias: number[], ini: number, nervuras = 16, luz = 1) {
    const em = ([u, v]: P2, w: number): P => eixo === 'z' ? [u, v, w] : eixo === 'y' ? [u, w, v] : [w, v, u];
    const ult = fatias.length - 1;
    fatias.forEach((w, i) => { const borda = i === 0 || i === ult; this.risca(perfil.map((q) => em(q, w)), ini + i * (0.2 / (ult + 1)), 0.4, luz * (borda ? 1 : 0.28), borda ? 1.8 : 1); });
    for (let i = 0; i < nervuras; i++) { const q = perfil[Math.floor((i / nervuras) * (perfil.length - 1))]; this.risca([em(q, fatias[0]), em(q, fatias[ult])], ini + 0.2 + (i / nervuras) * 0.2, 0.2, luz * 0.4); }
  }
}
type P2 = [number, number];
/** retângulo de cantos redondos, com centro e meia-largura/altura */
const arred = (w: number, h: number, r: number, x = 0, y = 0): P2[] => {
  const v: P2[] = [];
  for (const [sx, sy, a0] of [[1, 1, 0], [-1, 1, 1], [-1, -1, 2], [1, -1, 3]]) for (let i = 0; i <= 8; i++) { const a = ((a0 + i / 8) * TAU) / 4; v.push([x + sx * (w - r) + r * Math.cos(a), y + sy * (h - r) + r * Math.sin(a)]); }
  return [...v, v[0]];
};
const disco = (r: number, x = 0, y = 0, n = 64): P2[] => Array.from({ length: n + 1 }, (_, i) => [x + r * Math.cos((i / n) * TAU), y + r * Math.sin((i / n) * TAU)]);
const passos = (a: number, b: number, n: number) => Array.from({ length: n + 1 }, (_, i) => a + ((b - a) * i) / n);
const noZ = (q: P2[], z: number): P[] => q.map(([x, y]) => [x, y, z]);
const noY = (q: P2[], y: number): P[] => q.map(([x, z]) => [x, y, z]);

const fazer: Record<Desenho, (l: Lapis) => void> = {
  // lâmpada de rosca
  luz(l) {
    l.torno([[0.07, 0.98], [0.2, 0.93], [0.25, 0.84]], [0, 0, 0], 'y', 0, 14, 0.8);
    l.risca(linha(150, (k) => { const a = k * TAU * 4; return [0.27 * Math.cos(a), 0.84 - k * 0.36, 0.27 * Math.sin(a)]; }), 0.06, 0.35, 1.5, 1.7);
    l.torno([[0.28, 0.46], [0.34, 0.34], [0.46, 0.14], [0.6, -0.06]], [0, 0, 0], 'y', 0.15, 30, 0.55);
    l.torno([[0.62, -0.1], [0.66, -0.28], [0.63, -0.47], [0.53, -0.65], [0.36, -0.79], [0.14, -0.86]], [0, 0, 0], 'y', 0.25, 30, 0.45);
    l.torno([[0.3, -0.1], [0.3, -0.13]], [0, 0, 0], 'y', 0.4, 12, 0.8);
    for (let i = 0; i < 10; i++) { const a = (i / 10) * TAU; l.risca(volta(12, (b) => [0.21 * Math.cos(a) + 0.04 * Math.cos(b), -0.14, 0.21 * Math.sin(a) + 0.04 * Math.sin(b)]), 0.45 + i * 0.01, 0.15, 5, 1.8, true); }
    for (let i = 0; i < 230; i++) { const y = 1 - (i + 0.5) / 115, a = i * 2.39996, q = Math.sqrt(1 - y * y); if (y > 0.35) continue; const d = 0.55 + 0.25 * Math.sin(i * 3.1); l.risca(linha(8, (k) => { const r = 0.72 + k * d; return [r * q * Math.cos(a), -0.26 + r * y, r * q * Math.sin(a)]; }), 0.55 + (i % 11) * 0.02, 0.35, 0.75, 1.2, true, 1.5); }
  },
  // rolo de fita de LED com a ponta solta
  fita(l) {
    const meio = (k: number): [number, number] => { const sol = 0.72; if (k < sol) { const a = (k / sol) * TAU * 2.6 + 1.2, r = 0.34 + (k / sol) * 0.3; return [-0.45 + r * Math.cos(a), 0.2 + r * Math.sin(a)]; } const q = (k - sol) / (1 - sol), a = TAU * 2.6 + 1.2, x0 = -0.45 + 0.64 * Math.cos(a), y0 = 0.2 + 0.64 * Math.sin(a); return [x0 + q * (1.35 - x0), y0 * (1 - q) + q * -0.55 + 0.26 * Math.sin(q * TAU * 1.1) * (1 - q * 0.3)]; };
    for (const z of [-0.16, 0.16]) l.risca(linha(300, (k) => [...meio(k), z]), 0, 0.7, 1.1, 1.7);
    for (let i = 0; i <= 110; i++) { const [x, y] = meio(i / 110); l.risca([[x, y, -0.16], [x, y, 0.16]], 0.05 + (i / 110) * 0.6, 0.1, i % 3 ? 0.16 : 0.5); }
    for (let i = 0; i < 74; i++) {
      const k = (i + 0.5) / 74, [x, y] = meio(k), [x2, y2] = meio(k + 0.004), n = Math.hypot(x2 - x, y2 - y) || 1, tx = ((x2 - x) / n) * 0.03, ty = ((y2 - y) / n) * 0.03;
      l.risca([[x - tx, y - ty, -0.05], [x + tx, y + ty, -0.05], [x + tx, y + ty, 0.05], [x - tx, y - ty, 0.05], [x - tx, y - ty, -0.05]], 0.15 + k * 0.6, 0.1, 0.7);
      l.risca([[x - tx, y - ty, 0], [x + tx, y + ty, 0]], 0.4 + k * 0.4, 0.1, 6, 2.2, true);
      for (const s of [-1, 1]) l.risca(linha(6, (q) => [x - s * ty * (2 + q * 9), y + s * tx * (2 + q * 9), 0]), 0.45 + k * 0.4, 0.2, 0.6, 1.2, true, 1.4);
    }
  },
  // split de parede, frente lisa e curva
  ar(l) {
    const perfil: P2[] = [[-0.3, 0.72], [0.12, 0.72], [0.2, 0.7], [0.26, 0.64], [0.3, 0.52], [0.32, 0.36], [0.31, 0.2], [0.27, 0.08], [0.2, 0.01], [0.04, -0.03], [-0.3, -0.03], [-0.3, 0.72]];
    l.corpo(perfil, 'x', [-1.3, -1.27, 1.27, 1.3], 0, 11, 1);
    l.risca(linha(30, (k) => [-1.26 + k * 2.52, 0.17, 0.315]), 0.25, 0.3, 0.9, 1.4); // onde a tampa abre
    for (let i = 0; i < 6; i++) l.risca(linha(24, (k) => [-1.2 + k * 2.4, 0.725, -0.22 + i * 0.065]), 0.25 + i * 0.03, 0.3, 0.45);
    for (let i = 0; i < 48; i++) { const x = -1.2 + (i / 47) * 2.4; l.risca([[x, 0.725, -0.22], [x, 0.725, 0.105]], 0.3 + i * 0.004, 0.15, 0.2); }
    const aba = arred(1.12, 0.085, 0.05); l.risca(aba.map(([x, v]) => [x, -0.03 - (v + 0.085) * 0.72, 0.2 + (v + 0.085) * 0.95]), 0.4, 0.35, 1.5, 1.8);
    l.risca(linha(30, (k) => [-1.08 + k * 2.16, -0.09, 0.28]), 0.45, 0.3, 0.6);
    for (let i = 0; i < 17; i++) { const x = -1.06 + (i / 16) * 2.12; l.risca([[x, -0.02, 0.06], [x + 0.03, -0.03, 0.2]], 0.45 + i * 0.01, 0.15, 0.6); }
    for (const y of [0.3, 0.38]) for (const x of [0.86, 0.94]) l.risca([[x, y, 0.325], [x, y + 0.06, 0.325]], 0.55, 0.15, 4, 1.8, true); // visor
    l.risca([[0.86, 0.3, 0.325], [0.94, 0.3, 0.325]], 0.55, 0.1, 4, 1.8, true); l.risca([[0.86, 0.44, 0.325], [0.94, 0.44, 0.325]], 0.55, 0.1, 4, 1.8, true);
    for (let i = 0; i < 150; i++) { const x = -1.08 + (i / 149) * 2.16, f = (i * 7.77) % TAU, d = 0.9 + 0.35 * Math.sin(i * 1.7); l.risca(linha(26, (k) => [x * (1 + k * 0.22) + 0.07 * k * Math.sin(k * 7 + f), -0.17 - k * d * 0.95, 0.38 + k * (0.55 + 0.25 * Math.sin(f)) + 0.06 * Math.sin(k * 6 + f)]), 0.55 + (i % 9) * 0.025, 0.4, 0.5, 1, true, 1.3); }
  },
  ventilador(l) {
    const c: P = [0, 0.35, 0];
    for (const z of [0.2, -0.16]) { for (let i = 1; i <= 5; i++) l.risca(volta(80, (a) => [c[0] + 0.15 * i * Math.cos(a), c[1] + 0.15 * i * Math.sin(a), z * (1.25 - (i / 5) ** 3 * 0.6)]), i * 0.03, 0.35, i === 5 ? 1.4 : 0.35, i === 5 ? 1.8 : 1); for (let i = 0; i < 40; i++) { const a = (i / 40) * TAU; l.risca(linha(8, (k) => [c[0] + (0.1 + k * 0.65) * Math.cos(a), c[1] + (0.1 + k * 0.65) * Math.sin(a), z * (1.25 - k ** 3 * 0.6)]), 0.1 + i * 0.006, 0.2, 0.3); } }
    for (let p = 0; p < 3; p++) for (let q = 0; q < 5; q++) l.risca(linha(20, (k) => { const a = (p / 3) * TAU + (q / 4 - 0.5) * 1.25 * Math.sin(Math.min(1, 0.25 + k) * 1.8), r = 0.1 + k * 0.55; return [r * Math.cos(a), c[1] + r * Math.sin(a), 0.06 - q * 0.03]; }), 0.3 + p * 0.05, 0.3, 0.8);
    l.torno([[0.03, 0], [0.11, -0.03], [0.1, -0.3]], [0, 0.35, 0.28], 'z', 0.25, 12, 0.7);
    for (const x of [-0.04, 0.04]) l.risca([[x, -0.42, -0.1], [x, -1.0, -0.1]], 0.35, 0.3, 1.1, 1.6);
    l.torno([[0.06, 0.05], [0.4, 0.03], [0.44, 0]], [0, -1.05, -0.1], 'y', 0.4, 24, 0.6);
    for (let i = 0; i < 90; i++) { const a = i * 2.39996, r = 0.68 * Math.sqrt((i + 0.5) / 90); l.risca(linha(14, (k) => { const b = a + k * 1.3; return [r * (1 + k * 0.3) * Math.cos(b), c[1] + r * (1 + k * 0.3) * Math.sin(b), 0.3 + k * 1.1]; }), 0.55 + (i % 7) * 0.03, 0.35, 0.5, 1, true, 1.3); }
  },
  // caixa portátil deitada, de tecido, com os graves nas pontas
  musica(l) {
    const gira = (r: number): P2[] => disco(r, 0, 0, 72);
    l.corpo(gira(0.46), 'x', [-0.98, -0.93, 0.93, 0.98], 0, 10, 0.9);
    for (let f = 0; f < 2; f++) for (let i = 0; i < 46; i++) l.risca(linha(40, (k) => { const a = (i / 46) * TAU + (f ? -1 : 1) * k * 2.2; return [-0.92 + k * 1.84, 0.465 * Math.sin(a), 0.465 * Math.cos(a)]; }), 0.1 + i * 0.006, 0.4, 0.16);
    for (const s of [-1, 1]) { for (const [r, x] of [[0.4, 1], [0.34, 1.03], [0.2, 1.04], [0.17, 1.0]]) l.risca(volta(64, (a) => [s * x, r * Math.sin(a), r * Math.cos(a)]), 0.25, 0.3, r === 0.34 ? 1.5 : 0.8, 1.5); for (let i = 1; i < 6; i++) l.risca(volta(70, (a) => [s * (1.05 + i * 0.1), (0.3 + i * 0.07) * Math.sin(a), (0.3 + i * 0.07) * Math.cos(a)]), 0.5 + i * 0.05, 0.3, 1.5 / i, 1.5, true); }
    l.risca(arred(0.34, 0.1, 0.04).map(([x, v]) => [x, 0.03 + v, Math.sqrt(0.49 ** 2 - v * v)]), 0.35, 0.3, 1.4, 1.6); // placa da marca, sem marca
    for (const x of [-0.45, -0.2, 0.2, 0.45]) l.risca(volta(20, (a) => [x + 0.055 * Math.cos(a), 0.475, 0.055 * Math.sin(a)]), 0.4, 0.2, 1.2, 1.4);
    l.risca([[-0.7, -0.47, 0.18], [0.7, -0.47, 0.18]], 0.3, 0.2, 0.9); l.risca([[-0.7, -0.47, -0.18], [0.7, -0.47, -0.18]], 0.3, 0.2, 0.9);
    for (let i = 0; i < 5; i++) l.risca([[-0.14 + i * 0.07, -0.4, 0.27], [-0.1 + i * 0.07, -0.4, 0.27]], 0.5, 0.2, 5, 2, true);
  },
  // TV fina de mesa, base em V
  tv(l) {
    l.corpo(arred(1.32, 0.76, 0.03, 0, 0.18), 'z', [-0.03, 0.03], 0, 12, 1.2);
    l.risca(noZ(arred(1.28, 0.71, 0.01, 0, 0.2), 0.035), 0.12, 0.45, 0.9);
    l.risca([[-0.06, -0.58, 0.032], [0.06, -0.58, 0.032]], 0.3, 0.1, 3, 1.6, true);
    for (const x of [-0.05, 0.05]) l.risca([[x, -0.58, 0], [x, -0.8, 0]], 0.3, 0.2, 1.1, 1.6);
    for (const s of [-1, 1]) for (const d of [0, 0.07]) l.risca(linha(20, (k) => [s * k * (0.62 - d), -0.8 - k * 0.03, -0.12 + d + k * 0.44]), 0.35, 0.3, 1.2, 1.7);
    for (const s of [-1, 1]) l.risca([[s * 0.62, -0.83, 0.32], [s * 0.55, -0.83, 0.39]], 0.5, 0.1, 1.2, 1.7);
    for (let i = 0; i < 36; i++) l.risca(linha(64, (k) => [-1.24 + k * 2.48, -0.46 + i * 0.0375, 0.05 + 0.13 * Math.exp(-((k - 0.5) ** 2) * 8) * Math.sin(k * 15 + i * 0.45)]), 0.35 + i * 0.009, 0.4, 0.6, 1, true);
  },
  // projetor de mesa: corpo arredondado, lente grande, grade nas laterais e suporte em U
  projetor(l) {
    const c: P2 = [0, 0.24];
    l.corpo(arred(0.66, 0.5, 0.2, ...c), 'z', [-0.72, -0.68, 0.5, 0.56], 0, 14, 1);
    l.risca(noZ(arred(0.62, 0.46, 0.17, ...c), 0.58), 0.12, 0.4, 1.3, 1.7);
    for (const [r, z] of [[0.33, 0.585], [0.31, 0.61], [0.25, 0.56], [0.2, 0.5], [0.15, 0.45], [0.09, 0.47]]) l.risca(noZ(disco(r, -0.22, 0.28), z), 0.2 + (0.33 - r) * 0.6, 0.3, r > 0.3 ? 1.6 : 0.9, r > 0.3 ? 1.9 : 1.3);
    for (let i = 0; i < 24; i++) { const a = (i / 24) * TAU; l.risca([[-0.22 + 0.25 * Math.cos(a), 0.28 + 0.25 * Math.sin(a), 0.56], [-0.22 + 0.15 * Math.cos(a), 0.28 + 0.15 * Math.sin(a), 0.45]], 0.35, 0.2, 0.4); }
    l.risca(noZ(arred(0.1, 0.1, 0.035, 0.36, 0.28), 0.585), 0.35, 0.25, 1.4, 1.5); l.risca(noZ(arred(0.075, 0.05, 0.02, 0.36, 0.3), 0.59), 0.4, 0.2, 0.7);
    for (const s of [-1, 1]) {
      const x = s * 0.665; l.risca(arred(0.46, 0.36, 0.12, -0.1, c[1]).map(([z, y]) => [x, y, z]), 0.2, 0.3, 0.9, 1.4);
      for (let i = 0; i < 22; i++) for (let j = 0; j < 5; j++) { const z = -0.52 + i * 0.04, y = -0.06 + j * 0.125 + (i % 2) * 0.05; l.risca([[x, y, z], [x, y + 0.085, z]], 0.25 + i * 0.008, 0.1, 0.5); }
      // haste do suporte
      const h: P2[] = [[-0.3, -0.52], [-0.16, 0.16], [-0.1, 0.24], [-0.02, 0.24], [0.04, 0.16], [0.18, -0.52]]; for (const d of [0.07, 0.11]) l.risca(h.map(([z, y]) => [s * (0.66 + d), y, z]), 0.3, 0.35, 1.3, 1.8);
      l.risca(volta(30, (a) => [s * 0.78, 0.15 + 0.06 * Math.sin(a), -0.06 + 0.06 * Math.cos(a)]), 0.4, 0.2, 1.6, 1.6);
    }
    for (const z of [-0.3, 0.18]) for (const d of [0, 0.045]) l.risca(linha(40, (k) => { const a = k * Math.PI, e = Math.sign(Math.cos(a)) * Math.abs(Math.cos(a)) ** 0.28; return [(0.77 - d) * e, -0.52 - (0.24 - d) * Math.sin(a) ** 0.35, z]; }), 0.35, 0.35, 1.3, 1.8);
    for (const x of [-0.4, 0, 0.4]) l.torno([[0.06, 0], [0.045, -0.07]], [x, -0.26, 0.36], 'y', 0.4, 6, 0.7);
    // o feixe e o quadro que ele projeta
    const quadro = (w: number): P[] => arred(w, w * 0.5625, 0.01, -0.22, 0.3).map(([x, y]) => [x, y, 0.62 + w * 1.35]);
    for (let i = 0; i < 120; i++) { const a = i * 2.39996, r = Math.sqrt((i + 0.5) / 120), u = Math.max(-1, Math.min(1, r * Math.cos(a) * 1.3)), v = Math.max(-1, Math.min(1, r * Math.sin(a) * 1.3)); l.risca(linha(10, (k) => [-0.22 + u * (0.1 + k * 0.62), 0.28 + v * (0.1 + k * 0.32), 0.62 + k * 0.95]), 0.55 + r * 0.1, 0.35, 0.42, 1, true, 1.2); }
    l.risca(quadro(0.66), 0.7, 0.25, 1.5, 1.6, true);
    for (const r of [0.05, 0.1]) l.risca(noZ(disco(r, -0.22, 0.28, 30), 0.5), 0.5, 0.2, 4, 2, true);
  },
  // caixinha de TV com o controle ao lado
  tvbox(l) {
    l.corpo(arred(0.62, 0.62, 0.16, -0.3, 0), 'y', [-0.3, -0.27, -0.06, -0.03], 0, 20, 1);
    l.risca(noY(arred(0.5, 0.5, 0.12, -0.3, 0), -0.025), 0.15, 0.35, 0.5);
    for (let i = 0; i < 11; i++) l.risca([[-0.5 + i * 0.04, -0.025, -0.06], [-0.5 + i * 0.04, -0.025, 0.06]], 0.3, 0.15, 0.5);
    l.risca(linha(40, (k) => [-0.78 + k * 0.96, -0.17, 0.625]), 0.3, 0.3, 3, 1.9, true);
    for (const x of [-0.7, -0.52, -0.26, -0.02]) l.risca(arred(0.07, 0.035, 0.01, x, -0.17).map(([a, b]) => [a, b, -0.625]), 0.3, 0.2, 0.9);
    l.corpo(arred(0.14, 0.52, 0.1, 0.72, 0.1), 'y', [-0.3, -0.24], 0.2, 12, 1);
    l.risca(noY(disco(0.095, 0.72, -0.12, 40), -0.235), 0.4, 0.25, 1.4, 1.5); l.risca(noY(disco(0.04, 0.72, -0.12, 24), -0.235), 0.45, 0.2, 0.9);
    for (let i = 0; i < 9; i++) l.risca(noY(disco(0.022, 0.65 + (i % 3) * 0.07, 0.08 + Math.floor(i / 3) * 0.1, 14), -0.235), 0.45 + i * 0.01, 0.15, 0.8);
    for (let i = 1; i < 7; i++) l.risca(linha(30, (k) => { const a = (k - 0.5) * 1.5, r = i * 0.17; return [-0.3 + r * Math.sin(a), 0.02 + r * Math.cos(a), 0]; }), 0.5 + i * 0.05, 0.3, 1.8 / i + 0.3, 1.7, true);
  },
  // câmera de parede, cilíndrica, com braço
  camera(l) {
    l.torno([[0.37, 0.5], [0.4, 0.47], [0.4, -0.55], [0.34, -0.66], [0.12, -0.7]], [0, 0.1, 0], 'z', 0, 30, 0.55);
    l.torno([[0.33, 0.49], [0.31, 0.42], [0.19, 0.4], [0.17, 0.46], [0.1, 0.44], [0.05, 0.45]], [0, 0.1, 0], 'z', 0.2, 18, 0.9);
    for (let i = 0; i < 12; i++) { const a = (i / 12) * TAU; l.risca(volta(12, (b) => [0.255 * Math.cos(a) + 0.03 * Math.cos(b), 0.1 + 0.255 * Math.sin(a) + 0.03 * Math.sin(b), 0.42]), 0.35 + i * 0.01, 0.15, 1.3, 1.3); }
    for (const s of [0, 0.045]) l.risca(linha(40, (k) => { const a = -0.25 * Math.PI + k * 1.5 * Math.PI; return [(0.45 + s) * Math.cos(a), 0.1 + (0.45 + s) * Math.sin(a), 0.72 - Math.abs(k - 0.5) * 0.35]; }), 0.15, 0.35, 1, 1.5); // aba contra a chuva
    for (const [x, z] of [[0.45 * Math.SQRT1_2, 0.545], [-0.45 * Math.SQRT1_2, 0.545]]) l.risca([[x, 0.1 - 0.45 * Math.SQRT1_2, z], [x, 0.1 - 0.45 * Math.SQRT1_2, -0.5]], 0.3, 0.25, 0.8);
    for (const d of [-0.06, 0.06]) l.risca([[d, -0.29, -0.3], [d, -0.52, -0.36], [d, -0.6, -0.62], [d, -0.6, -0.95]], 0.3, 0.3, 1.2, 1.7);
    l.torno([[0.3, -0.03], [0.3, 0.03]], [0, -0.6, -0.97], 'z', 0.4, 12, 0.7);
    for (let i = 0; i < 40; i++) { const a = (i / 40) * TAU; l.risca([[0, 0.1, 0.48], [0.72 * Math.cos(a), -0.05 + 0.46 * Math.sin(a), 1.55]], 0.5 + i * 0.006, 0.3, 0.35, 1, true); }
    l.risca(volta(80, (a) => [0.72 * Math.cos(a), -0.05 + 0.46 * Math.sin(a), 1.55]), 0.6, 0.35, 1.4, 1.6, true);
    l.risca(volta(16, (a) => [0.03 * Math.cos(a), 0.1 + 0.03 * Math.sin(a), 0.47]), 0.5, 0.1, 6, 2, true);
  },
  // piscina: borda, água e escada
  agua(l) {
    for (const [w, h, y] of [[1.3, 0.86, 0], [1.12, 0.68, 0], [1.12, 0.68, -0.05]] as const) l.risca(noY(arred(w, h, 0.16), y), 0, 0.5, 1.3, 1.8);
    l.risca(noY(arred(1.05, 0.62, 0.14), -0.62), 0.15, 0.5, 0.45);
    for (let i = 0; i < 20; i++) { const a = arred(1.12, 0.68, 0.16)[Math.floor((i / 20) * 36)], b = arred(1.05, 0.62, 0.14)[Math.floor((i / 20) * 36)]; l.risca([[a[0], -0.05, a[1]], [b[0], -0.62, b[1]]], 0.2 + i * 0.01, 0.25, 0.3); }
    for (let j = 0; j < 30; j++) { const z = -0.64 + j * 0.044; l.risca(linha(64, (k) => { const x = -1.08 + k * 2.16; return [x, -0.14 + 0.035 * Math.sin(x * 6 + z * 5) + 0.02 * Math.sin(x * 13 - z * 9), z]; }), 0.2 + (j / 30) * 0.35, 0.4, 0.5); }
    for (const z of [-0.2, 0.2]) l.risca(linha(40, (k) => k < 0.5 ? [1.24 - 0.22 * (1 - Math.cos(k * TAU)) * 0.5, 0.36 * Math.sin(k * TAU), z] : [1.02, -(k - 0.5) * 1.0, z]), 0.4, 0.35, 1.5, 1.9);
    for (const y of [-0.16, -0.32, -0.46]) l.risca([[1.02, y, -0.2], [1.02, y, 0.2]], 0.5, 0.15, 1.1, 1.5);
    for (let i = 0; i < 52; i++) { const z = -0.5 + ((i * 7) % 13) * 0.083, h = 0.5 + 0.22 * Math.sin(i * 2.3); l.risca(linha(20, (k) => [-1.1 + k * (0.95 + 0.25 * Math.sin(i)), -0.05 + h * 4 * k * (1 - k) * 0.8 - k * 0.08, z * (1 + k * 0.1)]), 0.5 + (i % 7) * 0.03, 0.4, 0.7, 1.2, true); }
  },
  // tomada inteligente: corpo redondo, encaixe de três furos e botão
  tomada(l) {
    l.torno([[0.56, 0.3], [0.62, 0.24], [0.64, 0], [0.6, -0.34], [0.5, -0.4]], [0, 0, 0], 'z', 0, 36, 0.55);
    const seis = (w: number, h: number): P2[] => [[-w, 0], [-w * 0.72, h], [w * 0.72, h], [w, 0], [w * 0.72, -h], [-w * 0.72, -h], [-w, 0]];
    l.risca(noZ(seis(0.43, 0.2), 0.31), 0.2, 0.3, 1.6, 1.9); l.risca(noZ(seis(0.4, 0.17), 0.12), 0.25, 0.3, 0.8);
    seis(0.43, 0.2).slice(1).forEach(([x, y]) => l.risca([[x, y, 0.31], [x * 0.93, y * 0.85, 0.12]], 0.3, 0.2, 0.8));
    for (const [x, y] of [[-0.19, 0.02], [0.19, 0.02], [0, -0.05]]) for (const z of [0.12, 0.02]) l.risca(noZ(disco(0.05, x, y, 24), z), 0.35, 0.2, z > 0.1 ? 1.6 : 0.6, 1.5);
    for (const [x, y] of [[-0.19, 0.02], [0.19, 0.02], [0, -0.05]]) { l.torno([[0.045, -0.4], [0.045, -0.78], [0.03, -0.82]], [x, y, 0], 'z', 0.3, 6, 0.9); }
    l.risca(volta(24, (a) => [0.06 * Math.cos(a), 0.4 + 0.05 * Math.sin(a), 0.315]), 0.4, 0.2, 1.3, 1.5);
    l.risca(volta(90, (a) => [0.59 * Math.cos(a), 0.59 * Math.sin(a), 0.275]), 0.5, 0.35, 4, 2, true);
    for (let i = 1; i < 6; i++) l.risca(volta(90, (a) => [(0.66 + i * 0.1) * Math.cos(a), (0.66 + i * 0.1) * Math.sin(a), 0.27 + i * 0.05]), 0.5 + i * 0.05, 0.3, 1.5 / i, 1.5, true);
    for (const [x, y] of [[-0.19, 0.02], [0.19, 0.02]]) l.risca(noZ(disco(0.03, x, y, 16), 0.13), 0.5, 0.2, 4, 1.8, true);
  },
  // robô aspirador: disco, torre do laser e para-choque
  robo(l) {
    l.torno([[0.9, 0.1], [0.96, 0.06], [0.98, -0.02], [0.96, -0.14], [0.9, -0.18]], [0, 0, 0], 'y', 0, 34, 0.55);
    l.torno([[0.26, 0.1], [0.26, 0.22], [0.23, 0.25]], [0, 0, -0.25], 'y', 0.2, 20, 0.9);
    l.risca(volta(40, (a) => [0.12 * Math.cos(a), 0.252, -0.25 + 0.12 * Math.sin(a)]), 0.3, 0.2, 0.7);
    l.risca(linha(60, (k) => { const a = k * Math.PI; return [1.02 * Math.cos(a), -0.04, 1.02 * Math.sin(a)]; }), 0.25, 0.35, 1.5, 1.9);
    for (const y of [0.0, -0.1]) l.risca(linha(60, (k) => { const a = k * Math.PI; return [1.0 * Math.cos(a), y, 1.0 * Math.sin(a)]; }), 0.3, 0.3, 0.7);
    l.risca(noY(arred(0.2, 0.05, 0.05, 0, 0.45), 0.105), 0.35, 0.25, 1.4, 1.5); for (const x of [-0.1, 0.1]) l.risca(volta(20, (a) => [x + 0.03 * Math.cos(a), 0.108, 0.45 + 0.03 * Math.sin(a)]), 0.45, 0.15, 5, 1.8, true);
    l.risca([[-0.66, 0.105, -0.6], [0.66, 0.105, -0.6]], 0.3, 0.25, 0.7);
    for (let i = 0; i < 9; i++) { const a = (i / 9) * TAU; l.risca([[0.72, -0.2, 0.72], [0.72 + 0.34 * Math.cos(a), -0.22, 0.72 + 0.34 * Math.sin(a)]], 0.4, 0.2, 0.7); }
    for (let i = 0; i < 90; i++) { const a = (i / 90) * TAU; l.risca([[0.28 * Math.cos(a), 0.17, -0.25 + 0.28 * Math.sin(a)], [1.55 * Math.cos(a), 0.17, 1.55 * Math.sin(a)]], 0.55 + (i % 10) * 0.02, 0.3, 0.35, 1, true, 1); }
    for (const r of [1.2, 1.55]) l.risca(volta(100, (a) => [r * Math.cos(a), 0.17, r * Math.sin(a)]), 0.65, 0.3, 1.2, 1.5, true);
  },
  // computador 2 em 1: tela com apoio atrás e teclado na frente
  computador(l) {
    const inc = (x: number, y: number, z = 0): P => [x, -0.55 + y * 0.97 - z * 0.24, -0.28 - y * 0.26 + z];
    for (const [q, z, luz] of [[arred(1.02, 0.68, 0.06, 0, 0.7), 0, 1.3], [arred(1.02, 0.68, 0.06, 0, 0.7), -0.05, 0.7], [arred(0.93, 0.58, 0.01, 0, 0.7), 0.005, 0.8]] as const) l.risca(q.map(([x, y]) => inc(x, y, z)), 0.05, 0.45, luz, 1.7);
    l.risca([inc(-0.9, 0.45, -0.05), [-0.9, -0.56, -0.95], [0.9, -0.56, -0.95], inc(0.9, 0.45, -0.05)], 0.25, 0.35, 0.9, 1.5);
    l.corpo(arred(1.02, 0.36, 0.05, 0, 0.12), 'y', [-0.6, -0.56], 0.15, 10, 1);
    for (let f = 0; f < 5; f++) for (let i = 0; i < 14; i++) l.risca(noY(arred(0.055, 0.036, 0.01, -0.87 + i * 0.134, -0.16 + f * 0.09), -0.55), 0.25 + f * 0.03 + i * 0.006, 0.12, 0.55);
    l.risca(noY(arred(0.26, 0.075, 0.02, 0, 0.375), -0.55), 0.4, 0.2, 0.9);
    l.risca(volta(12, (a) => inc(0.015 * Math.cos(a), 1.33 + 0.015 * Math.sin(a), 0.006)), 0.4, 0.1, 1.5);
    for (let i = 0; i < 4; i++) l.risca(linha(60, (k) => { const a = k * TAU; return inc((0.1 + i * 0.09) * Math.cos(a) * (1 + 0.08 * Math.sin(a * 5 + i)), 0.7 + (0.1 + i * 0.09) * Math.sin(a) * (1 + 0.08 * Math.sin(a * 5 + i)), 0.02); }), 0.5 + i * 0.05, 0.3, 1.5 - i * 0.25, 1.5, true);
    for (let i = 0; i < 9; i++) for (const s of [-1, 1]) l.risca([inc(s * 0.84, 0.3 + i * 0.09, 0.02), inc(s * (0.84 - 0.1 - 0.2 * Math.abs(Math.sin(i * 1.9))), 0.3 + i * 0.09, 0.02)], 0.55 + i * 0.02, 0.2, 1.2, 1.6, true);
  },
  // impressora 3D de mesa móvel
  impressora(l) {
    l.corpo(arred(0.72, 0.62, 0.04), 'y', [-0.92, -0.78], 0, 12, 1);
    l.corpo(arred(0.56, 0.56, 0.03), 'y', [-0.68, -0.64], 0.1, 8, 0.9);
    for (let i = 1; i < 8; i++) { const q = -0.56 + i * 0.14; l.risca([[q, -0.635, -0.56], [q, -0.635, 0.56]], 0.2, 0.2, 0.22); l.risca([[-0.56, -0.635, q], [0.56, -0.635, q]], 0.2, 0.2, 0.22); }
    for (const s of [-1, 1]) l.corpo(arred(0.045, 0.06, 0.01, s * 0.74, -0.1), 'y', [-0.78, 0.92], 0.1, 6, 1);
    l.corpo(arred(0.05, 0.05, 0.01, -0.1, 0.95), 'x', [-0.79, 0.79], 0.2, 6, 1);
    l.corpo(arred(0.045, 0.045, 0.01, -0.02, 0.0), 'x', [-0.72, 0.72], 0.25, 6, 0.9);
    l.corpo(arred(0.13, 0.15, 0.03, 0.05, -0.02), 'z', [0.02, 0.2], 0.3, 10, 1.1); l.risca(noZ(disco(0.08, 0.05, 0), 0.205), 0.4, 0.2, 0.9);
    l.torno([[0.06, -0.17], [0.05, -0.22], [0.012, -0.29]], [0.05, 0, 0.1], 'y', 0.4, 8, 1);
    l.torno([[0.26, -0.05], [0.26, 0.05]], [-0.3, 1.24, -0.1], 'z', 0.35, 20, 0.6); l.torno([[0.09, -0.05], [0.09, 0.05]], [-0.3, 1.24, -0.1], 'z', 0.4, 10, 0.7);
    l.risca(linha(30, (k) => [-0.05 + k * 0.1, 1.24 - k * 1.1, -0.1 + Math.sin(k * Math.PI) * 0.35 + k * 0.2]), 0.45, 0.3, 0.8);
    for (let i = 0; i < 20; i++) l.risca(volta(36, (a) => { const r = 0.2 + 0.05 * Math.sin(a * 6 + i * 0.16) - i * 0.003; return [0.05 + r * Math.cos(a), -0.62 + i * 0.016, 0.1 + r * Math.sin(a)]; }), 0.45 + i * 0.02, 0.2, 1, 1.3, true); // a peça saindo
    l.risca([[0.05, -0.29, 0.1], [0.05, -0.31, 0.1]], 0.5, 0.1, 8, 2.4, true);
  },
};

/** De quanto acima se olha: o que é baixo e largo só se reconhece visto de cima. */
export const ALTURA: Record<Desenho, number> = { luz: 0.1, fita: 0.12, ar: 0.02, ventilador: 0.1, musica: 0.26, tv: 0.2, projetor: 0.24, tvbox: 0.72, camera: 0.12, agua: 0.62, tomada: 0.14, robo: 0.66, computador: 0.42, impressora: 0.3 };

/** Segmentos prontos para a placa: a(3) início, b(3) fim, luz, largura(+10 = só aceso). */
export function segmentos(d: Desenho): Float32Array {
  const l = new Lapis();
  fazer[d](l);
  return paraSegmentos(l.t);
}
export function paraSegmentos(tracos: Traco[]): Float32Array {
  const fim = Math.max(...tracos.map((t) => t.ini + t.dur)), v: number[] = [];
  for (const t of tracos) for (let i = 1; i < t.pts.length; i++) {
    const n = t.pts.length - 1;
    const some = t.cai ? (1 - (i - 1) / n) ** t.cai : 1;
    v.push(...t.pts[i - 1], (t.ini + (t.dur * (i - 1)) / n) / fim, ...t.pts[i], (t.ini + (t.dur * i) / n) / fim, t.luz * some, t.larg + (t.aceso ? 10 : 0));
  }
  return new Float32Array(v);
}
