/** Quanto depois de uma fala aceita ainda vale o resto dela, dito sem o nome. */
export const EMENDA_MS = 5000;

const LIGA = /^\W*(?:e|a[ií]|tamb[eé]m|depois|e depois|mais)(?=\W)/i;
const ORDEM =
  /(?:^|[^\p{L}])(?:(?:des)?lig(?:a|ar|ue)|acend(?:e|er|a)|apag(?:a|ar|ue)|abr(?:e|ir|a)|fech(?:a|ar|e)|coloc(?:a|ar)|coloque|bot(?:a|ar|e)|p[oõ]e|mud(?:a|ar|e)|troc(?:a|ar)|troque|deix(?:a|ar|e)|toc(?:a|ar)|toque|paus(?:a|ar|e)|aument(?:a|ar|e)|diminu(?:i|ir|a)|abaix(?:a|ar|e)|ajust(?:a|ar|e))(?![\p{L}])/iu;

/** "... e desliga o ar", dito logo depois de um pedido: é a mesma fala, que a pausa cortou em duas. */
export function ehEmenda(dito: string, comecou: number, ultimaAceita: number): boolean {
  const passou = comecou - ultimaAceita;
  return ultimaAceita > 0 && passou >= 0 && passou <= EMENDA_MS && LIGA.test(dito) && ORDEM.test(dito);
}

/** Começa como uma ordem ("desliga a TV", "por favor, liga o ar"): vale conferir se o nome se perdeu. */
export const pareceOrdem = (dito: string): boolean => ORDEM.test(dito.trim().split(/\s+/).slice(0, 3).join(' '));
