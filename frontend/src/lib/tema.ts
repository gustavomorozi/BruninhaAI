// Cor do tema: a única fonte de cor da tela de voz e do destaque do resto do app.
import { useSyncExternalStore } from 'react';
import { trocarIcone } from './icone';

export const CORES = [
  { id: 'azul', nome: 'Azul', hex: '#2f9bff' },
  { id: 'rosa', nome: 'Rosa', hex: '#ff5fb0' },
  { id: 'roxo', nome: 'Roxo', hex: '#a46bff' },
  { id: 'verde', nome: 'Verde', hex: '#2fd574' },
  { id: 'laranja', nome: 'Laranja', hex: '#ff8a1f' },
  { id: 'vermelho', nome: 'Vermelho', hex: '#ff4d5e' },
] as const;

const CHAVE = 'bruninha.tema';
// Fundos de referência: o ponto mais claro de cada modo onde a cor vira texto.
const FUNDO_ESCURO = '#1a1a24';
const FUNDO_CLARO = '#f4f4f5';

const rgb = (hex: string) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
const paraHex = (v: number[]) => '#' + v.map((n) => Math.round(n).toString(16).padStart(2, '0')).join('');

/** Mistura duas cores '#rrggbb'; t = quanto da segunda. */
export function misturar(a: string, b: string, t: number): string {
  const y = rgb(b);
  return paraHex(rgb(a).map((x, i) => x + (y[i] - x) * t));
}

/** Contraste WCAG entre duas cores, de 1 a 21. */
export function contraste(a: string, b: string): number {
  const luz = (hex: string) => {
    const [r, g, bl] = rgb(hex).map((n) => {
      const c = n / 255;
      return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * r + 0.7152 * g + 0.0722 * bl;
  };
  const [x, y] = [luz(a), luz(b)].sort((m, n) => n - m);
  return (x + 0.05) / (y + 0.05);
}

/** Preto ou branco, o que se lê melhor sobre `fundo`. */
export const sobre = (fundo: string): string =>
  contraste(fundo, '#000000') >= contraste(fundo, '#ffffff') ? '#000000' : '#ffffff';

/** Clareia ou escurece a cor até ela se ler (AA, 4,5:1) sobre `fundo`. */
export function legivel(hex: string, fundo: string): string {
  const alvo = sobre(fundo);
  let cor = hex;
  for (let t = 0.05; contraste(cor, fundo) < 4.5 && t <= 1; t += 0.05) cor = misturar(hex, alvo, t);
  return cor;
}

/** Matiz em graus, 0 a 360. */
export function matiz(hex: string): number {
  const [r, g, b] = rgb(hex);
  const max = Math.max(r, g, b);
  const d = max - Math.min(r, g, b);
  if (!d) return 0;
  const h = max === r ? (g - b) / d : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return (h * 60 + 360) % 360;
}

/** Valor salvo (id de uma cor ou '#rrggbb') -> cor. Qualquer outra coisa é azul. */
export function corDoValor(valor: string | null): string {
  if (valor && /^#[0-9a-f]{6}$/i.test(valor)) return valor.toLowerCase();
  return (CORES.find((c) => c.id === valor) ?? CORES[0]).hex;
}

/** As variáveis CSS de uma cor: tela de voz (sempre escura) e app (claro e escuro). */
export function cssDoTema(cor: string): string {
  const app = (fundo: string, escuro: boolean) => {
    const a = legivel(cor, fundo);
    const suave = (p: number) => `color-mix(in srgb,${a} ${p}%,transparent)`;
    return [
      `--color-accent:${a}`,
      `--color-accent-hover:${misturar(a, escuro ? '#ffffff' : '#000000', 0.2)}`,
      `--color-accent-subtle:${suave(10)}`,
      `--color-accent-glow:${suave(28)}`,
      `--color-accent-purple:${a}`,
      `--color-accent-purple-hover:${misturar(a, escuro ? '#ffffff' : '#000000', 0.2)}`,
      `--color-accent-purple-subtle:${suave(11)}`,
      `--color-accent-blue-subtle:${suave(11)}`,
      `--color-on-accent:${sobre(a)}`,
      `--color-user-bubble:${escuro ? suave(16) : a}`,
      `--color-user-bubble-text:${escuro ? '#ededef' : sobre(a)}`,
      ...(escuro ? [`--color-input-border:${suave(16)}`] : []),
    ].join(';');
  };
  const escuro = app(FUNDO_ESCURO, true);
  return [
    `:root{${app(FUNDO_CLARO, false)}}`,
    `@media (prefers-color-scheme:dark){:root:not(.light){${escuro}}}`,
    `:root.dark{${escuro}}`,
    // --acc: texto, bordas e brilho; --acc-fill/--acc-on: botão preenchido; --giro: humanoide (vermelho).
    `.jv{--acc:${legivel(cor, FUNDO_ESCURO)};--acc-fill:${cor};--acc-on:${sobre(cor)};--giro:${Math.round(matiz(cor) - 353)}deg}`,
  ].join('\n');
}

function ler(): string {
  try {
    return localStorage.getItem(CHAVE) || CORES[0].id;
  } catch {
    return CORES[0].id;
  }
}

let valor = ler();
const ouvintes = new Set<() => void>();

export function aplicarTema(): void {
  if (typeof document === 'undefined') return;
  let estilo = document.getElementById('tema');
  if (!estilo) {
    estilo = document.createElement('style');
    estilo.id = 'tema';
    document.head.append(estilo);
  }
  const cor = corDoValor(valor);
  estilo.textContent = cssDoTema(cor);
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', misturar('#050505', cor, 0.2));
  trocarIcone(cor);
}

/** Troca a cor na hora e guarda a escolha (id de CORES ou '#rrggbb'). */
export function definirTema(novo: string): void {
  valor = novo;
  try {
    localStorage.setItem(CHAVE, novo);
  } catch {
    /* vale só até fechar */
  }
  aplicarTema();
  ouvintes.forEach((avisar) => avisar());
}

export const valorDoTema = (): string => valor;
/** A pessoa já escolheu uma cor neste navegador? */
export function temEscolha(): boolean {
  try {
    return !!localStorage.getItem(CHAVE);
  } catch {
    return false;
  }
}
/** A cor escolhida, sem ajuste (para desenhar o orbe). */
export const corAtual = (): string => corDoValor(valor);

function assinar(avisar: () => void) {
  ouvintes.add(avisar);
  return () => void ouvintes.delete(avisar);
}

/** Avisa quem está fora do React. */
export const aoMudarTema = assinar;

export const useTema = (): string => useSyncExternalStore(assinar, valorDoTema, valorDoTema);
