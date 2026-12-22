/**
 * O reconhecimento do navegador às vezes trava calado: o microfone segue aberto, mas não chega
 * texto, erro nem fim de sessão. Este vigia decide quando abrir uma sessão nova.
 */
const SOM_MS = 8000; // tanto som sem uma palavra: travou
const IDADE_MS = 4 * 60000; // sessão velha é trocada antes de travar
const CALMA_MS = 5000; // só troca a velha com a sala quieta
const MAX_SOM_MS = 120000;

export class VigiaEscuta {
  private inicio = 0;
  private ultimo = 0;
  private ultimoSom = 0;
  private som = 0;
  private limite = SOM_MS;
  private piso = 0;

  /** Abriu uma sessão nova. */
  abriu(agora: number) {
    this.inicio = this.ultimo = agora;
    this.som = 0;
  }

  /** Chegou texto: está viva. */
  ouviu(agora: number) {
    this.ultimoSom = agora;
    this.som = 0;
    this.limite = SOM_MS;
  }

  /** Volume (RMS) desde a última medida. Devolve o motivo para reabrir, ou null. */
  mede(agora: number, rms: number): 'travou' | 'velha' | null {
    const passou = Math.min(agora - this.ultimo, 5000);
    this.ultimo = agora;
    if (!this.inicio || passou <= 0) return null;
    // o ruído da sala: desce logo, sobe devagar
    this.piso = !this.piso || rms < this.piso ? rms : this.piso + (rms - this.piso) * 0.02;
    if (rms > Math.max(0.008, this.piso * 3)) {
      this.som += passou;
      this.ultimoSom = agora;
    }
    if (this.som >= this.limite) {
      // música também é som sem palavras: espera cada vez mais, para não reabrir à toa
      this.limite = Math.min(this.limite * 2, MAX_SOM_MS);
      return 'travou';
    }
    return agora - this.inicio >= IDADE_MS && agora - this.ultimoSom >= CALMA_MS ? 'velha' : null;
  }
}

/** Volume (RMS) das últimas `n` amostras de um buffer circular. */
export function volumeRecente(buf: Float32Array, pos: number, n: number): number {
  const total = Math.min(n, pos, buf.length);
  let soma = 0;
  for (let i = pos - total; i < pos; i++) soma += buf[i % buf.length] ** 2;
  return total ? Math.sqrt(soma / total) : 0;
}

/** Escuta que abre e cai na hora, várias vezes: espera cada vez mais, para não girar sem parar. */
export class Recuo {
  private curtas = 0;

  /** Acabou uma sessão. Devolve quanto esperar (ms) para abrir a próxima. */
  fim(durou: number, ouviu: boolean): number {
    this.curtas = ouviu || durou >= 2000 ? 0 : this.curtas + 1;
    return this.curtas < 3 ? 0 : Math.min(250 * 2 ** (this.curtas - 3), 8000);
  }
}
