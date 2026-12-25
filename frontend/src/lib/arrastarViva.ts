// Ela pequena vai para onde a pessoa arrastar, e fica lá. O lugar é uma fração da folga da janela
// (0 = encostada à esquerda ou em cima, 1 = à direita ou embaixo): nunca sai da tela, mesmo girando,
// mudando o tamanho da janela ou o dela. É deste aparelho, por isso não vai no arquivo de exportar.
// Mexe direto no elemento: redesenhar a tela inteira a cada movimento travaria um PC fraco.
import { type RefObject, useEffect } from 'react';

export type Lugar = { x: number; y: number };
const CHAVE = 'bruninha.vivaLugar';
export const FOLGA_DO_TOQUE = 10; // px: menos que isso é toque, não arrasto

const entre = (v: number) => Math.min(1, Math.max(0, v));

/** Onde fica, em frações, quem tem o centro neste ponto. */
export function lugarDe(centro: Lugar, larg: number, alt: number, janelaL: number, janelaA: number): Lugar {
  const f = (c: number, t: number, j: number) => (j > t ? entre((c - t / 2) / (j - t)) : 0.5);
  return { x: f(centro.x, larg, janelaL), y: f(centro.y, alt, janelaA) };
}

export function lerLugar(): Lugar | null {
  try {
    const d = JSON.parse(localStorage.getItem(CHAVE) || 'null');
    return Number.isFinite(d?.x) && Number.isFinite(d?.y) ? { x: entre(d.x), y: entre(d.y) } : null;
  } catch {
    return null;
  }
}

/** null volta para o canto. */
export function guardarLugar(l: Lugar | null) {
  try {
    if (l) localStorage.setItem(CHAVE, JSON.stringify(l));
    else localStorage.removeItem(CHAVE);
  } catch {
    /* sem armazenamento: vale até fechar */
  }
}

export function porNoLugar(ela: HTMLElement, l: Lugar | null) {
  if (!l) {
    delete ela.dataset.solta;
    return;
  }
  ela.style.setProperty('--vx', String(l.x));
  ela.style.setProperty('--vy', String(l.y));
  // o balão abre para o lado com mais espaço
  ela.dataset.solta = `${l.x < 0.5 ? 'esquerda' : 'direita'} ${l.y < 0.5 ? 'alto' : 'baixo'}`;
}

/** Liga o arrasto. Dentro dela: [data-alca] é onde se pega, [data-caixa] é o que não pode sair da tela. */
export function ligarArrasto(ela: HTMLElement): () => void {
  const alca = ela.querySelector<HTMLElement>('[data-alca]');
  const caixa = ela.querySelector<HTMLElement>('[data-caixa]');
  let lugar = lerLugar();
  porNoLugar(ela, lugar);
  if (!alca || !caixa) return () => {};
  let pego: { id: number; x: number; y: number; centro: Lugar } | null = null;
  let arrastou = false;

  const centro = () => {
    const r = caixa.getBoundingClientRect();
    return { x: r.left + r.width / 2, y: r.top + r.height / 2 };
  };
  const mover = (c: Lugar) => {
    lugar = lugarDe(c, caixa.offsetWidth, caixa.offsetHeight, window.innerWidth, window.innerHeight);
    porNoLugar(ela, lugar);
  };
  const eventos: Record<string, (e: never) => void> = {
    pointerdown: (e: PointerEvent) => {
      if (e.button || pego) return;
      arrastou = false;
      pego = { id: e.pointerId, x: e.clientX, y: e.clientY, centro: centro() };
      alca.setPointerCapture(e.pointerId); // continua mesmo por cima do Home Assistant
    },
    pointermove: (e: PointerEvent) => {
      if (pego?.id !== e.pointerId) return;
      const dx = e.clientX - pego.x;
      const dy = e.clientY - pego.y;
      if (!arrastou && Math.hypot(dx, dy) < FOLGA_DO_TOQUE) return;
      arrastou = true;
      ela.dataset.arrastando = '';
      mover({ x: pego.centro.x + dx, y: pego.centro.y + dy });
    },
    lostpointercapture: (e: PointerEvent) => {
      if (pego?.id !== e.pointerId) return;
      pego = null;
      delete ela.dataset.arrastando;
      if (arrastou) guardarLugar(lugar);
    },
    // soltar depois de arrastar não é tocar nela
    click: (e: MouseEvent) => {
      if (arrastou && e.detail) {
        e.preventDefault();
        e.stopPropagation();
      }
      arrastou = false;
    },
    contextmenu: (e: MouseEvent) => {
      if (pego) e.preventDefault(); // segurar o dedo abriria o menu do navegador
    },
    keydown: (e: KeyboardEvent) => {
      const passo = ({ ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] } as Record<string, number[]>)[e.key];
      if (!passo) return;
      e.preventDefault();
      const c = centro();
      mover({ x: c.x + passo[0] * 32, y: c.y + passo[1] * 32 });
      guardarLugar(lugar);
    },
  };
  for (const [nome, f] of Object.entries(eventos)) alca.addEventListener(nome, f as EventListener, true);
  return () => {
    for (const [nome, f] of Object.entries(eventos)) alca.removeEventListener(nome, f as EventListener, true);
  };
}

/** `vez` muda quando o elemento é outro (ela foi escondida e voltou). */
export function useArrasto(ref: RefObject<HTMLElement | null>, vez: unknown = 0) {
  useEffect(() => (ref.current ? ligarArrasto(ref.current) : undefined), [ref, vez]);
}

export const CSS_ARRASTO = `
.jv-viva [data-alca]{touch-action:none;user-select:none;-webkit-user-select:none}
.jv-viva[data-arrastando] [data-alca]{cursor:grabbing}
.jv-viva[data-solta]{left:calc(var(--vx)*100%);top:calc(var(--vy)*100%);right:auto;bottom:auto;translate:calc(var(--vx)*-100%) calc(var(--vy)*-100%);transform-origin:50% 50%}
.jv-viva[data-solta] .jv-viva-txt{position:absolute;margin:0;transform:none;width:max(150px,min(440px,calc(50vw - 130px)))}
.jv-viva[data-solta~=direita] .jv-viva-txt{right:100%;left:auto}
.jv-viva[data-solta~=esquerda] .jv-viva-txt{left:100%;right:auto}
.jv-viva[data-solta~=alto] .jv-viva-txt{top:0;bottom:auto}
.jv-viva[data-solta~=baixo] .jv-viva-txt{bottom:0;top:auto}
`;
