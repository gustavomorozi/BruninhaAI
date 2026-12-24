// Regras puras da escuta: quem pode usar o reconhecimento do navegador, o que vale
// sem o nome depois de uma pergunta de confirmação e quando o microfone pedido ainda serve.

import { chamou, nomesDeAtivacao, regexAtivacao, semAcento } from './marca';

export function podeUsarNavegador(ouvidos: 'browser' | 'whisper', aceito: boolean): boolean {
  return ouvidos === 'browser' && aceito;
}

/** Segundos de confirmação pendente que o servidor avisa no fim do stream
 * ({"type":"confirm","seconds":15}); 0 = não há nada esperando o "sim". */
export function temPendencia(evento: { type: string; seconds?: unknown }): number {
  const s = evento.type === 'confirm' ? Number(evento.seconds) : 0;
  return s > 0 ? Math.min(s, 60) : 0;
}

/** Só uma frase curta (até 6 palavras) passa sem o nome, e só dentro da janela. */
export function aceitaSemNome(frase: string, confirmaAte: number, agora: number = Date.now()): boolean {
  const palavras = frase.trim().split(/\s+/).filter(Boolean).length;
  return agora < confirmaAte && palavras > 0 && palavras <= 6;
}

/** O microfone que acabou de abrir ainda é o pedido agora? */
export function tentativaValida(minha: number, atual: number, bloqueado: boolean): boolean {
  return minha === atual && !bloqueado;
}

/** "<nome> online" é o aviso que o programa da bandeja fala ao iniciar: não é um chamado. */
export function semAviso(frase: string): string {
  const texto = frase.normalize('NFC');
  const plano = texto.normalize('NFD').replace(/\p{M}/gu, '');
  if (plano.length !== texto.length) return frase;
  const aviso = new RegExp(
    `(?<![\\p{L}\\p{N}])(?:${nomesDeAtivacao()})(?: ?ai)?[\\s,.!]+(?:esta\\s+)?on[\\s-]?line(?![\\p{L}\\p{N}?])[\\s.!]*`,
    'giu',
  );
  let limpo = '';
  let de = 0;
  for (const m of plano.matchAll(aviso)) {
    limpo += texto.slice(de, m.index);
    de = m.index + m[0].length;
  }
  return de ? (limpo + texto.slice(de)).trim() : frase;
}

/**
 * Ser chamada pelo nome interrompe o pedido em andamento, por curta que seja a frase.
 * Se a resposta que ela está dando tem o nome, o que o microfone ouviu pode ser eco: não vale.
 */
export function nomeInterrompe(ouvido: string, falando: string): boolean {
  return chamou(ouvido) && !regexAtivacao().test(semAcento(falando.normalize('NFC')));
}

/** Quanto tempo sem progresso até desistir do pedido e voltar a ouvir. */
export const PRESA_PENSANDO_MS = 40_000;
export const PRESA_FALANDO_MS = 90_000;

/** `semProgressoMs` conta do último sinal (texto, evento ou frase falada), não do início. */
export function estaPresa(fase: string, ferramentas: number, semProgressoMs: number): boolean {
  if (ferramentas > 0) return false; // usando uma ferramenta: pode demorar
  if (fase === 'thinking') return semProgressoMs >= PRESA_PENSANDO_MS;
  return fase === 'speaking' && semProgressoMs >= PRESA_FALANDO_MS;
}

/** Tocar no desenho com "Mãos livres" ouvindo chama a assistente; desligar é só no botão do microfone. */
export function toqueNoDesenho(maosLivres: boolean, escutando: boolean, fase: string): 'chamar' | 'botao' {
  return maosLivres && escutando && fase !== 'thinking' && fase !== 'speaking' ? 'chamar' : 'botao';
}

/** Depois que a resposta dela termina em pergunta, por quanto tempo a fala vale sem o nome. */
export const RESPOSTA_MS = 12_000;
// O modelo às vezes esquece o "?": vale a última frase sem pontuação no fim que começa perguntando.
const PERGUNTA_SEM_SINAL = /(?:^|[.!?…\n]\s*)(?:e |então |mas )?(?:quer|prefere|posso|qual|quais|quem|onde|o que|que tal)\s[^.!?…\n]*[^.!?…\s"'”’)]\s*$/i;
export const terminaEmPergunta = (resposta: string): boolean =>
  /\?["'”’)\s]*$/.test(resposta) || PERGUNTA_SEM_SINAL.test(resposta);

/** Ela não entendeu: a pessoa vai repetir, e não deve precisar do nome de novo. */
export const pedeRepetir = (resposta: string): boolean =>
  /(?:^|[.!?]\s*)(?:desculp\S*\s+)?(?:eu )?não (?:entendi|compreendi|peguei|ouvi)(?: (?:direito|bem|o que você disse))?(?:[,.;!]?\s*(?:por favor,? )?(?:(?:você )?pode )?(?:repit[ae]|repetir|(?:diga|diz|dizer|fale|fala|falar|tente|tenta|tentar) (?:de novo|outra vez|novamente))(?:,? por favor)?)?[.!…\s]*$/i.test(resposta.normalize('NFC'));

// Conversa claramente com outra pessoa, ou TV: chamar alguém da casa, ou falar com a plateia.
const COM_OUTRO = /^(?:o |a )?(?:mae|mamae|pai|papai|amor|filho|filha|gente|pessoal|galera)\b|\b(?:telespectador|inscreva se|se inscreva|boa noite a todos|voces viram|a seguir|nos comerciais)\b/;

/** A fala sem o nome é a resposta à pergunta dela? */
export function respondePergunta(frase: string, ate: number, agora: number = Date.now()): boolean {
  if (agora >= ate) return false;
  const limpa = semAcento(frase.normalize('NFC')).toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
  if (!limpa || limpa.split(' ').length > 20 || COM_OUTRO.test(limpa)) return false;
  // falou o nome sem ser um chamado: é sobre ela, não para ela
  return !regexAtivacao().test(limpa) || chamou(frase);
}

/** "para de ouvir" / "desliga o microfone": só o pedido inteiro, com ou sem o nome. */
export function pedeParaDeOuvir(frase: string): boolean {
  const limpa = semAcento(frase.normalize('NFC'))
    .toLowerCase()
    .replace(new RegExp(regexAtivacao().source, 'giu'), ' ')
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .replace(/\b(?:por favor|agora|ai)\b/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  return /^(?:(?:para|pare|parar) de (?:me )?(?:ouvir|escutar)|(?:desliga|desligue|desligar) (?:o )?microfone)$/.test(limpa);
}

/** A bandeja repete "está falando" a cada ~1 s; o que o microfone ouve nesse meio é a voz dela. */
export const bandejaFalando = (ultimaVez: number, agora: number = Date.now()): boolean => agora - ultimaVez < 1500;

/** O pedido que sobrou é só o aviso de início ("online"): não se responde. */
export const soAvisoOnline = (pedido: string): boolean => /^(?:(?:esta|está) )?on[\s-]?line[\s.!]*$/i.test(pedido.trim());

/** Com ela ocupada: o nome sempre interrompe; a opção "interromper" só libera falar por cima sem ele. */
export function deveInterromper(ouvido: string, falando: string, porCima: boolean, parada: boolean): boolean {
  return nomeInterrompe(ouvido, falando) || (porCima && parada);
}

/** Religar só com o "sim" do servidor (404: servidor antigo, sem esse interruptor). `null` = sem resposta. */
export const podeReligar = (status: number | null): boolean =>
  status !== null && ((status >= 200 && status < 300) || status === 404);

/** O que dizer na tela depois de pedir a troca ao servidor; '' quando deu certo. */
export function avisoDaEscuta(desligar: boolean, status: number | null): string {
  if (status !== null && status >= 200 && status < 300) return '';
  if (desligar) return 'Mudei só nesta tela. Não consegui avisar o outro microfone, o do ícone perto do relógio.';
  if (podeReligar(status)) return '';
  if (status === 401 || status === 403)
    return 'Continuo sem ouvir: o computador recusou religar, porque a trava do dono está ativa. Entre como dono e toque em "Voltar a ouvir" de novo.';
  return 'Continuo sem ouvir: não consegui falar com o computador para religar. Tente de novo.';
}
