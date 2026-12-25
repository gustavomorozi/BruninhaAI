// Ela, pequena e viva, num canto por cima do Home Assistant: o mesmo desenho, a onda da voz e o texto.
import type React from 'react';
import { useRef } from 'react';
import { guardarLugar, porNoLugar, useArrasto } from '../lib/arrastarViva';
import { drawSphere, fire, makeMesh, type Mesh } from '../lib/neuralSphere';

export type LadoViva = 'direita' | 'esquerda';
export type TamanhoViva = 'p' | 'm' | 'g';
export const PROXIMO_TAMANHO: Record<TamanhoViva, TamanhoViva> = { p: 'm', m: 'g', g: 'p' };

/** Desenhista dos dois canvas; chamado pelo laço de quadros da tela de voz. */
export function criarViva() {
  let malha: Mesh | null = null;
  let ultimo = 0;
  let fase = '';
  const onda: number[] = new Array(48).fill(0);
  return (t: number, p: string, lvl: number, orbe: HTMLCanvasElement | null, faixa: HTMLCanvasElement | null, cor: string) => {
    const g = orbe?.getContext('2d');
    if (!orbe || !g || t - ultimo < 30) return;
    ultimo = t;
    malha ??= makeMesh(300, 100, 3, 40);
    const k = Math.min(window.devicePixelRatio || 1, 2);
    const lado = orbe.clientWidth;
    if (orbe.width !== Math.round(lado * k)) orbe.width = orbe.height = Math.round(lado * k);
    g.setTransform(k, 0, 0, k, 0, 0);
    g.clearRect(0, 0, lado, lado);
    if (p !== fase) {
      fire(malha, p === 'thinking' ? 12 : 5, 6);
      fase = p;
    }
    if (Math.random() < (p === 'thinking' ? 0.4 : 0.03 + lvl * 0.6)) fire(malha, 1, 4);
    drawSphere(g, malha, lado / 2, lado * 0.26, t, lvl, cor);

    onda.push(lvl);
    onda.shift();
    const o = faixa?.getContext('2d');
    if (!faixa || !o) return;
    const w = faixa.clientWidth;
    const h = faixa.clientHeight;
    if (faixa.width !== Math.round(w * k)) {
      faixa.width = Math.round(w * k);
      faixa.height = Math.round(h * k);
    }
    o.setTransform(k, 0, 0, k, 0, 0);
    o.clearRect(0, 0, w, h);
    o.fillStyle = cor;
    const passo = w / onda.length;
    onda.forEach((v, i) => {
      const a = Math.max(2, v * h);
      o.globalAlpha = 0.25 + (0.75 * i) / onda.length;
      o.fillRect(i * passo, (h - a) / 2, passo * 0.55, a);
    });
  };
}

type Props = {
  aberta: boolean; // o Home Assistant está na frente
  ativa: boolean; // ligada nas preferências
  lado: LadoViva;
  tamanho: TamanhoViva;
  nome: string;
  falando: boolean; // há algo para mostrar no balão
  eu: string;
  ela: string;
  orbeRef: React.RefObject<HTMLCanvasElement | null>;
  faixaRef: React.RefObject<HTMLCanvasElement | null>;
  onVoltar: () => void;
  onMudar: (m: { viva?: boolean; vivaLado?: LadoViva; vivaTamanho?: TamanhoViva }) => void;
};

export function VozViva(p: Props) {
  const ref = useRef<HTMLElement>(null);
  useArrasto(ref, p.ativa);
  const foco = p.aberta ? 0 : -1;
  const classes = `jv-viva jv-viva-${p.lado} jv-viva-${p.tamanho} ${p.aberta ? 'jv-viva-on' : ''} ${p.falando ? 'jv-viva-fala' : ''}`;
  if (!p.ativa)
    return (
      <aside key="oculta" className={classes} aria-hidden={!p.aberta}>
        <button type="button" className="jv-viva-mostrar" tabIndex={foco} onClick={() => p.onMudar({ viva: true })}>
          Mostrar {p.nome}
        </button>
      </aside>
    );
  return (
    <aside key="viva" ref={ref} className={classes} aria-hidden={!p.aberta}>
      <div className="jv-viva-txt" aria-live="polite">
        <canvas ref={p.faixaRef} />
        {p.eu && <p className="jv-viva-eu">{p.eu}</p>}
        {p.ela && <p>{p.ela.slice(-220)}</p>}
      </div>
      <div className="jv-viva-corpo" data-caixa>
        <button type="button" className="jv-viva-orbe" tabIndex={foco} onClick={p.onVoltar} data-alca
          title="Toque para voltar. Arraste para mudar de lugar." aria-label={`Voltar para a ${p.nome}. As setas mudam de lugar.`}>
          <canvas ref={p.orbeRef} />
        </button>
        <div className="jv-viva-opcoes">
          <button type="button" tabIndex={foco} onClick={() => {
            guardarLugar(null); // volta para o canto
            if (ref.current) porNoLugar(ref.current, null);
            p.onMudar({ vivaLado: p.lado === 'direita' ? 'esquerda' : 'direita' });
          }}>
            Mudar de canto
          </button>
          <button type="button" tabIndex={foco} onClick={() => p.onMudar({ vivaTamanho: PROXIMO_TAMANHO[p.tamanho] })}>
            Tamanho
          </button>
          <button type="button" tabIndex={foco} onClick={() => p.onMudar({ viva: false })}>
            Ocultar
          </button>
        </div>
      </div>
    </aside>
  );
}
