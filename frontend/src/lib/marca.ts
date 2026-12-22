// Marca do produto: os textos visíveis e a palavra de ativação saem daqui.
export const NOME = 'Bruninha';
export const PRODUTO = 'BruninhaAI';

// Como o reconhecimento em pt-BR costuma ouvir "Bruninha", mais as variantes antigas de "Ultron".
// Sem acentos: o texto é comparado já sem eles. "bruna" e "bruno" ficam de fora.
export const NOMES =
  'bruninhas?|bruninho|broninha|bruninia|brunilha|bruni[\\s-]+nha|bru[\\s-]+ninha|' +
  'ultrons?|ultran|ultram|ultrum|ultr[aã]o|oltron|hultron|altron|alltron|all tron|ul tron|ultra on|outro on';

/** Limites de palavra Unicode (o \b do JavaScript só entende ASCII). */
export const WAKE = new RegExp(`(?<![\\p{L}\\p{M}\\p{N}_])(?:${NOMES})(?![\\p{L}\\p{M}\\p{N}_])`, 'iu');

/** Tira os acentos letra por letra, para as posições continuarem iguais às do original. */
const semAcento = (s: string) => Array.from(s, (c) => Array.from(c.normalize('NFD'))[0]).join('');

/** A frase chama o assistente? */
export const chamou = (frase: string) => WAKE.test(semAcento(frase.normalize('NFC')));

/**
 * O pedido dentro da frase: o que vem depois da palavra; sem nada depois, o que veio antes;
 * só a palavra, "Oi". null = não chamou.
 */
export function pedido(frase: string): string | null {
  const texto = frase.normalize('NFC');
  const m = WAKE.exec(semAcento(texto));
  if (!m) return null;
  const temPalavra = /[\p{L}\p{N}]/u;
  let depois = texto.slice(m.index + m[0].length).replace(/^[\s,.!?;:…-]+/, '');
  // "Bruninha, Bruninha, acende a luz"
  for (let r = WAKE.exec(semAcento(depois)); r && r.index === 0; r = WAKE.exec(semAcento(depois)))
    depois = depois.slice(r[0].length).replace(/^[\s,.!?;:…-]+/, '');
  if (temPalavra.test(depois)) return depois.trim();
  const antes = texto.slice(0, m.index).replace(/[\s,;:-]+$/, '').trim();
  return temPalavra.test(antes) ? antes : 'Oi';
}
