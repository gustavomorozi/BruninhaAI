// Modo leve para PC fraco: o CSS de index.css reage a <html data-leve="1">.
const CHAVE = 'assistente.leve';

/** A escolha salva ('1' | '0') vale; sem escolha, liga em máquinas de até 4 núcleos. */
export function decidirLeve(salvo: string | null, nucleos: number): boolean {
  return salvo === '1' || (salvo === null && nucleos <= 4);
}

export function modoLeve(): boolean {
  let salvo: string | null = null;
  try {
    salvo = localStorage.getItem(CHAVE);
  } catch {
    /* sem armazenamento: decide pela máquina */
  }
  return decidirLeve(salvo, navigator.hardwareConcurrency);
}

export function aplicarLeve(): void {
  if (modoLeve()) document.documentElement.dataset.leve = '1';
  else delete document.documentElement.dataset.leve;
}

export function definirLeve(ligado: boolean): void {
  try {
    localStorage.setItem(CHAVE, ligado ? '1' : '0');
  } catch {
    /* vale só até fechar */
  }
  if (ligado) document.documentElement.dataset.leve = '1';
  else delete document.documentElement.dataset.leve;
}

/** Sem ninguém falar por este tempo, o desenho vai devagar e as animações param. */
export const PARADA_APOS_MS = 20_000;
export const QUADRO_PARADO_MS = 80; // ~12 quadros por segundo

export const estaParada = (fase: string, semVozMs: number, girarSempre = false): boolean =>
  !girarSempre && (fase === 'idle' || fase === 'listening') && semVozMs >= PARADA_APOS_MS;

/** Esperando o nome, som no microfone é música, TV ou conversa dos outros: não conta. Contando,
 *  a tela nunca repousava num cômodo com barulho e mantinha o PC fraco quente. */
export const contaComoConversa = (fase: string, pedeNome: boolean, chamada: boolean): boolean =>
  fase === 'thinking' || fase === 'speaking' || !pedeNome || chamada;

/** Nitidez do palco: começa alta e desce um degrau quando os quadros atrasam, em qualquer PC.
 *  Falando e esperando têm degraus separados: uma conversa pesada não deixa a espera borrada.
 *  Parada, a figura é desenhada uma vez só: aí vai na resolução cheia da tela. */
export class Nitidez {
  private viva = { i: 0, soma: 0, n: 0, lento: 0, antes: 0, fixo: false, calmo: 0, tenta: 12, degraus: [1.5, 1.25, 1], limite: 54 };
  private calma = { i: 0, soma: 0, n: 0, lento: 0, antes: 0, fixo: false, calmo: 0, tenta: 12, degraus: [2, 1.5, 1.25, 1], limite: 110 };
  private antes: unknown = null;
  constructor(leve: boolean) { if (!leve) { this.viva.degraus = [2, 1.5, 1.25, 1]; this.calma.limite = this.viva.limite = 40; } }
  escala(dpr: number, parada: boolean, calma: boolean, ms: number): number {
    if (parada) { this.antes = null; return Math.min(dpr, 2); }
    const r = calma ? this.calma : this.viva;
    if (r !== this.antes) { this.antes = r; r.n = r.soma = 0; } // a troca de ritmo não conta
    // uma travada isolada não é lentidão; os primeiros quadros de cada degrau também não contam
    if (ms > 0 && ms < 400 && ++r.n > 6) r.soma += ms;
    if (r.n >= 30) { // blocos de 24 quadros
      const media = r.soma / (r.n - 6); r.n = r.soma = 0;
      if (r.fixo) { /* já se sabe que baixar não adianta */ }
      // baixou e não ficou mais rápido: o atraso vem de outro lugar, então volta a ficar nítida
      else if (r.antes && media > r.antes * 0.88) { r.i--; r.fixo = true; }
      // dois blocos seguidos lentos: só então baixa
      else if (media <= r.limite || r.i === r.degraus.length - 1) {
        r.antes = r.lento = 0;
        // folgado há um tempo: o aperto passou, tenta a mais nítida de novo (cada vez mais raro)
        if (r.i && media <= r.limite && ++r.calmo >= r.tenta) { r.i--; r.calmo = 0; r.tenta = Math.min(r.tenta * 2, 400); }
      }
      else if (!r.lento) { r.lento = 1; r.antes = 0; }
      else { r.antes = media; r.lento = 0; r.calmo = 0; r.i++; }
    }
    return Math.max(Math.min(1, dpr), Math.min(dpr, r.degraus[r.i]));
  }
}
