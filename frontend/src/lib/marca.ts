// Marca do produto: os textos visíveis e a palavra de ativação saem daqui.
// A fonte é GET /v1/assistant/brand; até ela responder (ou se falhar) vale o padrão.
import { useSyncExternalStore } from 'react';

export type Marca = { product_name: string; name: string; wake_aliases: string[] };

export const MARCA_PADRAO: Marca = {
  product_name: 'BruninhaAI',
  name: 'Bruninha',
  wake_aliases: [],
};

const CACHE = 'bruninha.marca';

/** Aceita a resposta da rota (ou o cache) campo a campo; o que faltar vem do padrão. */
export function lerMarca(dados: unknown): Marca {
  const d = (dados ?? {}) as Partial<Marca>;
  const texto = (v: unknown, padrao: string) => (typeof v === 'string' && v.trim() ? v.trim() : padrao);
  return {
    product_name: texto(d.product_name, MARCA_PADRAO.product_name),
    name: texto(d.name, MARCA_PADRAO.name),
    wake_aliases: Array.isArray(d.wake_aliases)
      ? d.wake_aliases.filter((a): a is string => typeof a === 'string' && !!a.trim())
      : [],
  };
}

function doCache(): Marca {
  try {
    return lerMarca(JSON.parse(localStorage.getItem(CACHE) || 'null'));
  } catch {
    return MARCA_PADRAO;
  }
}

let atual = doCache();
let carga: Promise<Marca> | null = null;
const ouvintes = new Set<() => void>();

export const getMarca = (): Marca => atual;

function assinar(avisar: () => void) {
  ouvintes.add(avisar);
  return () => void ouvintes.delete(avisar);
}

/** A marca atual; o componente redesenha quando a rota responde. */
export const useMarca = (): Marca => useSyncExternalStore(assinar, getMarca, getMarca);

let versao = 0;

function trocar(nova: Marca) {
  versao++;
  atual = nova;
  try {
    localStorage.setItem(CACHE, JSON.stringify(atual));
  } catch {
    /* sem cache */
  }
  ouvintes.forEach((avisar) => avisar());
}

/** Aplica o que o servidor acabou de gravar por outro caminho (a central de configurações). */
export const aplicarMarca = (parte: Partial<Marca>) => trocar({ ...atual, ...parte });

/** Avisa quem está fora do React (título da aba). */
export const aoMudarMarca = assinar;

/** O nome arrumado, se tiver de 2 a 24 letras, dígitos ou espaços (a mesma regra do servidor). */
export function validarNome(texto: string): string | null {
  const nome = texto.normalize('NFC').trim().replace(/\s+/g, ' ');
  return /^[\p{L}\p{Nd} ]{2,24}$/u.test(nome) ? nome : null;
}

/** Salva o nome no servidor e aplica na hora. O nome do produto acompanha se ainda era "<nome>AI". */
export async function salvarMarca(nome: string, enviar: (corpo: string) => Promise<Response>): Promise<Marca> {
  const juntar = (n: string) => `${n.replace(/\s+/g, '')}AI`;
  const produto = atual.product_name === juntar(atual.name) ? validarNome(juntar(nome)) : null;
  const corpo = { name: nome, ...(produto ? { product_name: produto } : {}) };
  const r = await enviar(JSON.stringify(corpo));
  const resposta = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(typeof resposta.detail === 'string' ? resposta.detail : `erro ${r.status}`);
  trocar(lerMarca({ product_name: atual.product_name, ...corpo, wake_aliases: [], ...resposta }));
  return atual;
}

/** Última passagem de tudo o que é mostrado como fala ou vira áudio: nomes antigos saem com o
 * nome escolhido. A frase que conta a origem do projeto fica como está. */
export function falarNome(texto: string, nome: string = getMarca().name): string {
  if (/basead|deriva|origem|v[eio]m do|veio do|based on|built on|cr[eé]dito|apache/i.test(texto)) return texto;
  return texto.replace(/(?<![\p{L}\p{N}_./-])(?:open[\s-]?)?(?:ultron|jarvis)(?![\p{L}\p{N}_/-])/giu, () => nome);
}

/** Busca a marca uma única vez. `buscar` vem de quem sabe o endereço do servidor. */
export function carregarMarca(buscar: () => Promise<Response> = () => fetch('/v1/assistant/brand')): Promise<Marca> {
  carga ??= (async () => {
    try {
      const antes = versao;
      const r = await buscar();
      if (!r.ok) return atual;
      const nova = lerMarca(await r.json());
      if (versao === antes) trocar(nova); // um nome salvo enquanto isso vale mais
    } catch {
      /* fica o cache ou o padrão */
    }
    return atual;
  })();
  return carga;
}

/** Tira os acentos letra por letra, para as posições continuarem iguais às do original. */
export const semAcento = (s: string) => Array.from(s, (c) => Array.from(c.normalize('NFD'))[0]).join('');

const escapar = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const simplificar = (s: string) => semAcento(s.normalize('NFC')).toLowerCase().trim().replace(/\s+/g, ' ');

/** Erros comuns de transcrição, um por vez (os mesmos de chamado.py). Nunca mexe na última vogal. */
function umaTroca(p: string): string[] {
  const saida: string[] = [];
  for (const [de, para] of [['nh', 'ni n nj lh h'], ['lh', 'li l']])
    if (p.includes(de)) for (const novo of para.split(' ')) saida.push(p.split(de).join(novo));
  if (p.includes('nh')) saida.push(p.replace(/n(?=[aeiou])/, 'nh'));
  for (const [a, b] of ['bp', 'dt', 'cg', 'fv']) if (p[0] === a || p[0] === b) saida.push((p[0] === a ? b : a) + p.slice(1));
  saida.push(p.replace(/([bcdfgptv])r([aeiou])/, '$1$2r'));
  const v = /[eiou]/.exec(p.slice(0, Math.max(2, Math.floor(p.length / 2))));
  if (v) saida.push(p.slice(0, v.index) + { u: 'o', o: 'u', e: 'i', i: 'e' }[v[0] as 'e'] + p.slice(v.index + 1));
  if (p[0] === 'h') saida.push(p.slice(1));
  saida.push(`${p}s`);
  return saida;
}

/** Como o reconhecimento costuma escrever o nome. Nome curto ("Lia") só ganha outra grafia. */
export function variantes(nome: string): string[] {
  const p = simplificar(nome);
  if (!p) return [];
  const saida = [p];
  for (const [de, para] of [['y', 'i'], ['ph', 'f'], ['th', 't'], ['w', 'v'], ['k', 'c']]) saida.push(p.split(de).join(para));
  if (p.split(' ').join('').length >= 6) saida.push(...umaTroca(p));
  else if (p.slice(0, -1).includes('i')) saida.push(p.split('i').join('y'));
  return [...new Set(saida)];
}

/** Letra repetida e nome composto junto também valem. */
const solta = (v: string) =>
  v.split(' ').map((w) => w.replace(/(.)\1*/g, (_, c: string) => `${escapar(c)}+`)).join('[\\s\\-]*');

/** Alternativas (fonte de regex, sem grupo em volta) que valem como chamar o assistente. */
export function nomesDeAtivacao(marca: Marca = getMarca()): string {
  const todas = [...new Set([marca.name, ...marca.wake_aliases].flatMap(variantes))];
  todas.sort((a, b) => b.length - a.length || (a < b ? -1 : 1));
  return todas.map(solta).join('|') || '(?!)';
}

let regexDe: { marca: Marca; re: RegExp } | null = null;

/** A palavra de ativação, com limites de palavra Unicode (o \b do JavaScript só entende ASCII). */
export function regexAtivacao(marca: Marca = getMarca()): RegExp {
  if (regexDe?.marca !== marca)
    regexDe = {
      marca,
      re: new RegExp(`(?<![\\p{L}\\p{M}\\p{N}_])(?:${nomesDeAtivacao(marca)})(?![\\p{L}\\p{M}\\p{N}_])`, 'iu'),
    };
  return regexDe.re;
}

// Ela é como uma pessoa na sala: ouve sempre, mas só responde quando se dirigem a ela. O nome
// como chamado (no começo, no fim ou sozinho) vale; o nome citado numa conversa não vale.
// ponytail: regras sobre o texto, sem modelo; as listas crescem conforme aparecerem erros.

/** Como começa um pedido ou uma pergunta (texto já sem acento e em minúsculas). */
// As mesmas regras de src/ultron/chamado.py; a tabela de casos é uma só para os dois.

/** Antes do nome, só chamam a atenção: "ei Bruninha". */
const CHAMA = '(?:ei|oi|ola|opa|alo|hey|hi|he|ok|okay|o|oh|ah|psiu|e ai|entao|escuta|olha|por favor)';
const SO_CHAMA = new RegExp(`^(?:\\W*(?:${CHAMA}\\b\\W*)*)$`);
const CUMPRIMENTO = /^(?:\W*(?:(?:oi|ola|opa)\W+)?(?:bom dia|boa tarde|boa noite)\W*)$/;
const ARTIGO = /(?:^|\W)(?:a|as|os|uma?)\s*$/;
/** Palavra logo antes que faz do nome uma citação. */
const CITA =
  /(?<!\w)(?:as?|os?|uma?|d[aeo]s?|n[ao]s?|em|com|sem|pr[ao]|para|pel[ao]|por|sobre|que|se|e|eh|era|foi|ou|nem|sou|minha|meu|nossa|sua|tua|essa|esta|aquela|tal|tia|dona|nome|chama|chamo|chamad[ao]|chamei|falei|falou|falar|disse|dizer|digo|gritei|escrevi|gosto|igual|como|ela|ele|entre|ate|so|vi|ouvi)\s*$/;
const ORDEM =
  /^\W*(?:(?:por favor|agora|entao|me|ja|voce|vc|pode|podes|poderia|consegue|da pra|da para|sera que)\b\W*)*(?:(?:des)?lig(?:a|ue|ar)|acend(?:e|a|er)|apag(?:a|ue|ar)|abr(?:e|a|ir)|fech(?:a|e|ar)|aument(?:a|e|ar)|abaix(?:a|e|ar)|baix(?:a|e|ar)|diminu(?:i|a|ir)|coloc(?:a|ar)|coloque|poe|ponha|por|bot(?:a|e|ar)|toc(?:a|ar)|toque|paus(?:a|e|ar)|par(?:a|e|ar)|continu(?:a|e|ar)|volt(?:a|e|ar)|mand(?:a|e|ar)|envi(?:a|e|ar)|mostr(?:a|e|ar)|diz(?:er)?|diga|fal(?:a|e|ar)|cont(?:a|e|ar)|expli(?:ca|que|car)|lembr(?:a|e|ar)|marc(?:a|ar)|marque|anot(?:a|e|ar)|cri(?:a|e|ar)|faz(?:er)?|faca|busc(?:a|ar)|busque|procur(?:a|e|ar)|pesquis(?:a|e|ar)|calcul(?:a|e|ar)|traduz(?:a|ir)?|le|leia|ler|(?:des)?ativ(?:a|e|ar)|avis(?:a|e|ar)|acord(?:a|e|ar)|cancel(?:a|e|ar)|repet(?:e|ir)|repita|escrev(?:e|a|er)|respond(?:e|a|er)|troc(?:a|ar)|troque|mud(?:a|e|ar)|deix(?:a|e|ar)|tir(?:a|e|ar)|agend(?:a|e|ar)|cham(?:a|e|ar)|ajud(?:a|e|ar)|esper(?:a|e|ar)|chega|silencio|quiet[ao]|tranc(?:a|ar)|tranque|reinici(?:a|e|ar)|minimiz(?:a|e|ar)|maximiz(?:a|e|ar)|quero|queria|preciso|vamos|obrigad[ao]|valeu|tchau|bom dia|boa tarde|boa noite|proxim[ao]|tudo bem)\b/;
const PERGUNTA =
  /^\W*(?:e\s+)?(?:que (?:horas?|dia)|qual|quais|quant[ao]s?|quem|onde|cade|por ?que|o que|oque|como (?:e|esta|ta|vai|faz|faco|eu|se|foi|ficou)|quando (?:e|vai|foi|eu)|vai (?:chover|fazer|ter|esfriar|esquentar)|e (?:verdade|possivel)|tem como|sera que|voce)\b/;
/** Perguntas que começam como quem fala dela e chegam sem vírgula nem "?". Na dúvida, fica quieta. */
const SEM_PONTO =
  /^\s*(?:(?:e|eh) (?:feriado|verdade|possivel)|(?:esta|ta) (?:chovendo|frio|quente|calor)|tem (?:como|alguem|algo|algum(?:a|as|ns)?|e-?mails?|mensage(?:m|ns)|compromissos?|reuni(?:ao|oes)|lembretes?|recados?|avisos?|notificac(?:ao|oes)))\b/;
/** "Bruninha me escuta", sozinho, é um pedido; com mais palavras, é alguém falando dela. */
const ME_ESCUTA = /^\W*(?:me (?:escuta|escute|ouve|ouca)|fica (?:me )?(?:ouvindo|escutando)|presta atencao(?: em mim)?)(?: (?:aqui|ai|so|um pouco))*\W*$/;
/** Logo depois do nome e sem vírgula: alguém falando dela. */
const FALA_DELA =
  /^\s*(?:nao\s+|ja\s+|tambem\s+|so\s+|nunca\s+|sempre\s+|ainda\s+|me\s+|se\s+|te\s+)*(?:e|eh|foi|era|esta|ta|tava|estava|tem|tinha|vai|vem|ia|fica|fez|disse|quer|queria|sabe|pode|veio|mora|gosta|parece|nao|que|do|da|dos|das|dela|dele|com|entende|funciona|ouve|escuta|responde|sao|foram|(?!valeu\b|estou\b)\w{2,}(?:ou|eu|iu)|\w{2,}(?:ava|aram|eram|iram))\b/;
const FIM_EDUCADO = /^(?:\W*(?:(?:por favor|ta(?: bom)?|ne|hein|viu|por gentileza|obrigad[ao])\W*)?)$/;

const PONTA = ' \t\r\n,.;:!…\\-–—"\'“”';
const INICIO = new RegExp(`^[${PONTA}]+`);
const FIM = new RegExp(`[${PONTA}]+$`);
const INICIO_Q = new RegExp(`^[${PONTA}?]+`);
const SO_PONTA_Q = new RegExp(`^[${PONTA}?]*$`);

/** Mesmo tamanho do texto: uma posição achada aqui vale lá. */
const planoDe = (texto: string) => semAcento(texto).toLowerCase();
const pede = (p: string) => ORDEM.test(p) || PERGUNTA.test(p) || ME_ESCUTA.test(p);
const fraseAntes = (p: string, ate: number) => Math.max(...[...'.!?;…\n'].map((c) => p.slice(0, ate).lastIndexOf(c))) + 1;

/** O pedido, se o nome em p[i:f] é um chamado; null se é só citação. */
function pedidoEm(texto: string, p: string, i: number, f: number): string | null {
  // a frase do nome começa depois do último ponto
  const corte = fraseAntes(p, i);
  const antes = p.slice(corte, i);
  const depois = p.slice(f);
  const virgulaAntes = /[,:–—-]\s*$/.test(antes);
  const virgulaDepois = /^\s*[,:!?.…–—-]/.test(depois);
  const pergunta = p.trimEnd().endsWith('?');
  const nadaDepois = FIM_EDUCADO.test(depois);

  // "Acende a luz. Bruninha.": a transcrição pôs ponto onde havia vírgula
  if (nadaDepois && !antes.trim() && corte > 1) {
    const frase = fraseAntes(p, corte - 1);
    if (pede(p.slice(frase, corte))) return texto.slice(frase, corte);
  }

  if (SO_CHAMA.test(antes) || CUMPRIMENTO.test(antes)) {
    if (nadaDepois) return CUMPRIMENTO.test(antes) ? texto.slice(corte, i) : '';
    if (virgulaDepois || pergunta || PERGUNTA.test(depois) || SEM_PONTO.test(depois) || ME_ESCUTA.test(depois) || !FALA_DELA.test(depois))
      return texto.slice(f);
    return null;
  }
  if (ARTIGO.test(antes) && SO_CHAMA.test(antes.replace(ARTIGO, '')))
    return (virgulaDepois && pede(depois)) || PERGUNTA.test(depois) ? texto.slice(f) : null;
  if (CITA.test(antes)) return null;
  if (nadaDepois)
    return virgulaAntes || pergunta || pede(antes) ? texto.slice(corte, i).replace(FIM, '') + (pergunta ? '?' : '') : null;
  if (virgulaAntes && virgulaDepois && pede(antes))
    return `${texto.slice(corte, i).replace(FIM, '')} ${texto.slice(f).replace(INICIO, '')}`;
  return pede(depois) ? texto.slice(f) : null;
}

/** "Bruninha, Bruninha, acende a luz, Bruninha" vira "acende a luz". */
function semNomeNasPontas(pedido: string, marca: Marca): string {
  const quem = regexAtivacao(marca).source;
  let s = pedido.replace(INICIO_Q, '').replace(FIM, '');
  const noComeco = new RegExp(quem, 'iuy');
  for (;;) {
    noComeco.lastIndex = 0;
    const m = noComeco.exec(planoDe(s));
    if (!m) break;
    s = s.slice(m[0].length).replace(INICIO_Q, '');
  }
  const ultimo = [...planoDe(s).matchAll(new RegExp(quem, 'giu'))].pop();
  if (ultimo && SO_PONTA_Q.test(s.slice(ultimo.index + ultimo[0].length)) && s.slice(0, ultimo.index).trimEnd().endsWith(','))
    s = s.slice(0, ultimo.index).replace(FIM, '');
  return s;
}

/** O pedido sem o nome ('' quando só chamaram), ou null se não é com ela. */
function chamado(frase: string, marca: Marca): string | null {
  const texto = frase.normalize('NFC');
  const p = planoDe(texto);
  for (const m of p.matchAll(new RegExp(regexAtivacao(marca).source, 'giu'))) {
    const achado = pedidoEm(texto, p, m.index, m.index + m[0].length);
    if (achado !== null) return semNomeNasPontas(achado, marca);
  }
  return null;
}

/** Estão falando com a assistente? */
export const chamou = (frase: string, marca: Marca = getMarca()) => chamado(frase, marca) !== null;

/** O pedido dentro da frase; só o nome, "Oi". null = não é com ela. */
export function pedido(frase: string, marca: Marca = getMarca()): string | null {
  const achado = chamado(frase, marca);
  return achado === '' ? 'Oi' : achado;
}
