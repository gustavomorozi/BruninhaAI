import { plain, WORD } from './echo';

/** A palavra que faz ela parar de falar na hora. Dá para trocar, ou pôr várias separadas por vírgula. */
export const PALAVRA_PARAR = 'stop';
// Como o reconhecimento em português às vezes escreve "stop".
const STOP_ESCRITO = ['stopp', 'stope', 'stops', 'estop', 'estope', 'istop', 'istope'];

const emPalavras = (s: string): string[] => plain(s).match(WORD) ?? [];

function frasesDeParada(escolha: string): string[][] {
  const frases = escolha.split(/[,;\n]/).map(emPalavras).filter((f) => f.length > 0);
  if (!frases.length) frases.push([PALAVRA_PARAR]); // campo vazio: volta ao padrão
  return frases.some((f) => f.length === 1 && f[0] === PALAVRA_PARAR) ? [...frases, ...STOP_ESCRITO.map((p) => [p])] : frases;
}

const temFrase = (texto: string[], frase: string[]): boolean =>
  texto.some((_, i) => frase.every((p, k) => texto[i + k] === p));

/**
 * Ouviu a palavra de parar enquanto ela fala? O microfone também pega a voz dela, e as duas chegam
 * na mesma frase ("a previsão para amanhã stop"): vale a palavra em qualquer lugar.
 * Não vale quando a própria resposta dela tem a palavra (é eco), nem dentro de um pedido novo com o
 * nome ("Bruninha, toca Stop"); `pedidoComNome` é o que sobrou depois do nome, ou null sem ele.
 */
export function ouviuParada(ouvido: string, falando: string, escolha: string, pedidoComNome: string | null = null): boolean {
  const frases = frasesDeParada(escolha);
  if (pedidoComNome !== null) {
    const resto = emPalavras(pedidoComNome).join(' ');
    return frases.some((f) => f.join(' ') === resto);
  }
  const h = emPalavras(ouvido);
  const dela = emPalavras(falando);
  if (frases.some((f) => temFrase(dela, f))) return false;
  return frases.some((f) => temFrase(h, f));
}
