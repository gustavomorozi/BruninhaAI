// Pronúncia: como se escreve x como se fala. Muda só o que vai para a voz; a tela e o histórico
// ficam com a escrita certa. Quem fala pelo servidor é trocado lá (src/ultron/server/pronuncia.py,
// a mesma regra); aqui fica a voz do navegador e o filtro de eco, que precisa conhecer as duas formas.

export type Pronuncia = { escrita: string; fala: string; ativa: boolean };

export const MAX_ESCRITA = 60;
export const MAX_FALA = 120;
export const MAX_ITENS = 200;

let lista: Pronuncia[] = [];
let regra: { re: RegExp; falas: Map<string, string> } | null = null;

function dobra(texto: string): { letras: string; onde: number[] } {
  let letras = '';
  const onde: number[] = [];
  let i = 0;
  for (const c of texto) {
    const d = c.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
    for (let n = 0; n < d.length; n++) onde.push(i);
    letras += d;
    i += c.length;
  }
  onde.push(texto.length);
  return { letras, onde };
}

const LETRA = '[\\p{L}\\p{N}_]';
function padrao(escrita: string): string {
  const meio = escrita.split(/\s+/).map((p) => p.replace(/[\\^$.*+?()[\]{}|/]/g, '\\$&')).join('\\s+');
  const beira = (onde: RegExp, trava: string) => (onde.test(escrita) ? trava : '');
  return beira(/^[\p{L}\p{N}_]/u, `(?<!${LETRA})`) + meio + beira(/[\p{L}\p{N}_]$/u, `(?!${LETRA})`);
}

export function usarPronuncias(nova: Pronuncia[]) {
  lista = nova;
  const falas = new Map(nova.filter((x) => x.ativa && x.escrita.trim() && x.fala.trim()).map((x) => [dobra(x.escrita).letras, x.fala]));
  const ordem = [...falas.keys()].sort((a, b) => b.length - a.length);
  regra = ordem.length ? { re: new RegExp(ordem.map(padrao).join('|'), 'gu'), falas } : null;
}

/** O texto como a voz deve ler. */
export function falada(texto: string): string {
  if (!regra) return texto;
  const { letras, onde } = dobra(texto);
  let pronto = '';
  let fim = 0;
  for (const m of letras.matchAll(regra.re)) {
    pronto += texto.slice(fim, onde[m.index]) + regra.falas.get(m[0].trim().replace(/\s+/g, ' '));
    fim = onde[m.index + m[0].length];
  }
  return pronto + texto.slice(fim);
}

/** Para o filtro de eco: o microfone pode ouvir a escrita certa ou o jeito que ela falou. */
export function comoEco(texto: string): string {
  const f = falada(texto);
  return f === texto ? texto : `${texto} ${f}`;
}

/** Falta preencher algo? Linha pela metade não vai para o servidor. */
export const completa = (x: Pronuncia) => !!x.escrita.trim() && /[\p{L}\p{N}]/u.test(x.fala);

type Buscar = (caminho: string, opcoes?: RequestInit) => Promise<Response>;
const ROTA = '/v1/ultron/pronuncia';

async function pedir(buscar: Buscar, opcoes?: RequestInit): Promise<Pronuncia[]> {
  const r = await buscar(ROTA, opcoes).catch(() => {
    throw new Error('A assistente não respondeu. Ela está aberta?');
  });
  const d = await r.json().catch(() => null);
  if (!r.ok || !Array.isArray(d?.lista)) throw new Error(typeof d?.detail === 'string' ? d.detail : `O servidor não aceitou (erro ${r.status}).`);
  usarPronuncias(d.lista as Pronuncia[]);
  return lista;
}

export const lerPronuncias = (buscar: Buscar) => pedir(buscar);
export const salvarPronuncias = (buscar: Buscar, nova: Pronuncia[]) =>
  pedir(buscar, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ lista: nova }) });
