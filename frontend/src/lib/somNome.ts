// Dois toques curtos e macios ("tu-lim"): a pessoa sabe, sem olhar a tela, que o nome foi ouvido.
const NOTAS = [
  { hz: 659.26, em: 0 }, // mi
  { hz: 987.77, em: 0.09 }, // si: sobe, como quem diz "oi?"
];

/** Só o nome e silêncio por este tempo: a pessoa parou para esperar. Falando direto, não toca no meio. */
export const SOM_SO_NOME_MS = 900;
/** Depois de só o nome, quanto esperar pelo pedido. */
export const SO_NOME_MS = 5000;
/** Respondeu ao nome sozinho: o pedido ainda vale sem o nome por este tempo. */
export const SO_NOME_DEPOIS_MS = 8000;

/** "Bruninha, me escuta": o servidor responde "Pode falar." e ela ouve sem o nome por este tempo. */
export const ESCUTA_MS = 15000;
export const pediuEscuta = (resposta: string) => /^\W*pode falar\W*$/i.test(resposta);

/** O prazo para falar sem o nome não acaba no meio da fala: cada trecho ouvido o empurra um pouco.
 * Só para quem começou dentro dele, e por até um minuto (uma TV ligada não segura para sempre). */
export const seguraEscuta = (ate: number, comecou: number, agora = Date.now()) =>
  agora < ate && agora - comecou < 60000 ? Math.max(ate, agora + 6000) : ate;

/** Quando tocar: no fim da frase inteira, ou logo, se a pessoa disse só o nome e parou. */
export class AvisoDoNome {
  private timer: ReturnType<typeof setTimeout> | undefined;
  private soou = false;

  constructor(private tocar: () => void, private esperarPedido: () => void) {}

  /** A cada trecho ouvido. Devolve quanto silêncio encerra a fala: quem disse só o nome ainda vai pedir. */
  ouviu(soNome: boolean, pauseMs: number): number {
    clearTimeout(this.timer);
    if (!soNome) return pauseMs;
    if (!this.soou)
      this.timer = setTimeout(() => {
        this.soou = true;
        this.tocar();
        this.esperarPedido();
      }, SOM_SO_NOME_MS);
    return Math.max(SO_NOME_MS, pauseMs);
  }

  /** A fala acabou. true: já tocou nesta fala, não toca de novo. */
  fim(): boolean {
    clearTimeout(this.timer);
    const ja = this.soou;
    this.soou = false;
    return ja;
  }
}

/** Toca o aviso. Sintetizado na hora: nada para baixar e nada que o reconhecimento transcreva. */
export function tocarSomDoNome(ctx: AudioContext, volume = 0.22): void {
  if (ctx.state === 'suspended') void ctx.resume();
  const saida = ctx.createGain();
  saida.gain.value = volume;
  saida.connect(ctx.destination);
  const t0 = ctx.currentTime + 0.01;
  for (const { hz, em } of NOTAS) {
    // a oitava acima, bem fraca, dá o brilho de sininho
    for (const [multiplo, forca] of [[1, 1], [2, 0.18]]) {
      const osc = ctx.createOscillator();
      const env = ctx.createGain();
      const t = t0 + em;
      osc.type = 'sine';
      osc.frequency.value = hz * multiplo;
      env.gain.setValueAtTime(0.0001, t);
      env.gain.exponentialRampToValueAtTime(forca, t + 0.012);
      env.gain.exponentialRampToValueAtTime(0.0001, t + 0.32);
      osc.connect(env);
      env.connect(saida);
      osc.start(t);
      osc.stop(t + 0.34);
    }
  }
}
