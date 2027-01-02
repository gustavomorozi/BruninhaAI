/**
 * Desenhos em 3D que aparecem enquanto a assistente fala: cada um é um conjunto
 * de traços que se riscam na ordem, como luz desenhando o aparelho no ar.
 * Unidades: o desenho cabe numa bola de raio 1. Nada aqui depende de uma casa.
 */
type P = [number, number, number];
/** um traço; `aceso` só aparece quando o aparelho está ligado */
export type Traco = { pts: P[]; ini: number; dur: number; luz: number; larg: number; aceso: boolean; cai: number };
export type Desenho = 'luz' | 'ar' | 'musica' | 'tela' | 'camera' | 'agua' | 'tomada';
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
  caixa(c: P, s: P, ini: number, luz = 1, raio = 0.08) {
    const canto = (k: number, w: number, h: number): [number, number] => {
      const a = k * TAU, q = Math.floor(k * 4) % 4, sx = q === 0 || q === 3 ? 1 : -1, sy = q < 2 ? 1 : -1;
      return [sx * (w - raio) + raio * Math.cos(a), sy * (h - raio) + raio * Math.sin(a)];
    };
    for (const [j, z] of [-s[2], -s[2] * 0.33, s[2] * 0.33, s[2]].entries()) this.risca(linha(96, (k) => { const [x, y] = canto(k % 1, s[0], s[1]); return [c[0] + x, c[1] + y, c[2] + z]; }), ini + j * 0.06, 0.4, luz * (j % 3 ? 0.35 : 1), j % 3 ? 1 : 1.8);
    for (let i = 0; i < 16; i++) { const [x, y] = canto((i + 0.5) / 16, s[0], s[1]); this.risca([[c[0] + x, c[1] + y, c[2] - s[2]], [c[0] + x, c[1] + y, c[2] + s[2]]], ini + 0.2 + i * 0.012, 0.2, luz * 0.5); }
  }
}

const fazer: Record<Desenho, (l: Lapis) => void> = {
  luz(l) {
    l.risca(linha(12, (k) => [0, 1.25 - k * 0.6, 0]), 0, 0.2, 1.2, 1.8);
    l.torno([[0.1, 0.68], [0.14, 0.6], [0.16, 0.52]], [0, 0, 0], 'y', 0.05, 12, 0.7);
    l.torno([[0.16, 0.5], [0.27, 0.46], [0.38, 0.38], [0.48, 0.27], [0.56, 0.14], [0.61, 0]], [0, 0, 0], 'y', 0.12, 44, 0.62);
    l.torno([[0.03, 0.2], [0.1, 0.13], [0.15, 0.03], [0.13, -0.07], [0.06, -0.13]], [0, 0, 0], 'y', 0.35, 14, 0.8);
    l.risca(linha(90, (k) => [0.045 * Math.cos(k * 40), 0.1 - k * 0.14, 0.045 * Math.sin(k * 40)]), 0.5, 0.2, 5, 1.8, true);
    for (let i = 0; i < 190; i++) { const a = i * 2.39996, r = Math.sqrt((i + 0.5) / 190); l.risca(linha(8, (k) => { const q = 0.06 + r * (0.46 + k * 0.62); return [q * Math.cos(a), -0.02 - k * 1.12, q * Math.sin(a)]; }), 0.5 + r * 0.2, 0.35, 0.3, 1, true, 1.5); }
    for (let i = 1; i < 8; i++) l.risca(volta(90, (a) => [i * 0.165 * Math.cos(a), -1.14, i * 0.165 * Math.sin(a)]), 0.6 + i * 0.03, 0.3, 1.5 / i + 0.2, 1.5, true);
    l.risca(volta(100, (a) => [1.25 * Math.cos(a), -1.14, 1.25 * Math.sin(a)]), 0.55, 0.4, 0.4);
  },
  ar(l) {
    l.caixa([0, 0.35, 0], [1.15, 0.34, 0.26], 0, 1.1, 0.13);
    for (let i = 0; i < 64; i++) { const x = -1.06 + (i / 63) * 2.12; l.risca([[x, 0.17, 0.265], [x, 0.6, 0.265]], 0.2 + i * 0.005, 0.25, i % 8 ? 0.13 : 0.34); }
    for (const y of [0.17, 0.2, 0.6]) l.risca(linha(20, (k) => [-1.08 + k * 2.16, y, 0.268]), 0.22, 0.3, 0.8);
    for (let i = 0; i < 7; i++) l.risca(linha(20, (k) => [-1.02 + k * 2.04, 0.1 - i * 0.008, 0.27 + 0.02 * i]), 0.25 + i * 0.03, 0.3, 0.6);
    for (let i = 0; i < 4; i++) l.risca(linha(30, (k) => [-1.02 + k * 2.04, 0.02 - i * 0.055, 0.25 + i * 0.045]), 0.35 + i * 0.05, 0.3, 1.3, 1.8);
    for (let i = 0; i < 24; i++) { const x = -1.02 + (i / 23) * 2.04; l.risca([[x, 0.02, 0.25], [x, -0.145, 0.385]], 0.45 + i * 0.01, 0.15, 0.6); }
    for (let i = 0; i < 5; i++) l.risca(linha(24, (k) => [-0.98 + k * 1.96, 0.69, -0.18 + i * 0.09]), 0.3 + i * 0.03, 0.3, 0.45);
    l.risca(volta(24, (a) => [0.92 + 0.035 * Math.cos(a), 0.3 + 0.035 * Math.sin(a), 0.27]), 0.6, 0.2, 5, 1.8, true);
    for (let i = 0; i < 150; i++) { const x = -0.98 + (i / 149) * 1.96, f = (i * 7.77) % TAU, d = 0.9 + 0.35 * Math.sin(i * 1.7); l.risca(linha(26, (k) => [x * (1 + k * 0.28) + 0.07 * k * Math.sin(k * 7 + f), -0.14 - k * d * 0.95, 0.34 + k * (0.55 + 0.25 * Math.sin(f)) + 0.06 * Math.sin(k * 6 + f)]), 0.55 + (i % 9) * 0.025, 0.4, 0.5, 1, true, 1.3); }
  },
  musica(l) {
    l.caixa([0, 0, 0], [0.62, 1.05, 0.42], 0, 1, 0.1);
    for (const [y, r] of [[-0.35, 0.46], [0.56, 0.25]]) {
      l.torno([[r, 0.44], [r * 0.95, 0.47], [r * 0.82, 0.43], [r * 0.6, 0.34], [r * 0.38, 0.27], [r * 0.3, 0.32], [r * 0.16, 0.37]], [0, y, 0], 'z', 0.2, 32, 0.6);
      for (let i = 1; i < 7; i++) l.risca(volta(80, (a) => [r * (1 + i * 0.3) * Math.cos(a), y + r * (1 + i * 0.3) * Math.sin(a), 0.5 + i * 0.17]), 0.5 + i * 0.05, 0.35, 1.1 / i + 0.12, 1.5, true);
    }
  },
  tela(l) {
    l.caixa([0, 0.12, 0], [1.25, 0.74, 0.04], 0, 1.1, 0.05);
    l.risca([[-0.35, -0.95, 0.15], [0.35, -0.95, 0.15], [0.35, -0.95, -0.15], [-0.35, -0.95, -0.15], [-0.35, -0.95, 0.15]], 0.3, 0.3, 1, 1.6);
    for (const x of [-0.05, 0.05]) l.risca([[x, -0.62, 0], [x, -0.95, 0]], 0.3, 0.2, 1);
    for (let i = 0; i < 34; i++) l.risca(linha(60, (k) => [-1.17 + k * 2.34, -0.5 + i * 0.038, 0.06 + 0.13 * Math.exp(-((k - 0.5) ** 2) * 9) * Math.sin(k * 16 + i * 0.5)]), 0.35 + i * 0.01, 0.4, 0.5, 1, true);
  },
  camera(l) {
    l.torno([[0.02, 0.62], [0.5, 0.6], [0.56, 0.5], [0.56, 0.3]], [0, 0, 0], 'y', 0, 30, 0.6);
    l.torno([[0.5, 0.28], [0.49, 0.1], [0.42, -0.1], [0.29, -0.26], [0.1, -0.34]], [0, 0, 0], 'y', 0.15, 36, 0.5);
    l.torno([[0.2, 0.4], [0.2, 0.48], [0.13, 0.5], [0.06, 0.48]], [0, 0.02, 0], 'z', 0.35, 20, 1);
    for (let i = 0; i < 40; i++) { const a = (i / 40) * TAU; l.risca([[0, 0, 0.5], [0.75 * Math.cos(a), -0.35 + 0.5 * Math.sin(a), 1.5]], 0.5 + i * 0.006, 0.3, 0.35, 1, true); }
    l.risca(volta(80, (a) => [0.75 * Math.cos(a), -0.35 + 0.5 * Math.sin(a), 1.5]), 0.6, 0.35, 1.4, 1.6, true);
  },
  agua(l) {
    for (let j = 0; j < 40; j++) l.risca(linha(70, (k) => { const x = -1.3 + k * 2.6, z = -1 + j * 0.052; return [x, -0.35 + 0.09 * Math.sin(x * 4 + z * 3) + 0.05 * Math.sin(x * 9 - z * 7), z]; }), (j / 40) * 0.5, 0.4, 0.55);
    for (let i = 0; i < 44; i++) { const a = (i / 44) * TAU, q = 0.5 + 0.3 * Math.sin(i * 2.3); l.risca(linha(18, (k) => [q * k * Math.cos(a), -0.3 + 2.6 * q * k * (1 - k) * 1.5, q * k * Math.sin(a)]), 0.4 + (i % 7) * 0.03, 0.4, 0.8, 1.2, true); }
  },
  tomada(l) {
    l.caixa([0, 0, 0], [0.62, 0.9, 0.08], 0, 1.1, 0.12);
    l.torno([[0.44, 0.09], [0.42, 0.02], [0.38, -0.12]], [0, 0, 0], 'z', 0.2, 28, 0.6);
    for (const [x, y] of [[-0.17, 0.06], [0.17, 0.06], [0, -0.1]]) l.torno([[0.05, -0.1], [0.05, -0.2]], [x, y, 0], 'z', 0.4, 8, 1);
    for (let i = 0; i < 36; i++) { const a = (i / 36) * TAU; l.risca(linha(10, (k) => { const r = 0.5 + k * 0.5, b = a + 0.18 * Math.sin(k * 14 + i); return [r * Math.cos(b), r * Math.sin(b), 0.1 + k * 0.25]; }), 0.5 + (i % 6) * 0.03, 0.3, 0.9, 1.2, true); }
  },
};

/** Segmentos prontos para a placa: a(3) início, b(3) fim, luz, largura(+10 = só aceso). */
export function segmentos(d: Desenho): Float32Array {
  const l = new Lapis();
  fazer[d](l);
  const fim = Math.max(...l.t.map((t) => t.ini + t.dur)), v: number[] = [];
  for (const t of l.t) for (let i = 1; i < t.pts.length; i++) {
    const n = t.pts.length - 1;
    const some = t.cai ? (1 - (i - 1) / n) ** t.cai : 1;
    v.push(...t.pts[i - 1], (t.ini + (t.dur * (i - 1)) / n) / fim, ...t.pts[i], (t.ini + (t.dur * i) / n) / fim, t.luz * some, t.larg + (t.aceso ? 10 : 0));
  }
  return new Float32Array(v);
}
