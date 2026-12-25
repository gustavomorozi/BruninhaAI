// Central de configurações: as opções do servidor (catálogo de src/ultron/server/ajustes.py)
// e as preferências de voz, que ficam neste navegador.
import { apiFetch } from './api';
import { PALAVRA_PARAR } from './parada';

export type Grupo = { id: string; titulo: string; ajuda: string };
export type Opcao = {
  chave: string;
  rotulo: string;
  ajuda: string;
  tipo: 'liga' | 'texto' | 'nome' | 'nomes' | 'cor' | 'numero' | 'escolha' | 'endereco' | 'pastas' | 'segredo';
  grupo: string;
  padrao: string;
  escolhas: [string, string][];
  minimo: number | null;
  maximo: number | null;
  unidade: string;
  reiniciar: boolean;
  aviso: string;
  detalhe: boolean;
  valor?: string;
  configurado?: boolean; // segredos: só isto, nunca o valor
};
export type Estado = { grupos: Grupo[]; opcoes: Opcao[] };
export type Teste = { ok: boolean; mensagem: string; aviso?: string; agentes?: { id: string; nome: string }[] };

const ROTA = '/v1/assistant/settings';

/** O texto de erro que a pessoa pode ler, de qualquer resposta do servidor. */
export function textoDoErro(corpo: unknown, status: number): string {
  const d = (corpo as { detail?: unknown } | null)?.detail;
  if (typeof d === 'string') return d;
  const erros = (d as { erros?: Record<string, string> } | undefined)?.erros;
  if (erros) return Object.values(erros).join(' ');
  if (status === 404) return 'O servidor é de uma versão antiga. Feche e abra a assistente.';
  return `O servidor não aceitou (erro ${status}).`;
}

async function pedir<T>(caminho = '', metodo = 'GET', corpo?: unknown): Promise<T> {
  let r: Response;
  try {
    r = await apiFetch(
      ROTA + caminho,
      metodo === 'GET'
        ? {}
        : { method: metodo, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(corpo) },
    );
  } catch {
    throw new Error('A assistente não respondeu. Ela está aberta?');
  }
  const dados = await r.json().catch(() => null);
  if (!r.ok || !dados) throw new Error(textoDoErro(dados, r.status));
  return dados as T;
}

export const lerAjustes = () => pedir<Estado>();
export async function salvarAjustes(novos: Record<string, string | null>) {
  const r = await pedir<Estado & { reiniciar: boolean }>('', 'PUT', novos);
  if ('HOME_ASSISTANT_URL' in novos || 'HOME_ASSISTANT_TOKEN' in novos) avisarCasa();
  return r;
}

const CASA_MUDOU = 'bruninha.casa';
/** Endereço ou chave da casa mudou: as telas abertas, nesta janela e nas outras, reabrem a ponte. */
function avisarCasa() {
  try {
    localStorage.setItem(CASA_MUDOU, String(Date.now()));
    window.dispatchEvent(new Event(CASA_MUDOU));
  } catch {
    /* sem armazenamento: vale ao reabrir */
  }
}
export function aoMudarCasa(fn: () => void): () => void {
  const outra = (e: StorageEvent) => e.key === CASA_MUDOU && fn();
  window.addEventListener(CASA_MUDOU, fn);
  window.addEventListener('storage', outra);
  return () => {
    window.removeEventListener(CASA_MUDOU, fn);
    window.removeEventListener('storage', outra);
  };
}
/** Só lê: a versão do Home Assistant e a lista de assistentes. */
export const testarCasa = (url?: string, token?: string) =>
  pedir<Teste>('/testar-casa', 'POST', { url: url || undefined, token: token || undefined });
export const apagarDados = (o_que: 'historico' | 'memoria') =>
  pedir<{ apagados: number }>('/apagar', 'POST', { o_que, confirmar: true });

/** Uma permissão (Modo Piloto, Modo Visão) está ligada? Sem resposta, não. */
export async function permitido(chave: string): Promise<boolean> {
  try {
    return (await lerAjustes()).opcoes.find((o) => o.chave === chave)?.valor === '1';
  } catch {
    return false;
  }
}

// -- preferências deste navegador ---------------------------------------------------

const PREFS = 'ultron.settings'; // a mesma chave da tela de voz

export type Prefs = {
  ears: 'browser' | 'whisper';
  engine: 'ultron' | 'browser' | 'kokoro';
  rate: number;
  autoListen: boolean;
  wakeWord: boolean;
  somNome: boolean;
  replyStyle: 'short' | 'detailed';
  callMe: string;
  bargeIn: boolean;
  palavraParar: string;
  respostaS: number; // segundos para responder a uma pergunta dela sem dizer o nome
  viva: boolean;
  vivaLado: 'direita' | 'esquerda';
  vivaTamanho: 'p' | 'm' | 'g';
};
// Os mesmos padrões da tela de voz (DEFAULTS em UltronPage.tsx).
export const PREFS_PADRAO: Prefs = {
  ears: 'browser',
  engine: 'ultron',
  rate: 1.05,
  autoListen: false,
  wakeWord: true,
  somNome: true,
  replyStyle: 'short',
  callMe: '',
  bargeIn: true,
  palavraParar: PALAVRA_PARAR,
  respostaS: 12,
  viva: true,
  vivaLado: 'direita',
  vivaTamanho: 'm',
};

/** Fica só com os campos conhecidos e válidos. */
export function limparPrefs(dados: unknown): Partial<Prefs> {
  const d = (dados && typeof dados === 'object' ? dados : {}) as Record<string, unknown>;
  const saida: Partial<Prefs> = {};
  if (d.ears === 'browser' || d.ears === 'whisper') saida.ears = d.ears;
  if (d.engine === 'ultron' || d.engine === 'browser' || d.engine === 'kokoro') saida.engine = d.engine;
  if (typeof d.rate === 'number' && d.rate >= 0.7 && d.rate <= 1.5) saida.rate = d.rate;
  if (typeof d.autoListen === 'boolean') saida.autoListen = d.autoListen;
  if (typeof d.wakeWord === 'boolean') saida.wakeWord = d.wakeWord;
  if (typeof d.somNome === 'boolean') saida.somNome = d.somNome;
  if (d.replyStyle === 'short' || d.replyStyle === 'detailed') saida.replyStyle = d.replyStyle;
  if (typeof d.callMe === 'string' && d.callMe.length <= 40) saida.callMe = d.callMe;
  if (typeof d.bargeIn === 'boolean') saida.bargeIn = d.bargeIn;
  if (typeof d.palavraParar === 'string') saida.palavraParar = d.palavraParar.slice(0, 80);
  if (typeof d.respostaS === 'number' && d.respostaS >= 0 && d.respostaS <= 30) saida.respostaS = d.respostaS;
  if (typeof d.viva === 'boolean') saida.viva = d.viva;
  if (d.vivaLado === 'direita' || d.vivaLado === 'esquerda') saida.vivaLado = d.vivaLado;
  if (d.vivaTamanho === 'p' || d.vivaTamanho === 'm' || d.vivaTamanho === 'g') saida.vivaTamanho = d.vivaTamanho;
  return saida;
}

function cru(): Record<string, unknown> {
  try {
    const d = JSON.parse(localStorage.getItem(PREFS) || '{}');
    return d && typeof d === 'object' ? d : {};
  } catch {
    return {};
  }
}

export const lerPrefs = (): Prefs => ({ ...PREFS_PADRAO, ...limparPrefs(cru()) });

export function salvarPrefs(novas: Partial<Prefs>): Prefs {
  try {
    // "ultron: 2" é a versão do formato; sem ela a tela de voz refaria a escolha da voz
    localStorage.setItem(PREFS, JSON.stringify({ ...cru(), ultron: 2, ...novas }));
  } catch {
    /* sem armazenamento: não persiste */
  }
  return { ...lerPrefs(), ...novas };
}

// -- exportar e importar --------------------------------------------------------------

export type Copia = { tipo: string; versao: number; valores: Record<string, string>; pronuncia?: unknown; tela?: Partial<Prefs> };

/** O arquivo de cópia: o que o servidor exporta (já sem segredos) mais as preferências da tela. */
export async function exportarAjustes(): Promise<Copia> {
  const tela = limparPrefs(cru());
  delete tela.callMe; // como a pessoa é chamada é dela, não do arquivo
  return { ...(await pedir<Copia>('/exportar')), tela };
}

export type Importacao = Estado & {
  salvas: string[];
  mudar: { rotulo: string; de: string; para: string }[];
  fora: { rotulo: string; motivo: string }[];
  reiniciar: boolean;
};

const ROTULOS: Partial<Record<keyof Prefs, string>> = {
  ears: 'Quem entende a sua fala', engine: 'Voz dela', rate: 'Velocidade da fala', autoListen: 'Mãos livres',
  wakeWord: 'Responder só quando ouvir o nome', somNome: 'Som ao ouvir o nome', replyStyle: 'Respostas', bargeIn: 'Interromper falando', palavraParar: 'Palavra para parar de falar',
  respostaS: 'Responder às perguntas dela', viva: 'Ela por cima do Home Assistant', vivaLado: 'Canto', vivaTamanho: 'Tamanho',
};
const paraLer = (v: unknown) =>
  v === true ? 'Ligado' : v === false ? 'Desligado'
  : ({ browser: 'Navegador', whisper: 'Servidor de voz', ultron: 'Padrão', kokoro: 'Neste PC', short: 'Curtas', detailed: 'Detalhadas', p: 'Pequena', m: 'Média', g: 'Grande' } as Record<string, string>)[String(v)] ?? String(v);

/** Um arquivo não abre o microfone, não dispensa o nome e não manda a fala para fora do PC. */
const afrouxa = (c: keyof Prefs, novo: unknown, atual: Prefs) =>
  (c === 'autoListen' && novo === true) ||
  (c === 'wakeWord' && novo === false) ||
  (c === 'ears' && novo === 'browser') ||
  (c === 'engine' && atual.engine === 'kokoro') ||
  (c === 'respostaS' && Number(novo) > atual.respostaS);

/** Sem `confirmar`, só diz o que mudaria e o que foi ignorado; nada é gravado. */
export async function importarAjustes(texto: string, confirmar = false): Promise<Importacao> {
  let copia: Copia;
  try {
    copia = JSON.parse(texto);
  } catch {
    throw new Error('Este arquivo não é de configurações da assistente.');
  }
  const r = await pedir<Importacao>('/importar', 'POST', { versao: copia?.versao, valores: copia?.valores, pronuncia: copia?.pronuncia, confirmar });
  const atual = lerPrefs();
  const novas = limparPrefs(copia.tela);
  for (const c of Object.keys(novas) as (keyof Prefs)[]) {
    if (novas[c] === atual[c]) delete novas[c];
    else if (afrouxa(c, novas[c], atual)) {
      delete novas[c];
      r.fora.push({ rotulo: ROTULOS[c] ?? c, motivo: 'Ignorada por segurança. Se quiser, mude à mão.' });
    } else r.mudar.push({ rotulo: ROTULOS[c] ?? 'Como ela chama você', de: paraLer(atual[c]), para: paraLer(novas[c]) });
  }
  if (confirmar) salvarPrefs(novas);
  if (confirmar && r.salvas.includes('HOME_ASSISTANT_URL')) avisarCasa();
  return r;
}
