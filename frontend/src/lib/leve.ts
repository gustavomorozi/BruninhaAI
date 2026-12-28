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
