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

// palavras comuns que terminam como um nome, mas não são pedaço dele
const COMUNS = new Set(['minha', 'tinha', 'vinha', 'galinha', 'cozinha', 'sozinha', 'vizinha', 'pouquinha']);
/** "Bruninha modo rosa" que o navegador escreveu "linha moto rosa": a primeira palavra é o fim do
 * nome. Devolve o pedido sem ela, para conferir no som; null se não parece. */
export const semRestoDoNome = (dito: string, nome: string): string | null => {
  const [primeira = '', ...resto] = dito.trim().split(/\s+/);
  const p = igual(primeira);
  const n = igual(nome).replace(/ /g, '');
  if (n.length < 6 || p.length < 4 || p.length > n.length || COMUNS.has(p)) return null;
  return n.endsWith(p.slice(-4)) && resto.length > 0 && resto.length <= 6 ? resto.join(' ') : null;
};

const FALTA_O_QUE = /^(?:por favor,?\s+)?(?:(?:des)?lig(?:a|ar|ue)|acend(?:e|er|a)|apag(?:a|ar|ue)|abr(?:e|ir|a)|fech(?:a|ar|e)|coloc(?:a|ar)|coloque|bot(?:a|ar|e)|p[oõ]e|mud(?:a|ar|e)|troc(?:a|ar)|troque|deix(?:a|ar|e)|ajust(?:a|ar|e))$/iu;
const FICOU_NO_MEIO = /\s(?:o|a|os|as|do|da|dos|das|de|no|na|em|para|pra|e)$/iu;
/** Quanto esperar o resto de uma ordem que parou no meio. */
export const RESTO_MS = 5000;
/** "ligar", "desliga o", "acende a luz do": a pessoa parou para pensar, ainda falta dizer o quê. */
export const ordemPelaMetade = (ped: string | null): boolean => {
  const s = (ped ?? '').trim().replace(/[\s.,…]+$/, '');
  return FALTA_O_QUE.test(s) || (pareceOrdem(s) && FICOU_NO_MEIO.test(s));
};

const igual = (s: string) => s.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();

/** O que já foi pedido com o nome ("cheguei", "tô saindo"): dito de novo sem ele, vale conferir no som. */
export class JaPedidas {
  private frases = new Set<string>();

  lembra(pedido: string) {
    const f = igual(pedido);
    if (f.split(' ').length < 2) return; // "oi" e "sim" aparecem em qualquer conversa
    this.frases.delete(f);
    this.frases.add(f);
    if (this.frases.size > 300) this.frases.delete(this.frases.values().next().value!);
  }

  tem = (dito: string): boolean => this.frases.has(igual(dito));
}
