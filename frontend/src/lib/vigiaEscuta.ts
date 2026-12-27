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

const FALA_MIN_MS = 350; // menos que isso é estalo, não fala
const FIM_MS = 1300; // silêncio que encerra a fala
const FALA_MAX_MS = 15000;

/**
 * Ela está esperando a resposta, há voz no microfone e o navegador não devolve uma palavra:
 * acha o trecho falado, para o modelo local transcrever no lugar dele.
 */
export class Socorro {
  private de = 0;
  private alto = 0;
  private ultimoAlto = 0;
  private antes = 0;
  private piso = 0;

  /** Volume medido agora. `ouviuEm`: quando o navegador deu o último texto. Devolve o começo da fala perdida. */
  mede(agora: number, rms: number, esperando: boolean, ouviuEm: number): number | null {
    const passou = this.antes ? Math.min(agora - this.antes, 1000) : 0;
    this.antes = agora;
    this.piso = !this.piso || rms < this.piso ? rms : this.piso + (rms - this.piso) * 0.005;
    if (!esperando && !this.de) return null;
    if (rms > Math.max(0.008, this.piso * 3)) {
      if (!this.de) {
        this.de = agora;
        this.alto = 0;
      }
      this.alto += passou;
      this.ultimoAlto = agora;
    }
    if (!this.de || (agora - this.ultimoAlto < FIM_MS && agora - this.de < FALA_MAX_MS)) return null;
    const { de, alto } = this;
    this.de = 0;
    return alto >= FALA_MIN_MS && ouviuEm < de ? de : null;
  }

  /** Ela voltou a falar ou a pensar: o que vinha não conta. */
  limpa() {
    this.de = 0;
  }
}

/**
 * Fora da espera, o modelo local só vale com o nome e mais alguma coisa: ele conhece o nome de antemão
 * e, no barulho, às vezes escreve só ele. `ped`: o pedido dentro da frase ("Oi": só o nome; null: sem nome).
 */
export const nomeSolto = (ped: string | null): boolean => !ped || ped === 'Oi';

/** O que o modelo local inventa quando só há ruído. */
export const inventado = (s: string) => !/[\p{L}\p{N}]/u.test(s) || /legendas? (?:pela|por)|inscreva-se|obrigad[oa] por assistir|amara\.org/i.test(s);

/** PCM 16 bits mono em um arquivo WAV. */
export function wav(pcm: Int16Array, rate: number): Blob {
  const cab = new DataView(new ArrayBuffer(44));
  const texto = (em: number, s: string) => [...s].forEach((c, i) => cab.setUint8(em + i, c.charCodeAt(0)));
  texto(0, 'RIFF');
  cab.setUint32(4, 36 + pcm.length * 2, true);
  texto(8, 'WAVEfmt ');
  cab.setUint32(16, 16, true);
  cab.setUint16(20, 1, true);
  cab.setUint16(22, 1, true);
  cab.setUint32(24, rate, true);
  cab.setUint32(28, rate * 2, true);
  cab.setUint16(32, 2, true);
  cab.setUint16(34, 16, true);
  texto(36, 'data');
  cab.setUint32(40, pcm.length * 2, true);
  return new Blob([cab.buffer, new Int16Array(pcm).buffer], { type: 'audio/wav' });
}

/**
 * Fora da espera o modelo local só trabalha quando a fala parece perdida, uma por vez, e descansa
 * cada vez mais enquanto o que ele ouve não for com ela (TV, conversa, barulho).
 */
export class Freio {
  private seguidas = 0;
  private ate = 0;
  ocupado = false;

  livre = (agora: number) => !this.ocupado && agora >= this.ate;

  acabou(agora: number, eraComEla: boolean) {
    this.ocupado = false;
    this.seguidas = eraComEla ? 0 : this.seguidas + 1;
    this.ate = this.seguidas < 3 ? 0 : agora + Math.min(5000 * 2 ** (this.seguidas - 3), 60000);
  }
}

const plano = (s: string) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();

/** Ainda há voz no microfone? Compara o último instante com o ponto mais alto dos últimos segundos. */
export function aindaFala(buf: Float32Array, pos: number, rate: number): boolean {
  const j = Math.floor(rate / 10);
  const vol = (n: number) => volumeRecente(buf, pos - n * j, j); // n décimos de segundo atrás
  let pico = 0;
  for (let n = 0; n < 40 && pos - n * j > j; n++) pico = Math.max(pico, vol(n));
  let agora = 0;
  for (let n = 0; n < 5; n++) agora = Math.max(agora, vol(n));
  return agora > Math.max(0.008, pico * 0.3);
}

/**
 * Quando a frase acabou. O navegador reenvia o mesmo texto depois que a pessoa para: isso não
 * recomeça a pausa. E o texto final que chega depois da decisão não vira um segundo pedido.
 */
export class FimDaFala {
  static readonly TETO_MS = 1500; // TV ligada nunca se cala: não espera o silêncio para sempre
  private texto = '';
  private prazo = 0;
  private idos = new Map<number, string>(); // resultados já decididos, e o que diziam
  private abertos = new Map<number, string>();

  /** O que há de novo no resultado `i` do navegador. */
  novo(i: number, t: string, final: boolean): string {
    if (final) this.abertos.delete(i);
    else this.abertos.set(i, t);
    const antes = this.idos.get(i);
    if (antes === undefined) return t;
    if (final) this.idos.delete(i);
    // só corta se é mesmo a frase já decidida: um chiado de uma palavra vira "Bruninha, cheguei" e o nome não pode sumir
    const agora = plano(t).split(' ');
    const velhas = antes.split(' ');
    if (velhas.filter((p) => agora.includes(p)).length < velhas.length / 2) {
      this.idos.delete(i);
      if (!final) this.abertos.set(i, t);
      return t;
    }
    // conta palavras já normalizadas: "ar-condicionado" pode voltar como "ar condicionado"
    let faltam = antes.split(' ').length;
    const resto = t
      .trim()
      .split(/\s+/)
      .filter((p) => (faltam > 0 ? ((faltam -= plano(p) ? plano(p).split(' ').length : 0), false) : true))
      .join(' ');
    return antes.endsWith(plano(resto)) ? '' : resto;
  }

  /** Texto ouvido agora. Devolve em quanto tempo (ms) decidir. */
  ouviu(texto: string, agora: number, pausa: number): number {
    const t = plano(texto);
    if (t !== this.texto || !this.prazo) this.prazo = agora + pausa;
    this.texto = t;
    return Math.max(0, this.prazo - agora);
  }

  /** Venceu a pausa: espera mais um pouco se ainda há voz e o texto está atrasado. 0: pode decidir. */
  segura(agora: number, falando: boolean): number {
    return falando && agora < this.prazo + FimDaFala.TETO_MS ? 250 : 0;
  }

  /** Decidiu: o que ainda ia mudar já foi usado. */
  decidiu() {
    for (const [i, t] of this.abertos) this.idos.set(i, plano(t));
    this.abertos.clear();
    this.texto = '';
    this.prazo = 0;
  }
}

const RESERVA_KEY = 'bruninha.ouvidoReserva';

/**
 * O reconhecimento do navegador caiu por falta de internet e o servidor de voz assumiu. Guarda que
 * foi queda, não escolha da pessoa, e quando tentar voltar: 1 min, depois 2, 4... até 15.
 */
export class Reserva {
  private tentativas = 0;
  private proxima = 0;

  get ativa(): boolean {
    try {
      return localStorage.getItem(RESERVA_KEY) === '1';
    } catch {
      return this.proxima > 0;
    }
  }

  entrou(agora: number) {
    this.proxima = agora + Math.min(60000 * 2 ** this.tentativas++, 900000);
    try {
      localStorage.setItem(RESERVA_KEY, '1');
    } catch {
      /* private mode: vale até recarregar */
    }
  }

  podeTentar(agora: number): boolean {
    return this.ativa && agora >= this.proxima;
  }

  /** O navegador voltou a ouvir, ou a pessoa escolheu quem ouve. */
  voltou() {
    if (!this.tentativas && !this.ativa) return;
    this.tentativas = this.proxima = 0;
    try {
      localStorage.removeItem(RESERVA_KEY);
    } catch {
      /* private mode */
    }
  }
}
