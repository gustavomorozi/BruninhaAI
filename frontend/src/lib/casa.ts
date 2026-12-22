// Home Assistant dentro da tela: onde está a ponte local e os pedidos de voz que trocam a tela.
import { regexAtivacao } from './marca';

/** Endereço da ponte, ou null sem Home Assistant (ou sem ponte): aí os botões não aparecem. */
export async function lerPonte(
  hostname: string,
  buscar: () => Promise<Response> = () => fetch('/ha-ponte'),
): Promise<string | null> {
  try {
    const { porta } = (await (await buscar()).json()) as { porta?: unknown };
    return Number.isInteger(porta) && (porta as number) > 0 ? `http://${hostname}:${porta}/` : null;
  } catch {
    return null;
  }
}

const HA = '(?:home ?assistant|ha|painel da casa|tela da casa)';
const ABRIR = new RegExp(`^(?:abr[aei]r?|mostr[ae]r?|vai para|va para|ir para)(?: o| a)? ${HA}$`);
const VOLTAR = new RegExp(
  `^(?:(?:volt[ae]r?|vai|va|ir)(?: para| pra| pro)?(?: a| o)? (?:ia|assistente|voz|voce|tela principal)|(?:fech[ae]r?|sai[ar]? d[oe])(?: o| a)? ${HA})$`,
);

/** "abre o Home Assistant" / "volta para a IA": só o pedido inteiro, nada além disso. */
export function pedidoDeTela(frase: string): 'casa' | 'ia' | null {
  const limpa = frase
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(new RegExp(regexAtivacao().source, 'giu'), ' ')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .replace(/\b(?:por favor|ai|agora)\b/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  return ABRIR.test(limpa) ? 'casa' : VOLTAR.test(limpa) ? 'ia' : null;
}
