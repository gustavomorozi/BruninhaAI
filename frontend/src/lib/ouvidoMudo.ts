/**
 * O microfone aberto às vezes passa a entregar silêncio absoluto: a tela segue ouvindo pelo
 * navegador, mas sem o som não dá para conferir o nome quando ele o escreve errado.
 * Sala quieta tem sempre algum ruído; zero de verdade é microfone mudo.
 */
const MUDO_MS = 8000;
const PRIMEIRA_MS = 15000; // entre uma reabertura e a seguinte; dobra enquanto não resolver
const MAIOR_MS = 10 * 60000; // microfone desligado na tecla também é mudo: não insiste à toa
/** Menor que isto é zero (3 passos de um som de 16 bits). */
export const PICO_MUDO = 1e-4;

export class OuvidoMudo {
  private desde = 0;
  private proxima = 0;
  private espera = PRIMEIRA_MS;

  /** Pico do som no último segundo. Devolve true quando é hora de reabrir o microfone. */
  mede(agora: number, pico: number): boolean {
    if (pico >= PICO_MUDO) {
      this.desde = 0;
      this.proxima = 0;
      this.espera = PRIMEIRA_MS;
      return false;
    }
    this.desde ||= agora;
    if (agora - this.desde < MUDO_MS || agora < this.proxima) return false;
    this.proxima = agora + this.espera;
    this.espera = Math.min(this.espera * 2, MAIOR_MS);
    return true;
  }

  /** Não está ouvindo: o tempo parado não conta como mudo. */
  pausa() {
    this.desde = 0;
  }
}

/** Maior valor nas últimas `n` amostras de um buffer circular. */
export function picoRecente(buf: Float32Array, pos: number, n: number): number {
  let pico = 0;
  for (let i = Math.max(0, pos - Math.min(n, buf.length)); i < pos; i++) pico = Math.max(pico, Math.abs(buf[i % buf.length]));
  return pico;
}
