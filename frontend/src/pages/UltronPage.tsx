import { useCallback, useEffect, useRef, useState } from 'react';
import { nomeStt, nomeTts, type ModelosDeVoz } from '../lib/modelos';
import { Caminho } from '../components/Caminho';
import { vozReserva } from '../lib/vozReserva';
import { aindaFala, FimDaFala, Freio, inventado, nomeSolto, Recuo, Socorro, VigiaEscuta, volumeRecente, wav, Reserva } from '../lib/vigiaEscuta';
import { minhaVez, OUTRA_JANELA_MS } from '../lib/janelaUnica';
import { OuvidoMudo, picoRecente } from '../lib/ouvidoMudo';
import { ScriptsTemporarios, pedeScripts } from '../components/ScriptsTemporarios';
import type React from 'react';
import { useNavigate } from 'react-router';
import {
  ChevronDown,
  Crosshair,
  Eraser,
  Eye,
  History,
  Mic,
  MicOff,
  Send,
  Settings2,
  Square,
  X,
  House,
  ListChecks, PanelsTopLeft } from 'lucide-react';
import { authHeaders, fetchSpeechHealth, synthesizeSpeech, transcribeAudio } from '../lib/api';
import { checkLink, fetchHistory, hub, isSynced, listenOnce, loadLink, logTurn, onPhone, saveLink, speakNative, stopNative, type PhoneLink } from '../lib/phone';
import { drawSphere, fire, makeMesh } from '../lib/neuralSphere';
import { depoisDaPergunta, isBargeIn, isPastEcho, plain, WORD } from '../lib/echo';
import { comoEco, falada, lerPronuncias } from '../lib/pronuncia';
import { ouviuParada, PALAVRA_PARAR } from '../lib/parada';
import { FalaDoNome, Pronuncia } from '../components/Pronuncia';
import { checkNoAudio, checkOwnerPcm, ignoredNote, isIgnoredNote, isOwnerBlob, type Verdict } from '../lib/voiceCheck';
import {
  AVISO_MICROFONE,
  avisoAceito,
  precisaAviso,
  shouldAutoStartMic,
  shouldRetryMic,
  CONFERIR_MIC_MS,
  transcriptStandbyHint,
} from '../lib/handsFree';
import { ehEmenda, JaPedidas, ordemPelaMetade, pareceOrdem, RESTO_MS, semRestoDoNome } from '../lib/emenda';
import { SeletorCor } from '../components/SeletorCor';
import { corAtual, definirTema } from '../lib/tema';
import { aceitaSemNome, podeUsarNavegador, temPendencia, tentativaValida, semAviso, deveInterromper, bandejaFalando, avisoDaEscuta, podeReligar, soAvisoOnline, pedeParaDeOuvir, estaPresa, toqueNoDesenho, respondePergunta, terminaEmPergunta, pedeRepetir, RESPOSTA_MS } from '../lib/voz';
import { CSS_ARRASTO } from '../lib/arrastarViva';
import { VozViva, criarViva, type LadoViva, type TamanhoViva } from '../components/VozViva';
import { lerPonte, pedidoDeTela } from '../lib/casa';
import { tituloDaJanela } from '../lib/titulo';
import { learnToolLabel, toolLabel, rotulos } from '../lib/toolLabels';
import { NeuralOrb } from '../lib/neuralOrb';
import { Palco } from '../lib/palco';
import { descobre, type Tema } from '../lib/assunto';
import { Diretor, Giro, Inicio, roteiro, saudacao, secreto, temAparelho } from '../lib/direcao';
import { UltronTour, VOICE } from '../components/UltronTour';
import { IN_APP, VisionMode, visionFrame } from '../components/VisionMode';
import { OrbParams, demoFrame, resolveOrbState, splitStatusFrames, type Effort, type OrbEvent, type OrbState } from '../lib/orbStates';
import { chamou, falarNome, getMarca, nomesDeAtivacao, pedido, semAcento, useMarca } from '../lib/marca';
import { esperaChamadas, segundosDeContinuacao } from '../lib/chamada';
import { AvisoDoNome, ESCUTA_MS, pediuEscuta, seguraEscuta, SO_NOME_MS, SO_NOME_DEPOIS_MS, tocarSomDoNome } from '../lib/somNome';
import { anotaEscuta, gravaVoz, recorta, type Trecho } from '../lib/diarioEscuta';
import { CampoNome } from '../components/CampoNome';
import { contaComoConversa, definirLeve, estaParada, modoLeve, Nitidez, QUADRO_PARADO_MS } from '../lib/leve';
import { tocarAbertura, type SomAbertura } from '../lib/somAbertura';
import { Boasvindas, boasvindasConcluida } from '../components/onboarding/Boasvindas';
import { aoMudarCasa, permitido } from '../lib/ajustes';

/**
 * Ultron voice mode — a holographic HUD around a reactive core.
 * Loop: listen (browser VAD) -> transcribe -> stream reply (OmniRoute cloud
 * combo, local model as backup) -> speak sentence by sentence -> listen.
 * Rings are SVG rotated by CSS (GPU, crisp at any DPI); the core is the v3
 * neural orb (WebGL, lib/neuralOrb.ts), with the classic canvas web as fallback.
 */

const REPO = 'github.com/gustavomorozi/BruninhaAI';
const ORIGEM = 'github.com/codeWithNitish01/OpenUltron'; // crédito (Apache-2.0)
const TEST_STATE: Record<string, string> = { running: 'em andamento', done: 'concluído', pass: 'aprovado', passed: 'aprovado', fail: 'falhou', failed: 'falhou', error: 'erro' };
const SEV: Record<string, string> = { critical: 'crítica', high: 'alta', medium: 'média', low: 'baixa', info: 'info' };

type Phase = 'idle' | 'listening' | 'thinking' | 'speaking';
type Look = 'orb' | 'humanoid';
type Line = { role: 'user' | 'ultron' | 'system'; text: string; meta?: string };


const KOKORO_VOICES = [
  ['bm_george', 'George — britânico, masculino'],
  ['bm_lewis', 'Lewis — britânico, masculino'],
  ['bf_emma', 'Emma — britânica, feminino'],
  ['bf_isabella', 'Isabella — britânica, feminino'],
  ['am_adam', 'Adam — americano, masculino'],
  ['am_michael', 'Michael — americano, masculino'],
  ['af_heart', 'Heart — americana, feminino'],
  ['af_bella', 'Bella — americana, feminino'],
] as const;

type Settings = {
  ears: 'browser' | 'whisper'; // browser = Edge/Chrome cloud recognition, live + fast
  lang: 'en-IN' | 'en-GB' | 'en-US' | 'hi-IN' | 'pt-BR';
  engine: 'ultron' | 'browser' | 'kokoro';
  browserVoice: string; // '' = best British voice available
  kokoroVoice: string;
  rate: number;
  model: 'ultron-free' | 'qwen3.5:2b';
  replyStyle: 'short' | 'detailed';
  callMe: string;
  viva: boolean; // ela pequena por cima do Home Assistant
  vivaLado: LadoViva;
  vivaTamanho: TamanhoViva;
  creator: string; // used only on this PC, never sent to the cloud model
  autoListen: boolean; // start listening automatically without pressing Space
  wakeWord: boolean;
  somNome: boolean; // toque curto assim que ouve o nome
  sensitivity: number; // 1 (noisy room) .. 5 (quiet room)
  pauseMs: number; // silence that ends your sentence
  respostaS: number; // segundos para responder a uma pergunta dela sem o nome; 0: nunca
  bargeIn: boolean; // talking while Ultron speaks interrupts it
  palavraParar: string; // dita enquanto ela fala, ela se cala na hora
  girarSempre: boolean; // esperando o nome, a figura segue girando (desligado: repousa e o PC esquenta menos)
  orb: 'cinema' | 'neural' | 'classic'; // cinema = palco em WebGL, neural = v3 particle orb, classic = filament web
  paineis: boolean; // no palco, transcrição à esquerda e sistema à direita
  somAbertura: boolean; // a abertura do palco tem som
  mostraOuvido: boolean; // escreve por segundos o que entendeu quando não respondeu
  hologramas: boolean; // no palco, desenha o aparelho e escreve o resultado enquanto ela fala
};

const DEFAULTS: Settings = {
  ears: 'browser',
  lang: 'pt-BR',
  engine: 'ultron',
  browserVoice: '',
  kokoroVoice: 'bm_george',
  rate: 1.05,
  model: 'ultron-free',
  replyStyle: 'short',
  callMe: '',
  viva: true,
  vivaLado: 'direita',
  vivaTamanho: 'm',
  creator: '',
  autoListen: false, // só liga por escolha da pessoa, depois do aviso de privacidade
  wakeWord: true,
  somNome: true,
  sensitivity: 3,
  pauseMs: 1600,
  respostaS: RESPOSTA_MS / 1000,
  bargeIn: true,
  palavraParar: PALAVRA_PARAR,
  girarSempre: true,
  orb: 'cinema',
  mostraOuvido: true,
  hologramas: true,
  paineis: true,
  somAbertura: true,
};

const LOCAL_MODEL = 'qwen3.5:2b';
const ONSET_MS = 120;
const MAX_UTTERANCE_MS = 20000;
const IDLE_RECORDER_RESET_MS = 12000;
const HISTORY_LIMIT = 12;
const FORA_MS = 20000; // quanto a tela espera a fala que vem do microfone de um controle
const LIMPO_KEY = 'bruninha.transcricaoLimpa'; // hora (s) do último Limpar
const FRESH_KEY = 'ultron.freshFrom'; // history before this (unix s) isn't sent to the model
/** Regex que cita o nome do assistente: refeita quando a marca muda. Compara com e sem acento. */
function comNomes(fonte: (nomes: string) => string) {
  let de = '';
  let re = /$^/;
  return {
    test(frase: string) {
      const nomes = nomesDeAtivacao();
      if (nomes !== de) {
        de = nomes;
        re = new RegExp(fonte(nomes), 'i');
      }
      return re.test(frase) || re.test(semAcento(frase));
    },
  };
}
const NEW_CHAT = comNomes((NOMES) => String.raw`^\W*((?:${NOMES})\W+)?(start (a )?)?(new|fresh) (conversation|chat)\W*$|^\W*((?:${NOMES})\W+)?forget (this|our) (conversation|chat)\W*$|^\W*((?:${NOMES})\W+)?((começar|comece|iniciar|inicie) )?(uma )?(nova conversa|conversa nova)\W*$|^\W*((?:${NOMES})\W+)?(esqueça|esquece|apague|apaga) (essa|esta|a nossa|nossa) conversa\W*$`);
// A frase do portão pode levar a palavra-chave da casa: não aparece na tela, no histórico nem no diário.
const PORTAO = /port(?:ão|ao|ãozinho|aozinho|ões|oes)(?![a-zà-ú])/i;
// ela perguntou o lado ou a palavra-chave: a próxima fala também é segredo
const PEDE_PORTAO = /(?:dois portões|palavra-chave)\?\s*$/;
const FOLLOW_UP_MS = 0; // sempre exige "Ultron" (sem janela de continuação)
// Saying just one of these while Ultron talks stops it, with no reply.
const LEARN_VOICE = /\b(learn|train on|record|set up|remember) my voice\b|\b(aprenda|aprende|aprender|grave|grava|gravar|registre|registrar) (a )?minha voz\b/i;
// Só a frase inteira: "para que serve isso?" não interrompe nada.
const STOP_WORDS = comNomes((NOMES) => String.raw`^\s*(ok(ay)?[\s,.!]+)?((${NOMES})[\s,.!]+)?(stop|wait|hold on|enough|shut up|quiet|ruko|bas|chup|pare|para|parar|chega|sil[eê]ncio|cala a boca|cancela|espera)([\s.!,]+(${NOMES}|please|por favor))*[\s.!]*$`);
const THRESHOLDS = [0.035, 0.026, 0.018, 0.012, 0.008];

type Ring = { buf: Float32Array; pos: number; rate: number; stop: () => void };

/** Ask the server whether samples [from, to) of the ring are the owner talking.
 * Raw 16-bit PCM, no encoding: the check takes ~0.3 s. Fails open. Short clips go
 * to the server too: it refuses them while a yes is pending. */
async function isOwnerVoice(ring: Ring, from: number, to: number): Promise<Verdict> {
  const n = Math.min(Math.max(0, Math.floor(to - from)), ring.buf.length);
  const pcm = new Int16Array(n);
  for (let i = 0; i < n; i++) {
    const v = ring.buf[(Math.floor(from) + i) % ring.buf.length];
    pcm[i] = Math.max(-1, Math.min(1, v)) * 32767;
  }
  return checkOwnerPcm(pcm, ring.rate);
}

function loadSettings(): Settings {
  try {
    const saved = JSON.parse(localStorage.getItem('ultron.settings') || '{}');
    // Move old saved settings onto the server's voice once.
    if (saved.ultron !== 2) Object.assign(saved, { ultron: 2, engine: 'ultron' });
    // An older build saved the humanoid as an orb style; it is a separate look now.
    if (!['cinema', 'neural', 'classic'].includes(saved.orb)) delete saved.orb;
    // 'classic' era o padrão antes do palco: quem nunca viu a opção nova passa para ela uma vez.
    if (saved.orb === 'classic' && saved.hologramas === undefined) delete saved.orb;
    return { ...DEFAULTS, ...saved };
  } catch {
    return DEFAULTS;
  }
}

function systemPrompt(s: Settings): string {
  const NOME = getMarca().name;
  const length =
    s.replyStyle === 'short'
      ? 'Reply in one to three short spoken sentences.'
      : 'Reply thoroughly but conversationally, in short spoken sentences.';
  const language =
    s.lang === 'pt-BR'
      ? 'Always reply in Brazilian Portuguese, whatever language the request is in. Address the user as "senhor".'
      : s.lang === 'hi-IN'
      ? 'Reply in simple spoken Hindi written in Devanagari script (keep English tech words in Latin letters).'
      : // Hindi in Latin letters ("haan sir") goes to the English voice and comes out mangled.
        'Reply in English. If the user speaks Hindi or Hinglish, reply in simple Hindi written in Devanagari script ' +
        '(keep English tech words in Latin letters). Never write Hindi words in Latin letters: the voice cannot say them.';
  return (
    `Your name is ${NOME}: a calm, confident, precise and highly capable personal AI assistant. You are speaking out loud. ` +
    'Never call yourself Nemotron, Qwen, Gemma or any model name, and never mention NVIDIA, Google or who trained you. ' +
    `If asked who you are or who made you, say exactly: I am ${NOME}, an Artificial Intelligence created by your creator. ` +
    // Without this it gave that line to every question about OmniRoute, models or speed.
    'Questions about your setup are not that question: say plainly that you run on free cloud models through OmniRoute, ' +
    'and if asked for something you have no tool for (like testing model speeds), say so in one sentence. ' +
    'Speech-to-text can mishear; if a request looks garbled, briefly ask the user to repeat it. ' +
    `${language} ${length} Never use markdown, lists, code blocks or emoji. ` +
    (s.callMe ? `Address the user as "${s.callMe}" occasionally. ` : '') +
    `The current time is ${new Date().toLocaleString()}.`
  );
}

function cleanForSpeech(text: string, creator = ''): string {
  const NOME = getMarca().name;
  const by = creator ? `created by ${creator}` : 'created by my creator';
  return falarNome(text, NOME)
    .replace(/<think>[\s\S]*?(<\/think>|$)/g, '')
    // ponytail: Nemotron ignores persona prompts (verified against NVIDIA's API
    // directly), so rename it in the output. Swap models if this ever leaks.
    .replace(/\b(a |an )?(large )?language model (called |named )?Nemotron\b/gi, NOME)
    .replace(/\bNemotron\b/gi, NOME)
    .replace(/\b(a |an )?(large )?language model\b/gi, 'an Artificial Intelligence')
    .replace(/\b(trained|created|made|developed|built) by (the )?(researchers |team )?(from |at )?NVIDIA( researchers| team)?/gi, by)
    // Creator name is applied here, on this PC only; the cloud model never sees it.
    .replace(/\b(created |made |built )?by (your|my|the user's) creator\b/gi, by)
    .replace(/\bbuilt on Ultron\b/gi, by)
    .replace(/[*_#`>~]/g, '')
    .replace(/\[(.*?)\]\(.*?\)/g, '$1')
    .replace(/\s+/g, ' ')
    .trim();
}

/** Yields content deltas (and the serving model) from an OpenAI-style SSE stream. */
async function* streamTokens(url: string, body: object, signal: AbortSignal, headers: HeadersInit = {}) {
  const res = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...headers },
    body: JSON.stringify({ ...body, stream: true }),
    signal,
  });
  if (!res.ok || !res.body) throw new Error(`${url} → ${res.status}`);
  const reader = res.body.getReader();
  const dec = new TextDecoder();
  let buf = '';
  for (;;) {
    const { done, value } = await reader.read();
    if (done) return;
    buf += dec.decode(value, { stream: true });
    const lines = buf.split('\n');
    buf = lines.pop() || '';
    for (const line of lines) {
      if (!line.startsWith('data: ')) continue;
      const data = line.slice(6).trim();
      if (data === '[DONE]') return;
      try {
        const j = JSON.parse(data);
        if (j.error) throw new Error(j.error.message || 'stream error');
        const delta = j.choices?.[0]?.delta?.content;
        if (delta) yield { delta: delta as string };
      } catch (e) {
        if (e instanceof SyntaxError) continue;
        throw e;
      }
    }
  }
}

/** Ultron's voice from the local server (deep neural voice + metallic effect). */
async function ultronSpeech(text: string, signal?: AbortSignal, cru = false): Promise<Blob> {
  text = falarNome(text);
  const r = await fetch(hub() + '/v1/ultron/speak', {
    method: 'POST',
    headers: authHeaders({ 'Content-Type': 'application/json' }),
    body: JSON.stringify({ text: text.slice(0, 1500), cru }),
    signal,
  });
  if (!r.ok) throw new Error(`voice ${r.status}`);
  return r.blob();
}

function pickBrowserVoice(name: string): SpeechSynthesisVoice | undefined {
  return vozReserva(speechSynthesis.getVoices(), name, loadSettings().lang || 'pt-BR');
}

/** A pergunta dela pode voltar pelo microfone na escrita certa ou do jeito falado. */
function semAPergunta(ouvido: string, fala: string): string {
  const r = depoisDaPergunta(ouvido, fala);
  return r !== ouvido ? r : depoisDaPergunta(ouvido, falada(fala));
}

const buscarNoPc = (caminho: string, o: RequestInit = {}) => fetch(hub() + caminho, { ...o, headers: authHeaders(o.headers as Record<string, string>) });

export function UltronPage() {
  const { name: NOME, product_name: PRODUTO } = useMarca();
  const [aviso, setAviso] = useState(false); // privacidade do microfone
  const [boas, setBoas] = useState(() => !onPhone() && !boasvindasConcluida());
  const [leve, setLeve] = useState(modoLeve);
  const navigate = useNavigate();
  const [settings, setSettings] = useState<Settings>(loadSettings);
  const settingsRef = useRef(settings);
  settingsRef.current = settings;
  const [showSettings, setShowSettings] = useState(false);
  // First run: the setup tour (step VOICE records the owner's voice). null = closed.
  const [tour, setTour] = useState<number | null>(() =>
    // The tour is about the PC (and records your voice in the browser): not on the phone.
    onPhone() || localStorage.getItem('ultron.toured') ? null : 0,
  );
  const tourRef = useRef(tour);
  // O quadro de apoio não abre sozinho: só pelo botão de crédito nas Configurações.
  const [support, setSupport] = useState(false);
  const closeSupport = () => (sessionStorage.setItem('ultron.support', '1'), setSupport(false));
  const voiceSetupSeen = useRef(-1); // -1: not polled yet
  // Vision mode: the webcam fills the screen and each question carries one frame.
  const [vision, setVision] = useState(false);
  // Pilot mode: Ultron drives the PC; the server owns it, so this only mirrors and switches it.
  const [pilot, setPilot] = useState('');
  const togglePilot = async () => {
    if (!pilot && !(await permitido('ASSISTANT_PILOT')))
      return void announce('O Modo Piloto está desligado. Libere em Configurações, Computador.');
    return fetch(`${hub()}/v1/ultron/pilot?on=${!pilot}`, { method: 'POST', headers: authHeaders() })
      .then((r) => (r.ok ? r.json() : null))
      .then((d) => {
        if (!d) return;
        setPilot(d.on ? 'ready' : '');
        void announce(d.say);
      })
      .catch(() => undefined);
  };
  // A câmera só abre com ASSISTANT_VISION=1, também quando o pedido vem por voz.
  const alternarVisao = async (ligar: boolean) => {
    if (ligar && !onPhone() && !(await permitido('ASSISTANT_VISION')))
      return void announce('O Modo Visão está desligado. Libere em Configurações, Computador.');
    setVision(ligar);
  };
  const alternarVisaoRef = useRef(alternarVisao);
  alternarVisaoRef.current = alternarVisao;
  const visionRef = useRef(false);
  visionRef.current = vision;
  const [visionFloat, setVisionFloat] = useState<'none' | 'pip' | 'page' | 'app'>('none');
  const visionMini = useRef<(() => void) | null>(null);
  useEffect(() => {
    // the desktop app floats its window small and on top while vision is minimized
    if (IN_APP)
      void fetch(`${hub()}/v1/ultron/vision?on=${vision}&mini=${vision && visionFloat === 'app'}`, {
        method: 'POST',
        headers: authHeaders(),
      }).catch(() => undefined);
  }, [vision, visionFloat]);
  const visionSeen = useRef(-1);
  const pollRef = useRef<(() => void) | null>(null);
  tourRef.current = tour;
  const closeTour = useCallback(() => {
    localStorage.setItem('ultron.toured', '1');
    setTour(null);
  }, []);
  type Action = { ts: number; channel: string; tool: string; args: string; result: string };
  const [actions, setActions] = useState<Action[] | null>(null);
  const openActions = useCallback(() => {
    setActions([]);
    fetch(hub() + '/v1/ultron/actions?limit=150', { headers: authHeaders() })
      .then((r) => (r.ok ? r.json() : { actions: [] }))
      .then((d) => setActions(d.actions))
      .catch(() => setActions([]));
  }, []);

  const [phase, setPhase] = useState<Phase>('idle');
  const [log, setLog] = useState<Line[]>([]);
  // Phone app: 'synced' = the PC answers (its brain, voice, history); else 'standalone'.
  const [link, setLinkState] = useState<'pc' | 'synced' | 'standalone'>(onPhone() ? 'standalone' : 'pc');
  const [phoneLink, setPhoneLink] = useState<PhoneLink>(loadLink);
  const [pairing, setPairing] = useState<{ key: string; address: string | null } | null>(null);
  const jaPedidasRef = useRef(new JaPedidas());
  const relink = useCallback(async () => {
    const ok = await checkLink();
    if (onPhone()) setLinkState(ok ? 'synced' : 'standalone');
    // Shared chat: show where you left off (on the PC or the phone), and remember it.
    void lerPronuncias(buscarNoPc).catch(() => undefined); // sem a lista, a voz lê como está escrito
    const past = await fetchHistory();
    for (const e of past) if (e.role === 'user' && !PORTAO.test(e.text)) jaPedidasRef.current.lembra(e.text);
    const limpo = Number(localStorage.getItem(LIMPO_KEY) || 0); // botão de limpar a transcrição
    setLog((l) => (l.length ? l : past.filter((e) => e.ts > limpo).map((e) => ({ role: e.role, text: e.text, meta: e.from === 'phone' ? 'phone' : undefined }))));
    const fresh = Number(localStorage.getItem(FRESH_KEY) || 0); // "new conversation"
    if (!historyRef.current.length)
      historyRef.current = past.filter((e) => e.ts > fresh).slice(-10).map((e) => ({ role: e.role === 'ultron' ? 'assistant' : 'user', content: e.text }));
  }, []);
  useEffect(() => {
    void relink();
    if (!onPhone()) return;
    const id = setInterval(() => void checkLink().then((ok) => setLinkState(ok ? 'synced' : 'standalone')), 15000);
    return () => clearInterval(id);
  }, [relink]);
  const [draft, setDraft] = useState('');
  // Owner lock: when on, only this window can change or restart Ultron.
  const [locked, setLocked] = useState(() => !!localStorage.getItem('ultron.owner'));
  const toggleOwner = useCallback((on: boolean) => {
    if (on) {
      void fetch(hub() + '/v1/ultron/owner', { method: 'POST', headers: authHeaders() })
        .then((r) => r.json())
        .then((d) => {
          if (d.key) localStorage.setItem('ultron.owner', d.key);
          setLocked(true);
        })
        .catch(() => undefined);
    } else {
      void fetch(hub() + '/v1/ultron/owner', { method: 'DELETE', headers: authHeaders() })
        .then(() => {
          localStorage.removeItem('ultron.owner');
          setLocked(false);
        })
        .catch(() => undefined);
    }
  }, []);
  type Finding = { severity: string; title: string; target: string; detail: string };
  type Bounty = { active: string | null; recent?: boolean; in_scope?: string[]; counts?: Record<string, number>; findings?: Finding[] };
  const [bounty, setBounty] = useState<Bounty>({ active: null });

  // Active bug-bounty session + findings, refreshed often (they grow during recon).
  useEffect(() => {
    const load = () =>
      fetch(hub() + '/v1/ultron/bugbounty', { headers: authHeaders() })
        .then((r) => (r.ok ? r.json() : null))
        .then((d) => d && setBounty(d))
        .catch(() => undefined);
    load();
    const id = setInterval(load, 15000);
    return () => clearInterval(id);
  }, []);

  // Live machine + brain stats for the System card; CPU history drives its sparkline.
  type Stats = {
    cpu: number; ram_used: number; ram_total: number; model: string; reply_ms: number; uptime_s: number;
    voice?: ModelosDeVoz | null;
    reserves?: number;
    house?: { agent: string; name: string; reserve: boolean } | null; // quem cuida da casa, no Home Assistant
    gpu?: { name: string; util: number; vram_used: number; vram_total: number };
    test?: { state: string; done: number; total: number; section: string; at: number; end?: number; took?: number;
      checks?: { name: string; ok: boolean; section: string }[] } | null;
    activity?: string;
    actions?: { ts: number; tool: string; args: string; result: string }[];
    health?: { score: number; at: number; items: { name: string; score: number; detail: string }[] } | null;
  };
  const [stats, setStats] = useState<Stats | null>(null);
  const [digitado, setDigitado] = useState(false);
  const [cpuHist, setCpuHist] = useState<number[]>([]);
  useEffect(() => {
    const load = () =>
      fetch(hub() + '/v1/ultron/stats', { headers: authHeaders() })
        .then((r) => (r.ok ? r.json() : null))
        .then((d: Stats | null) => {
          if (!d) return;
          setStats(d);
          setCpuHist((h) => [...h, d.cpu].slice(-40));
        })
        .catch(() => undefined);
    load();
    const id = setInterval(load, 2500);
    return () => clearInterval(id);
  }, []);

  const [now, setNow] = useState(() => new Date());
  const [voices, setVoices] = useState<SpeechSynthesisVoice[]>([]);

  const canvasRef = useRef<HTMLCanvasElement>(null);
  const logRef = useRef<HTMLDivElement>(null);
  const phaseRef = useRef<Phase>('idle');
  const levelRef = useRef(0);
  const telaApagadaRef = useRef(false); // o navegador não sabe do monitor: o servidor conta
  // What the orb reacts to beyond the phase: effort and tools from the brain's
  // status frames, and one-off beats (performance.now() times).
  const orbRef = useRef({ effort: 'easy' as Effort, tools: 0, wakeAt: -Infinity, doneAt: -Infinity, errorAt: -Infinity });
  const orbBeat = useCallback((beat: 'wakeAt' | 'doneAt' | 'errorAt') => {
    orbRef.current[beat] = performance.now();
  }, []);

  const ctxRef = useRef<AudioContext | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const phoneEarsRef = useRef(false); // Android: mic on (the phone's own recognizer)
  const resumeRef = useRef<() => void>(() => {});
  const micAnalyserRef = useRef<AnalyserNode | null>(null);
  const pcmRef = useRef<Ring | null>(null); // the last 20 s of mic audio, for the voice check
  const outAnalyserRef = useRef<AnalyserNode | null>(null);
  const recorderRef = useRef<MediaRecorder | null>(null);
  const chunksRef = useRef<Blob[]>([]);
  const vadRef = useRef({ floor: 0.01, aboveSince: 0, belowSince: 0, speech: false, speechStart: 0, recStart: 0 });

  const abortRef = useRef<AbortController | null>(null);
  const sourceRef = useRef<AudioBufferSourceNode | null>(null);
  const historyRef = useRef<Array<{ role: string; content: string }>>([]);
  const replyRef = useRef(''); // the reply so far, kept if a new question cuts it off
  const runIdRef = useRef(0);
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const recogRef = useRef<any>(null);
  const vigiaRef = useRef(new VigiaEscuta());
  const ouviuEmRef = useRef(0); // quando o navegador deu o último texto
  const heardRef = useRef<(said: string) => void>(() => {});
  const portaoRef = useRef(0); // até quando a fala pode ser o resto do pedido do portão
  const soNomeRef = useRef(false); // disse só o nome: o pedido vem na fala seguinte
  const awakeRef = useRef(0); // follow-ups skip the wake word until this time
  const confirmaRef = useRef(0); // até quando um "sim" ou "não" vale sem o nome
  const chamadoRef = useRef(false); // o nome saiu na frase em curso
  const transcrevendoRef = useRef(false); // Whisper ainda sem saber se chamaram
  const spokenRef = useRef(''); // reply currently being spoken (echo filter)
  const spokeAtRef = useRef(0); // when Ultron last finished speaking
  const saidRef = useRef<{ at: number; text: string }[]>([]); // everything said in the last 20 s
  /** Ultron just finished (or was cut off): remember the words, like the desktop app does. */
  const markSpoke = () => {
    spokeAtRef.current = Date.now();
    saidRef.current = [...saidRef.current.filter((x) => Date.now() - x.at < 20000), { at: Date.now(), text: comoEco(spokenRef.current) }];
  };
  const netErrRef = useRef(0); // consecutive "network" errors from the recognizer
  const reservaRef = useRef(new Reserva()); // no servidor de voz só até a internet voltar
  const micErrRef = useRef(0); // consecutive "audio-capture" errors: wait longer each time
  const bargeRef = useRef<() => void>(() => {}); // stop speaking + listen (set below)
  const [awakeUntil, setAwakeUntil] = useState(0);
  const [heardLive, setHeardLive] = useState('');
  const [ouviu, setOuviu] = useState<{ texto: string; nome?: boolean } | null>(null); // última fala que não virou pedido; nunca é guardada
  const ouviuRelogio = useRef(0);
  const mostraOuviu = useCallback((texto: string, nome = false) => {
    const t = texto.trim();
    if (!settingsRef.current.mostraOuvido || surdaRef.current || t.length < 2 || secreto(t) || PORTAO.test(t)) return;
    window.clearTimeout(ouviuRelogio.current);
    setOuviu({ texto: t.length > 90 ? `${t.slice(0, 88)}…` : t, nome });
    ouviuRelogio.current = window.setTimeout(() => setOuviu(null), 6000);
  }, []);

  const update = (patch: Partial<Settings>) =>
    setSettings((s) => {
      const next = { ...s, ...patch };
      try {
        localStorage.setItem('ultron.settings', JSON.stringify(next));
      } catch {
        /* private mode: settings just don't persist */
      }
      return next;
    });

  // A página de Configurações, aberta em outra janela, muda estas mesmas preferências.
  useEffect(() => {
    const outra = (e: StorageEvent) => {
      if (e.key === 'ultron.settings') setSettings(loadSettings());
    };
    window.addEventListener('storage', outra);
    return () => window.removeEventListener('storage', outra);
  }, []);

  // Ultron's look (orb or humanoid) is saved on the server, so a voice command, this panel and the
  // Settings page agree. It is kept apart from the orb settings: switching must not restart the mic loop.
  const [lookSalvo, setLookState] = useState<Look>('orb');
  const look: Look = leve ? 'orb' : lookSalvo; // o modo leve não carrega o humanoide
  const lookRef = useRef<Look>('orb');
  lookRef.current = look;
  const [abrindo, setAbrindo] = useState(() => !window.matchMedia?.('(prefers-reduced-motion: reduce)').matches);
  const aberturaRef = useRef<HTMLDivElement>(null);
  const [ouvidoFora, setOuvidoFora] = useState(false); // o programa da bandeja está ouvindo pelo nome
  const giroRef = useRef(new Giro());
  const arrastoRef = useRef<{ x: number; y: number; andou: number } | null>(null);
  const somRef = useRef<SomAbertura | null>(null);
  // Só toca se o navegador deixar tocar sem clique; senão o som sairia atrasado, no primeiro toque.
  useEffect(() => {
    if (!abrindo || settingsRef.current.orb !== 'cinema' || !settingsRef.current.somAbertura) return;
    const ctx = new AudioContext();
    let vivo = true;
    void Promise.race([ctx.resume(), new Promise((r) => setTimeout(r, 400))]).then(() => {
      if (vivo && ctx.state === 'running' && inicioRef.current) somRef.current = tocarAbertura(ctx, inicioRef.current.falta);
    });
    return () => {
      vivo = false;
      somRef.current?.para();
      somRef.current = null;
      setTimeout(() => void ctx.close(), 3000); // deixa o acorde terminar
    };
  }, [abrindo]);
  const pulaRef = useRef(false);
  const inicioRef = useRef(abrindo ? new Inicio() : null);
  const conectadoRef = useRef(false);
  const detalhes = settings.paineis;
  const [semPalco, setSemPalco] = useState(false); // a placa não dá conta: fica a bola clássica
  const cinema = settings.orb === 'cinema' && look === 'orb' && !semPalco;
  const palcoRef = useRef<HTMLCanvasElement>(null);
  const conversaRef = useRef({ pedido: '', resposta: '' });
  const temaRef = useRef<{ pedido: string; tema: Tema | null }>({ pedido: '', tema: null }); // o objeto que representa o pedido atual
  const setLook = (v: Look) => {
    setLookState(v);
    fetch(`${hub()}/v1/ultron/sentinel?on=${v === 'humanoid'}`, { method: 'POST', headers: authHeaders() }).catch(() => undefined);
  };

  // The humanoid follows this window's voice, or the desktop app's wake-word voice when this window is idle.
  // It runs from the other local host name, so the browser gives it its own process: its heavy start-up
  // and rendering never stall this window.
  const humanoidRef = useRef<HTMLIFrameElement>(null);
  // Phone: same origin is fine (the sandbox already gives the frame an opaque origin).
  const humanoidOrigin = onPhone() ? '' : `${location.protocol}//${location.hostname === 'localhost' ? '127.0.0.1' : 'localhost'}:${location.port}`;
  useEffect(() => {
    if (look !== 'humanoid') return;
    const DESKTOP: Record<string, string> = { hearing: 'listening', follow: 'listening', thinking: 'thinking', speaking: 'speaking' };
    let desktop = 'idle';
    let sent = '';
    const push = (force = false) => {
      const p = phaseRef.current;
      const state = p !== 'idle' ? p : desktop;
      if (state !== sent || force) {
        sent = state;
        humanoidRef.current?.contentWindow?.postMessage({ state }, '*'); // sandboxed: no origin to name; it only carries a state
      }
    };
    const fast = setInterval(push, 150);
    const slow = setInterval(() => {
      fetch(hub() + '/v1/ultron/presence', { headers: authHeaders() })
        .then((r) => (r.ok ? r.json() : null))
        .then((d) => { desktop = DESKTOP[d?.state] ?? 'idle'; push(true); })
        .catch(() => undefined);
    }, 700);
    return () => { clearInterval(fast); clearInterval(slow); };
  }, [look, humanoidOrigin]);
  // Which side panels are folded away, remembered between visits.
  const [folded, setFolded] = useState<Record<string, boolean>>(() => {
    try { return JSON.parse(localStorage.getItem('ultron.folded') || '{}'); } catch { return {}; }
  });
  const fold = (k: string) => setFolded((f) => {
    const next = { ...f, [k]: !f[k] };
    try { localStorage.setItem('ultron.folded', JSON.stringify(next)); } catch { /* not saved */ }
    return next;
  });

  const repetiuRef = useRef(false); // ela já pediu para repetir: a segunda vez seguida não reabre o prazo (uma TV faria isso sem fim)
  const perguntaRef = useRef(0); // ela perguntou algo: até quando a resposta vale sem o nome
  /** Sem o nome só passa o "sim" pedido pelo servidor ou a resposta a uma pergunta dela. */
  const semNome = (frase: string) =>
    aceitaSemNome(frase, confirmaRef.current) || respondePergunta(frase, perguntaRef.current);
  const bandejaRef = useRef(0); // última vez que a bandeja disse que está falando
  useEffect(() => {
    if (onPhone()) return;
    const id = window.setInterval(() => {
      if (!streamRef.current) return;
      fetch(`${hub()}/v1/ultron/presence`, { headers: authHeaders() })
        .then((r) => (r.ok ? r.json() : null))
        .then((d) => {
          if (d?.state === 'speaking') bandejaRef.current = Date.now();
        })
        .catch(() => undefined);
    }, 1000);
    return () => window.clearInterval(id);
  }, []);
  const progressoRef = useRef(Date.now()); // último sinal de vida do pedido em andamento
  const go = useCallback((p: Phase) => {
    progressoRef.current = Date.now();
    phaseRef.current = p;
    setPhase(p);
    atualizarTitulo();
  }, []);

  /** Chamado nas mudanças de fase, a cada fala parcial e pelo laço de quadros (que o worker
   * mantém em segundo plano), para o fim da continuação aparecer sem atraso. */
  function atualizarTitulo() {
    const fase = phaseRef.current;
    if (fase === 'thinking' && !transcrevendoRef.current) chamadoRef.current = false;
    const agora = Date.now();
    const titulo = tituloDaJanela(
      getMarca().product_name,
      transcrevendoRef.current ? 'listening' : fase,
      chamadoRef.current || agora < awakeRef.current || agora < confirmaRef.current || agora < perguntaRef.current,
    );
    if (document.title !== titulo) document.title = titulo;
  }
  useEffect(
    () => () => {
      document.title = getMarca().product_name;
    },
    [],
  );

  // Limpa só a tela, e continua limpa ao reabrir; o histórico guardado e a memória dela não mudam.
  const limparTranscricao = () => {
    localStorage.setItem(LIMPO_KEY, String(Date.now() / 1000));
    setLog([]);
  };
  const say = useCallback((line: Line) => setLog((l) => [...l.slice(-60), line]), []);

  // ---------------------------------------------------------------- recording
  const startRecorder = useCallback(() => {
    const stream = streamRef.current;
    if (!stream) return;
    const mime = MediaRecorder.isTypeSupported('audio/webm;codecs=opus') ? 'audio/webm;codecs=opus' : '';
    const old = recorderRef.current;
    if (old && old.state !== 'inactive') {
      old.ondataavailable = null; // its audio must not land in the new clip
      old.stop();
    }
    const rec = new MediaRecorder(stream, mime ? { mimeType: mime } : undefined);
    chunksRef.current = [];
    rec.ondataavailable = (e) => e.data.size && chunksRef.current.push(e.data);
    rec.start();
    recorderRef.current = rec;
    Object.assign(vadRef.current, { speech: false, aboveSince: 0, belowSince: 0, recStart: performance.now() });
  }, []);

  const stopRecorder = useCallback(
    () =>
      new Promise<Blob | null>((resolve) => {
        recogRef.current?.abort();
        recogRef.current = null;
        const rec = recorderRef.current;
        recorderRef.current = null;
        if (!rec || rec.state === 'inactive') return resolve(null);
        rec.onstop = () => resolve(new Blob(chunksRef.current, { type: rec.mimeType || 'audio/webm' }));
        rec.stop();
      }),
    [],
  );

  /**
   * True when *heard* is most likely Ultron's own voice coming back through
   * the mic: it overlaps the reply being spoken (or just spoken).
   * ponytail: word-overlap heuristic; headphones avoid echo entirely.
   */
  const isEcho = useCallback((heard: string): boolean => {
    const recent = phaseRef.current === 'speaking' || phaseRef.current === 'thinking' || Date.now() - spokeAtRef.current < 1500;
    if (!recent) {
      // Later on, only a clear repeat of what Ultron said in the last 20 s is echo.
      return isPastEcho(heard, saidRef.current.filter((x) => Date.now() - x.at < 20000).map((x) => x.text));
    }
    // After Ultron stops, a short answer like "send"/"cancel" is the user,
    // even though the draft read-back contains those words.
    // "portão esquerdo" responde a "dois portões?", não é ela repetindo
    if (phaseRef.current === 'listening' && Date.now() < portaoRef.current && /\d|esquerd|direit/i.test(heard)) return false;
    if (phaseRef.current === 'listening' && /^\s*(send|yes|yeah|ok|cancel|no|nope|haan|nahi|stop|envia|enviar|sim|pode|cancela|cancelar|não|nao|pare|chega)(?![\p{L}\p{N}])/iu.test(heard)) return false;
    const reply: string[] = plain(comoEco(spokenRef.current)).match(WORD) ?? [];
    const all: string[] = plain(heard).match(WORD) ?? [];
    // Ignore little words ("the", "to", "it") that match any reply.
    const words = all.filter((w) => w.length > 3);
    if (!words.length) return all.length > 0 && all.every((w) => reply.includes(w));
    if (!reply.length) return false;
    // Loose match: recognizers mishear our own voice ("Draft saved" -> "Draft
    // safe"), so a word counts if a reply word shares its first 4 letters.
    const inReply = (w: string) => reply.some((r) => r === w || (w.length >= 4 && r.startsWith(w.slice(0, 4))));
    return words.filter(inReply).length / words.length >= 0.5;
  }, []);

  /** Sem a pergunta dela na frente: a resposta dada logo em seguida vem colada. */
  const semPergunta = useCallback(
    (s: string) => (Date.now() - spokeAtRef.current < 15000 || phaseRef.current === 'speaking' ? semAPergunta(s, spokenRef.current) : s),
    [],
  );

  /**
   * Cut Ultron's own words out of what was heard, keeping the user's. isEcho
   * judges the whole utterance, so when you talk over the tail of a reply the
   * mix ("…I said bug bounty. Could you please repeat the request…") slips
   * through. Any run of 3+ words that also runs in the reply is echo.
   */
  const stripEcho = useCallback((tudo: string): string => {
    const heard = semPergunta(tudo);
    const recent = phaseRef.current === 'speaking' || phaseRef.current === 'thinking' || Date.now() - spokeAtRef.current < 4000;
    if (!recent) return heard;
    const norm = (w: string) => plain(w).replace(/[^\p{L}\p{M}\p{N}']/gu, '');
    const reply = (comoEco(spokenRef.current).match(/\S+/g) ?? []).map(norm).filter(Boolean);
    const toks = heard.match(/\S+/g) ?? [];
    const words = toks.map(norm);
    const same = (a: string, b: string) => a === b || (a.length >= 4 && b.startsWith(a.slice(0, 4)));
    const cut = new Array(toks.length).fill(false);
    for (let i = 0; i < toks.length; i++) {
      for (let j = 0; j < reply.length; j++) {
        let k = 0;
        while (i + k < toks.length && j + k < reply.length && same(words[i + k], reply[j + k])) k++;
        if (k >= 3) for (let n = i; n < i + k; n++) cut[n] = true;
      }
    }
    return toks.filter((_, n) => !cut[n]).join(' ');
  }, []);

  /**
   * Always-on browser speech recognition (Edge: Azure, Chrome: Google): one
   * continuous session for as long as the mic is on, also while Ultron talks.
   * Words accumulate until you pause for `pauseMs`, so a short breath mid-
   * sentence doesn't cut you off. Returns false when unsupported (→ Whisper).
   */
  const recuoRef = useRef(new Recuo());
  const freioChanceRef = useRef(new Freio()); // o da segunda chance: barulho na sala não pode gastar a vez dela
  const freioRef = useRef(new Freio()); // o modelo local, usado fora da espera: uma fala por vez
  const fronteiraRef = useRef(0); // onde, no som guardado, acabou a última fala já decidida (ou a voz dela)
  const vezRef = useRef(0); // conta tudo o que o navegador ouviu, em qualquer sessão
  const avisaQueOuviu = useCallback(() => {
    if (!settingsRef.current.somNome) return;
    try {
      ctxRef.current ??= new AudioContext();
      tocarSomDoNome(ctxRef.current);
    } catch (e) {
      console.warn('[ultron] som do nome:', e); // o som nunca derruba a escuta
    }
  }, []);
  const canceladasRef = useRef(0); // conta os toques em Cancelar: o que foi ouvido antes não vira pedido
  const esqueceRef = useRef<() => void>(() => undefined); // joga fora a fala que está sendo ouvida
  const aceitaRef = useRef(0); // quando ela aceitou a última fala: o resto dela pode vir sem o nome
  const startRecognition = useCallback((): boolean => {
    // no modo servidor de voz, ou sem o aceite do aviso, o áudio não vai para o navegador
    if (!podeUsarNavegador(settingsRef.current.ears, avisoAceito())) return false;
    if (recogRef.current) return true; // already listening
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const w = window as any;
    const SR = w.SpeechRecognition || w.webkitSpeechRecognition;
    if (!SR || !avisoAceito()) return false;
    const r = new SR();
    r.lang = settingsRef.current.lang;
    r.interimResults = true;
    r.continuous = true;
    let final = '';
    let interim = '';
    let failed = false;
    let retryMs = 0;
    let timer: number | undefined;
    let telaPedida = false;
    let ecoAnotado = false;
    const aviso = new AvisoDoNome(avisaQueOuviu, () => {
      // o pedido pode vir em outra sessão do navegador, já sem o nome
      awakeRef.current = Math.max(awakeRef.current, Date.now() + SO_NOME_MS);
    });
    let espera = 0;
    const fala = new FimDaFala();
    let semNomeAqui = false; // o navegador ouviu o nome e fomos nós que cortamos: vai para o diário
    let minhaVez = 0;
    const abertaEm = Date.now();
    let ouviu = false;
    let uttFrom = -1; // where this sentence starts in the mic ring buffer
    let comecou = 0;
    let trecho: Trecho | null = null; // o som da fala que está sendo decidida
    // por que ela respondeu ou não; o texto só vai se a fala era, ou parecia ser, com ela
    const diario = (evento: string, motivo: string, said: string, inicio: number) => {
      const falta = Math.max(awakeRef.current, perguntaRef.current) - Date.now();
      const perto = falta > -90000 || chamou(said) || said.toLowerCase().includes(getMarca().name.toLowerCase().slice(0, 4));
      const segredo = PORTAO.test(said) || Date.now() < portaoRef.current;
      anotaEscuta({ evento, motivo, falta_ms: Math.max(falta, -999999), falou_ms: inicio ? Date.now() - inicio : 0, palavras: said.split(' ').length, texto: perto && !segredo ? said : '' });
      if (perto && !segredo) gravaVoz(evento, trecho);
    };
    // "Bruninha, desliga a TV" e o navegador só entrega "desliga a TV": antes de descartar uma ordem,
    // o modelo local confere no som se o nome foi dito. Portão não tem segunda chance.
    const segundaChance = async (said: string, ring: typeof pcmRef.current, inicio: number, fronteira: number): Promise<boolean> => {
      const freio = freioChanceRef.current;
      const semResto = semRestoDoNome(said, getMarca().name);
      const conhecida = jaPedidasRef.current.tem(said) || semResto !== null;
      if (!ring || !inicio || !(pareceOrdem(said) || conhecida) || PORTAO.test(said) || freio.ocupado || !(conhecida || freio.livre(Date.now()))) return false;
      const vez = vezRef.current;
      // o texto do navegador pode chegar uns 4 s depois da fala
      const { pcm, rate } = recorta(ring, Math.max(fronteira, ring.pos - (ring.rate * (Date.now() - inicio + 5000)) / 1000), ring.pos);
      let comEla = false;
      freio.ocupado = true;
      const modelo = freioRef.current; // o mesmo modelo, usado para barulho: espera ele terminar
      try {
        for (let i = 0; modelo.ocupado && i < 25; i++) await new Promise((ok) => window.setTimeout(ok, 200));
        modelo.ocupado = true;
        const prazo = new Promise<never>((_, falha) => window.setTimeout(() => falha(new Error('demorou')), 8000));
        const { text } = await Promise.race([transcribeAudio(wav(pcm, Math.round(rate)), 'fala.wav', settingsRef.current.lang.slice(0, 2), true), prazo]);
        if (nomeSolto(pedido(text || '')) || PORTAO.test(text || '')) return false;
        comEla = true;
        if (!(await checkOwnerPcm(pcm, Math.round(rate))).owner) return false;
        if (vezRef.current !== vez || phaseRef.current !== 'listening') return false; // já veio outra fala
        diario('aceita', 'o navegador perdeu o nome', said, inicio);
        aceitaRef.current = Date.now();
        avisaQueOuviu();
        heardRef.current(`${getMarca().name}, ${semResto ?? said}`);
        return true;
      } catch {
        return false; // sem prova de que era com ela, fica calada
      } finally {
        modelo.ocupado = false;
        freio.acabou(Date.now(), comEla);
      }
    };
    const esquece = () => {
      window.clearTimeout(timer);
      fala.decidiu(); // o que já foi ouvido não vira pedido
      aviso.fim();
      final = interim = '';
      uttFrom = -1;
      comecou = 0;
      semNomeAqui = false;
      setHeardLive('');
    };
    const commit = () => {
      const som = pcmRef.current;
      const mais = fala.segura(Date.now(), !!som && aindaFala(som.buf, som.pos, som.rate));
      if (mais) return void (timer = window.setTimeout(commit, mais));
      fala.decidiu();
      timer = undefined;
      const cortado = semNomeAqui ? ' (nome já usado antes)' : '';
      semNomeAqui = false;
      telaPedida = false;
      const jaSoou = aviso.fim();
      const said = semAviso(stripEcho(`${final} ${interim}`.replace(/\s+/g, ' ').trim()));
      final = '';
      interim = '';
      setHeardLive('');
      const ring = pcmRef.current;
      const from = uttFrom;
      const inicio = comecou;
      const fronteira = fronteiraRef.current;
      if (ring) fronteiraRef.current = ring.pos;
      trecho = ring && from >= 0 ? recorta(ring, from, ring.pos) : null;
      comecou = 0;
      uttFrom = -1;
      // só o nome, e o pedido já está chegando por outra sessão: não responde "Oi" por cima
      if (minhaVez !== vezRef.current && pedido(said) === 'Oi') return;
      if (!said || isEcho(said)) {
        if (said) diario('ignorada', 'pareceu a voz dela', said, inicio);
        chamadoRef.current = false;
        return;
      }
      // Short phrases ("yes", "send", "Ultron") are checked too; only stop words
      // skip the check (stopping is harmless). Clips the server can't judge
      // (voice_id.MIN_SECONDS) pass there, except while a yes is pending.
      if (STOP_WORDS.test(said)) return heardRef.current(said);
      // Sem "Ultron" na frase (TV, conversa): descarta calado, antes de gastar CPU com a voz.
      // Exceção: "e desliga o ar", logo depois de um pedido aceito, é o resto dele.
      const emenda = settingsRef.current.wakeWord && !chamou(said) && ehEmenda(said, inicio, aceitaRef.current);
      if (!emenda && settingsRef.current.wakeWord && Date.now() >= awakeRef.current && !semNome(said) && !chamou(said)) {
        mostraOuviu(said);
        return void segundaChance(said, ring, inicio, fronteira).then((comEla) => comEla || diario('ignorada', `sem o nome e fora do prazo${cortado}`, said, inicio));
      }
      // Only the owner's voice gets answered (a no-op until a voice is learned).
      // No mic audio for this sentence still asks the server (#81).
      aceitaRef.current = Date.now();
      const canceladas = canceladasRef.current;
      const manda = (vezes = 0) => {
        if (canceladas !== canceladasRef.current) return; // tocaram em Cancelar enquanto a voz era conferida
        if (!vezes) diario('aceita', emenda ? 'continuação do pedido' : chamou(said) ? 'com o nome' : 'dentro do prazo', said, inicio);
        if (!vezes && !jaSoou) avisaQueOuviu(); // a frase acabou e é com ela: "entendi"
        // a emenda espera a resposta anterior, para não cortar o pedido que já está sendo feito
        if (emenda && vezes < 40 && ['thinking', 'speaking'].includes(phaseRef.current)) return void window.setTimeout(() => manda(vezes + 1), 200);
        soNomeRef.current = !emenda && chamou(said) && pedido(said) === 'Oi';
        if (soNomeRef.current) awakeRef.current = Math.max(awakeRef.current, Date.now() + SO_NOME_DEPOIS_MS);
        heardRef.current(emenda ? `${getMarca().name}, ${said}` : said);
      };
      const check =
        ring && from >= 0
          ? isOwnerVoice(ring, from, ring.pos - ring.rate * (espera / 1000 - 0.3))
          : checkNoAudio();
      void check.then((v) =>
        v.owner
          ? manda()
          : (diario('ignorada', 'não pareceu a sua voz', said, inicio), (chamadoRef.current = false), setLog((l) => [...l, { role: 'system', text: ignoredNote(said, v) }])),
      );
    };
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    r.onresult = (e: any) => {
      if (recogRef.current !== r) return; // sessão trocada pelo vigia
      ouviu = true;
      reservaRef.current.voltou();
      vigiaRef.current.ouviu(Date.now());
      ouviuEmRef.current = Date.now();
      micErrRef.current = 0;
      // a voz da bandeja está tocando: não é ninguém falando com esta tela
      if (bandejaFalando(bandejaRef.current)) {
        final = interim = '';
        uttFrom = -1;
        window.clearTimeout(timer);
        setHeardLive('');
        return;
      }
      const ring = pcmRef.current;
      // results arrive ~1 s after you start talking: start the clip that much earlier
      if (uttFrom < 0 && ring) uttFrom = Math.max(0, ring.pos - ring.rate);
      if (!comecou) comecou = Date.now();
      interim = '';
      for (let i = e.resultIndex; i < e.results.length; i++) {
        const cru = e.results[i][0].transcript;
        const t = fala.novo(i, cru, e.results[i].isFinal);
        if (chamou(cru) && !chamou(t)) semNomeAqui = true;
        if (e.results[i].isFinal) final += ` ${t}`;
        else interim += t;
      }
      const live = semAviso(semPergunta(`${final} ${interim}`.replace(/\s+/g, ' ').trim()));
      // A palavra de parar vem antes do filtro de eco: ele jogava fora o "stop" colado na voz dela.
      const tudo = `${final} ${interim}`;
      if (phaseRef.current === 'speaking' && ouviuParada(tudo, comoEco(spokenRef.current), settingsRef.current.palavraParar, chamou(tudo) ? pedido(tudo) : null)) {
        anotaEscuta({ evento: 'parou', motivo: 'ouviu a palavra de parar' });
        bargeRef.current();
        esquece();
        return;
      }
      if (!live || isEcho(live)) {
        // descartou algo enquanto esperava você falar: fica anotado, sem o texto
        if (live && phaseRef.current === 'listening' && Date.now() < Math.max(awakeRef.current, perguntaRef.current) && !ecoAnotado) {
          ecoAnotado = true;
          anotaEscuta({ evento: 'ignorada', motivo: 'pareceu a voz dela, dentro do prazo', falta_ms: Math.max(awakeRef.current, perguntaRef.current) - Date.now(), palavras: live.split(' ').length });
        }
        final = '';
        interim = '';
        uttFrom = -1;
        comecou = 0;
        return;
      }
      minhaVez = ++vezRef.current; // só o que é novo conta: o texto final repetido não derruba uma conferência em curso
      netErrRef.current = 0;
      chamadoRef.current = chamou(live) || !settingsRef.current.wakeWord;
      // o que não é com ela nem chega a aparecer na tela
      if (phaseRef.current !== 'speaking') {
        awakeRef.current = seguraEscuta(awakeRef.current, comecou);
        perguntaRef.current = seguraEscuta(perguntaRef.current, comecou);
        setAwakeUntil(Math.max(awakeRef.current, perguntaRef.current));
      }
      const comEla = chamadoRef.current || Date.now() < awakeRef.current || semNome(live);
      setHeardLive(comEla ? live : '');
      atualizarTitulo();
      // Acende a tela do PC assim que ouve o nome (uma vez por frase).
      if (!telaPedida && chamou(live)) {
        telaPedida = true;
        void fetch(`${hub()}/v1/ultron/tela`, { method: 'POST', headers: authHeaders() }).catch(() => undefined);
      }
      // Barge-in: stop Ultron when you talk over it, not after your sentence ends:
      // "stop"/"wait", or 3+ words that are mostly not its own (its voice, misheard,
      // or the desktop app talking, used to cut it off mid-sentence).
      const p = phaseRef.current;
      if ((p === 'speaking' || p === 'thinking') && !(!chamou(live) && ehEmenda(live, comecou, aceitaRef.current))) {
        if (deveInterromper(live, comoEco(spokenRef.current), settingsRef.current.bargeIn, STOP_WORDS.test(live) || isBargeIn(live, comoEco(spokenRef.current))))
          bargeRef.current();
      }
      window.clearTimeout(timer);
      espera = aviso.ouviu(settingsRef.current.wakeWord && pedido(live) === 'Oi', settingsRef.current.pauseMs);
      if (settingsRef.current.wakeWord && ordemPelaMetade(pedido(live))) espera = Math.max(espera, RESTO_MS);
      timer = window.setTimeout(commit, fala.ouviu(live, Date.now(), espera));
    };
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    r.onerror = (e: any) => {
      console.warn('[ultron] speech recognition error:', e.error, e.message);
      if (!['no-speech', 'aborted'].includes(e.error)) anotaEscuta({ evento: 'erro', motivo: e.error });
      if (!['no-speech', 'aborted'].includes(e.error)) {
        setLog((l) => [...l, { role: 'system', text: `Reconhecimento de voz: ${e.error}${e.message ? ` (${e.message})` : ''}` }]);
      }
      if (e.error === 'audio-capture') {
        retryMs = [1000, 2000, 5000, 10000, 15000][Math.min(micErrRef.current++, 4)];
        return;
      }
      if (e.error === 'network' && ++netErrRef.current < 3) {
        retryMs = 1000; // internet blip: retry the browser recognizer first
        return;
      }
      if (['not-allowed', 'service-not-allowed', 'network', 'language-not-supported'].includes(e.error)) {
        failed = true;
        const jaAvisou = reservaRef.current.ativa;
        if (e.error === 'network') reservaRef.current.entrou(Date.now()); // queda de internet: tenta voltar depois
        if (!jaAvisou) setLog((l) => [...l, { role: 'system', text: `Reconhecimento de voz do navegador indisponível (${e.error}); usando o servidor de voz.` }]);
        setSettings((s) => ({ ...s, ears: 'whisper' }));
        settingsRef.current = { ...settingsRef.current, ears: 'whisper' };
      }
    };
    r.onend = () => {
      if (recogRef.current && recogRef.current !== r) return; // já há outra sessão no lugar
      recogRef.current = null;
      if (!streamRef.current || settingsRef.current.ears === 'whisper' && !failed) {
        window.clearTimeout(timer);
        setHeardLive('');
        return;
      }
      if (failed) {
        if (phaseRef.current === 'listening') startRecorder();
        return;
      }
      // Browsers end even "continuous" sessions now and then: restart right
      // away. Words already heard stay pending; the pause timer still fires.
      const again = () => {
        // mic turned off meanwhile: stay off; a failed start is retried, or listening dies silently
        if (settingsRef.current.ears === 'whisper') return;
        if (streamRef.current && !startRecognitionRef.current()) window.setTimeout(again, 1000);
      };
      window.setTimeout(again, Math.max(retryMs, recuoRef.current.fim(Date.now() - abertaEm, ouviu)));
      retryMs = 0;
    };
    r.onsoundstart = () => (micErrRef.current = 0); // hearing again
    r.onstart = () => console.info('[ultron] speech recognition listening', r.lang);
    try {
      r.start();
    } catch (e) {
      console.warn('[ultron] speech recognition failed to start:', e);
      return false;
    }
    recogRef.current = r;
    esqueceRef.current = esquece;
    vigiaRef.current.abriu(Date.now());
    return true;
  }, [avisaQueOuviu, isEcho, semPergunta, stripEcho, startRecorder]);
  const startRecognitionRef = useRef(startRecognition);
  startRecognitionRef.current = startRecognition;

  // Vigia: microfone aberto e nada chegando do navegador? Abre uma sessão nova.
  useEffect(() => {
    const id = window.setInterval(() => {
      const r = recogRef.current;
      const ring = pcmRef.current;
      if (!r || !ring || phaseRef.current !== 'listening') return;
      const motivo = vigiaRef.current.mede(Date.now(), volumeRecente(ring.buf, ring.pos, ring.rate));
      if (!motivo) return;
      console.warn('[ultron] escuta reaberta:', motivo);
      anotaEscuta({ evento: 'reaberta', motivo: String(motivo) });
      vigiaRef.current.abriu(Date.now());
      r.abort(); // o fim normal reabre
      window.setTimeout(() => {
        if (recogRef.current !== r) return;
        recogRef.current = null; // nem o fim chegou: abre outra assim mesmo
        if (streamRef.current) startRecognitionRef.current();
      }, 2000);
    }, 1000);
    return () => window.clearInterval(id);
  }, []);

  // Há voz e o navegador ficou surdo: o modelo local transcreve no lugar dele. Na espera de uma
  // resposta vale tudo; fora dela, só o que tiver o nome.
  useEffect(() => {
    const socorro = new Socorro();
    const freio = freioRef.current;
    const id = window.setInterval(() => {
      const ring = pcmRef.current;
      if (ring && phaseRef.current !== 'listening') fronteiraRef.current = ring.pos;
      if (!ring || !recogRef.current || phaseRef.current !== 'listening') return socorro.limpa();
      const agora = Date.now();
      const ate = Math.max(awakeRef.current, perguntaRef.current);
      const de = socorro.mede(agora, volumeRecente(ring.buf, ring.pos, ring.rate / 5), agora < ate || freio.livre(agora), ouviuEmRef.current);
      if (de === null || freio.ocupado) return;
      const espera = de < ate || !settingsRef.current.wakeWord;
      if (!espera && agora - de < 2000) return; // curto demais para ter o nome
      freio.ocupado = true;
      let comEla = false;
      const vez = vezRef.current;
      const { pcm, rate } = recorta(ring, ring.pos - (ring.rate * (agora - de + 500)) / 1000, ring.pos);
      if (espera) {
        awakeRef.current = Math.max(awakeRef.current, agora + 12000); // não perde o prazo enquanto transcreve
        setAwakeUntil(awakeRef.current);
        recogRef.current.abort(); // o fim normal abre uma sessão nova
      }
      const prazo = new Promise<never>((_, falha) => window.setTimeout(() => falha(new Error('demorou')), 12000));
      void Promise.race([transcribeAudio(wav(pcm, Math.round(rate)), 'fala.wav', settingsRef.current.lang.slice(0, 2), true), prazo])
        .then(async ({ text }) => {
          const said = semAviso(stripEcho((text || '').trim()));
          const segredo = PORTAO.test(said) || Date.now() < portaoRef.current;
          const nota = (evento: string, motivo: string) =>
            anotaEscuta({ evento, motivo: segredo ? `${motivo} (portão)` : motivo, palavras: said.split(' ').length, texto: segredo ? '' : said });
          if (vezRef.current !== vez || phaseRef.current !== 'listening') return; // o navegador acordou
          if (!said || inventado(said) || isEcho(said)) return espera ? nota('ignorada', 'o navegador não ouviu, nem o modelo local') : undefined;
          if (!espera) {
            recogRef.current?.abort(); // houve fala e o navegador não deu nada: sessão nova
            if (nomeSolto(pedido(said))) return; // conversa da sala, ou o nome inventado no barulho: nem anota
          }
          // já foi chamada e espera o pedido: o nome de novo é a mesma fala, e outro "Oi" cobriria o pedido
          if (settingsRef.current.wakeWord && chamou(said) && nomeSolto(pedido(said))) return nota('ignorada', 'só o nome, e ela já esperava o pedido');
          comEla = true;
          const v = await checkOwnerPcm(pcm, Math.round(rate));
          if (vezRef.current !== vez || phaseRef.current !== 'listening') return;
          if (!v.owner) return nota('ignorada', 'não pareceu a sua voz');
          nota('aceita', 'pelo modelo local');
          aceitaRef.current = Date.now();
          soNomeRef.current = chamou(said) && pedido(said) === 'Oi';
          if (soNomeRef.current) awakeRef.current = Math.max(awakeRef.current, Date.now() + SO_NOME_DEPOIS_MS);
          avisaQueOuviu();
          heardRef.current(said);
        })
        .catch((e) => espera && anotaEscuta({ evento: 'erro', motivo: `modelo local: ${(e as Error).message}`.slice(0, 80) }))
        .finally(() => freio.acabou(Date.now(), comEla));
    }, 200);
    return () => window.clearInterval(id);
  }, [avisaQueOuviu, isEcho, stripEcho]);

  /** Back to listening if the mic is live, else standby. */
  const resume = useCallback(() => {
    transcrevendoRef.current = false;
    chamadoRef.current = false;
    if (onPhone()) {
      // Android: the phone's recognizer, one sentence at a time, while the mic is on.
      if (!phoneEarsRef.current) return go('idle');
      go('listening');
      void listenOnce(settingsRef.current.lang).then(
        (said) => {
          if (!phoneEarsRef.current || phaseRef.current !== 'listening') return;
          if (said) heardRef.current(said);
          else resumeRef.current();
        },
        (e) => {
          phoneEarsRef.current = false;
          go('idle');
          setLog((l) => [...l, { role: 'system', text: `Microfone: ${(e as Error)?.message ?? e}` }]);
        },
      );
      return;
    }
    if (!streamRef.current) return go('idle');
    go('listening');
    if (settingsRef.current.ears === 'whisper' || !startRecognition()) startRecorder();
  }, [go, startRecognition, startRecorder]);
  resumeRef.current = resume;

  // ----------------------------------------------------------------- speaking
  const playKokoro = useCallback(async (blob: Blob, runId: number) => {
    const ctx = ctxRef.current ?? new AudioContext();
    ctxRef.current = ctx;
    if (!outAnalyserRef.current) {
      const out = ctx.createAnalyser();
      out.fftSize = 1024;
      out.connect(ctx.destination);
      outAnalyserRef.current = out;
    }
    const buf = await ctx.decodeAudioData(await blob.arrayBuffer());
    if (runId !== runIdRef.current) return;
    await new Promise<void>((resolve) => {
      const src = ctx.createBufferSource();
      src.buffer = buf;
      src.connect(outAnalyserRef.current!);
      src.onended = () => resolve();
      sourceRef.current = src;
      src.start();
    });
    sourceRef.current = null;
  }, []);

  const playBrowser = useCallback(
    (text: string, runId: number, cru = false) =>
      new Promise<void>((resolve) => {
        if (runId !== runIdRef.current) return resolve();
        const s = settingsRef.current;
        text = falarNome(text);
        if (!cru) text = falada(text);
        // Hindi needs a Hindi voice: an English one mangles it
        const hindi = /[\u0900-\u097f]/.test(text);
        // Android's WebView has no speechSynthesis: the phone's own voice instead.
        if (onPhone()) return void speakNative(text, hindi ? 'hi-IN' : s.lang).catch(() => undefined).then(resolve);
        const u = new SpeechSynthesisUtterance(text);
        const v = hindi ? speechSynthesis.getVoices().find((x) => x.lang === 'hi-IN') : pickBrowserVoice(s.browserVoice);
        if (v) u.voice = v;
        u.lang = hindi ? 'hi-IN' : v?.lang || s.lang || 'pt-BR'; // sem voz escolhida, o idioma certo
        u.rate = s.rate;
        u.onend = u.onerror = () => resolve();
        speechSynthesis.speak(u);
      }),
    [],
  );

  const interrupt = useCallback(() => {
    runIdRef.current++;
    confirmaRef.current = 0; // parar ou cancelar fecha a janela do "sim"
    perguntaRef.current = 0;
    orbRef.current.tools = 0;
    orbRef.current.effort = 'easy';
    markSpoke(); // keep filtering echo of the cut-off reply
    abortRef.current?.abort();
    abortRef.current = null;
    if (onPhone()) stopNative();
    else speechSynthesis.cancel();
    try {
      sourceRef.current?.stop();
    } catch {
      /* already stopped */
    }
    sourceRef.current = null;
  }, []);

  // ------------------------------------------------------------- conversation
  // Home Assistant dentro da tela (ponte local): sem ele configurado, não há botões.
  const [casaUrl, setCasaUrl] = useState<string | null>(null);
  const [casa, setCasa] = useState(false); // Home Assistant na frente
  const [casaAberta, setCasaAberta] = useState(false); // carregado uma vez, depois só desliza
  const casaRef = useRef(false);
  const [roteiros, setRoteiros] = useState(false); // aba dos scripts temporários na frente
  const montandoRef = useRef(false);
  const aoMontar = useCallback((m: boolean) => void (montandoRef.current = m), []);
  casaRef.current = casa || roteiros;
  const temCasaRef = useRef(false);
  const vivaRef = useRef<HTMLCanvasElement>(null);
  const ondaRef = useRef<HTMLCanvasElement>(null);
  temCasaRef.current = !!casaUrl;
  const [casaVez, setCasaVez] = useState(0); // o endereço mudou: o quadro recomeça
  useEffect(() => {
    if (onPhone()) return;
    const ler = () => void lerPonte(window.location.hostname).then((url) => (setCasaUrl(url), url || setCasa(false)));
    ler();
    return aoMudarCasa(() => (setCasaVez((n) => n + 1), ler()));
  }, []);
  const mostrarCasa = useCallback((ha: boolean) => {
    if (ha) setCasaAberta(true);
    setRoteiros(false);
    setCasa(ha);
  }, []);

  const respond = useCallback(
    async (text: string) => {
      const runId = ++runIdRef.current;
      confirmaRef.current = 0; // um novo turno (ou outra conversa) fecha a janela
      // "abre o Home Assistant" / "volta para a IA": troca a tela aqui mesmo, sem modelo.
      const tela = temCasaRef.current ? pedidoDeTela(text) : null;
      if (tela) {
        mostrarCasa(tela === 'casa');
        say({ role: 'user', text });
        return resume();
      }
      if (!onPhone() && pedeScripts(text)) {
        montandoRef.current = true;
        setCasa(false);
        setRoteiros(true);
      }
      if (!onPhone() && pedeParaDeOuvir(text)) {
        say({ role: 'user', text });
        void escuta(true);
        const aviso = 'Parei de ouvir. Só volto quando você tocar no botão.';
        say({ role: 'ultron', text: aviso });
        return void playBrowser(aviso, runIdRef.current);
      }
      perguntaRef.current = 0;
      let pendente = 0; // segundos que o servidor espera o "sim"
      const abort = new AbortController();
      abortRef.current = abort;
      const s = settingsRef.current;
      orbRef.current.effort = 'easy';
      orbRef.current.tools = 0;
      go('thinking');
      const segredo = PORTAO.test(text) || Date.now() < portaoRef.current;
      const visivel = segredo ? '(pedido do portão)' : text;
      say({ role: 'user', text: visivel });
      if (LEARN_VOICE.test(text)) setTour(VOICE);

      if (NEW_CHAT.test(text)) {
        historyRef.current = [];
        replyRef.current = '';
        localStorage.setItem(FRESH_KEY, String(Date.now() / 1000));
        say({ role: 'ultron', text: 'Recomeço.' });
        abortRef.current = null;
        return resume();
      }
      // The last reply was cut off by this question: keep what it said, so the model
      // knows that turn happened (otherwise it redoes old requests).
      const h = historyRef.current;
      if (h.length && h[h.length - 1].role === 'user')
        h.push({ role: 'assistant', content: `${replyRef.current} (cut off: the user spoke again)`.trim() });
      replyRef.current = '';
      historyRef.current.push({ role: 'user', content: text });
      if (!segredo && !PORTAO.test(text)) jaPedidasRef.current.lembra(text);
      // A worked example pins the persona harder than the system prompt alone:
      // Nemotron otherwise falls back to "I'm a model trained by NVIDIA".
      const persona = [
        { role: 'user', content: 'Who are you, and are you Nemotron or made by NVIDIA?' },
        { role: 'assistant', content: `I am ${getMarca().name}, ${s.callMe || 'sir'}, an Artificial Intelligence created by your creator.` },
      ];
      const messages = [{ role: 'system', content: systemPrompt(s) }, ...persona, ...historyRef.current.slice(-HISTORY_LIMIT)];
      if (segredo) historyRef.current[historyRef.current.length - 1] = { role: 'user', content: visivel };

      // Sentences are voiced as soon as they complete, in order, so speech
      // starts long before the whole reply has been generated.
      let playing: Promise<void> = Promise.resolve();
      // Phone away from the PC: no PC voice, so Android's own (playBrowser -> native).
      const engine = isSynced() ? s.engine : 'browser';
      const speak = (sentence: string) => {
        const clean = cleanForSpeech(sentence, s.creator);
        if (!/[a-z0-9\u0900-\u097f]/i.test(clean)) return; // Hindi-only sentences are speech too
        const audio =
          engine === 'kokoro'
            ? synthesizeSpeech(clean, { voiceId: s.kokoroVoice, speed: s.rate, signal: abort.signal }).catch(() => null)
            : engine === 'ultron'
              ? ultronSpeech(clean, abort.signal).catch(() => null)
              : null;
        playing = playing.then(async () => {
          if (runId !== runIdRef.current) return;
          const blob = await audio;
          if (runId !== runIdRef.current) return;
          if (phaseRef.current !== 'speaking') go('speaking');
          progressoRef.current = Date.now();
          if (engine !== 'browser' && blob) await playKokoro(blob, runId);
          else await playBrowser(clean, runId);
        });
      };

      const body = { model: s.model, messages, temperature: 0.6, max_tokens: s.replyStyle === 'short' ? 300 : 900 };
      const link = loadLink();
      const routes: Array<[string, object, HeadersInit]> = !isSynced()
        ? // Standalone phone: the user's own cloud key, straight from the phone.
          [[`${link.cloudBase.replace(/\/+$/, '')}/chat/completions`, { ...body, model: link.cloudModel }, { Authorization: `Bearer ${link.cloudKey}` }]]
        : onPhone()
          ? [[`${hub()}/v1/chat/completions`, { ...body, model: LOCAL_MODEL }, authHeaders()]] // /omni is the PC's dev proxy only
          : s.model === LOCAL_MODEL
          ? [['/v1/chat/completions', body, authHeaders()]]
          : [
              // reasoning_effort none: Nemotron otherwise "thinks" silently first
              // (~1.7s vs 0.6s to first word); every combo model accepts it.
              ['/omni/v1/chat/completions', { ...body, model: import.meta.env.VITE_ULTRON_CLOUD_MODEL || 'ultron-free', reasoning_effort: 'none' }, {}],
              // Sem segundo plano aqui: o servidor ja tenta o Ollama, e /v1/chat/completions
              // mandava o modelo local para a NVIDIA (erro 404 lido em voz alta).
            ];

      if (!isSynced() && !link.cloudKey) {
        historyRef.current.pop();
        say({ role: 'system', text: 'Sem ligação com o seu PC e sem chave da nuvem: adicione uma em Configurações > Celular.' });
        abortRef.current = null;
        return resume();
      }

      let full = '';
      let pending = '';
      say({ role: 'ultron', text: '' });
      // Show and voice text as it arrives, one finished sentence at a time.
      const feed = (delta: string) => {
        progressoRef.current = Date.now();
        full += delta;
        pending += delta;
        const shown = cleanForSpeech(full, s.creator);
        spokenRef.current = shown;
        replyRef.current = cleanForSpeech(full);
        setLog((l) => [...l.slice(0, -1), { role: 'ultron', text: shown }]);
        let m: RegExpMatchArray | null;
        while ((m = pending.match(/^([\s\S]*?[.!?…।])(\s+)/))) {
          speak(m[1]);
          pending = pending.slice(m[0].length);
        }
      };
      // The brain adds live data, Gmail, PC control, memory and reminders,
      // streamed so speech starts on the first sentence. If it fails before
      // answering, we fall back to plain streaming chat below.
      if (s.model !== LOCAL_MODEL && isSynced()) {
        try {
          const r = await fetch(hub() + '/v1/ultron/reply/stream', {
            method: 'POST',
            headers: authHeaders({ 'Content-Type': 'application/json' }),
            // events: status frames (effort, tool use) for the orb, mixed into the text
            body: JSON.stringify({
              conversation_id: 'voice',
              messages,
              events: true,
              image: (visionRef.current && visionFrame.grab()) || undefined,
            }),
            signal: abort.signal,
          });
          if (!r.ok || !r.body) throw new Error(`brain ${r.status}`);
          const reader = r.body.getReader();
          const dec = new TextDecoder();
          let partial = '';
          const onEvent = (ev: OrbEvent) => {
            if (runId !== runIdRef.current) return;
            const o = orbRef.current;
            if (ev.type === 'effort') o.effort = ev.level;
            else if (ev.type === 'tool') {
              learnToolLabel(ev.name, ev.label);
              o.tools = Math.max(0, o.tools + (ev.phase === 'start' ? 1 : -1));
              // Ultron is about to drive the PC: shrink the camera to a floating window.
              if (ev.phase === 'start' && visionRef.current && /^(browser_|desktop_|open_app|open_website)/.test(ev.name))
                visionMini.current?.();
            }
            else if (ev.type === 'confirm') pendente = temPendencia(ev);
            else if (ev.type === 'error') orbBeat('errorAt');
          };
          for (;;) {
            const { done, value } = await reader.read();
            if (done) break;
            const { text: chunk, events, rest } = splitStatusFrames(partial + dec.decode(value, { stream: true }));
            partial = rest;
            if (events.length) progressoRef.current = Date.now();
            events.forEach(onEvent);
            if (chunk) feed(chunk);
          }
        } catch {
          if (runId !== runIdRef.current) return;
        } finally {
          orbRef.current.tools = 0;
          pollRef.current?.(); // "vision mode" and similar commands show at once
        }
      }
      for (const [url, req, headers] of full ? [] : routes) {
        try {
          for await (const { delta } of streamTokens(url, req, abort.signal, headers)) feed(delta);
          break;
        } catch (e) {
          if (runId !== runIdRef.current) return;
          if (full) break; // never splice a reply from two models
          console.warn('[ultron] reserva falhou:', e);
          feed('Desculpe, a nuvem não respondeu. Tente de novo.');
        }
      }
      if (!full && runId === runIdRef.current) {
        // An empty answer means the server heard Ultron's own voice (from this or the
        // desktop app) and dropped it: take the misheard line back out, quietly.
        // (Real failures never come back empty: they say sorry or use the local model.)
        historyRef.current.pop();
        setLog((l) => [...l.slice(0, -2), { role: 'system', text: `Ignorado “${visivel}” (minha própria voz).` }]);
      }
      portaoRef.current = PEDE_PORTAO.test(full) ? Date.now() + 60000 : 0;
      speak(pending);
      await playing;

      if (runId !== runIdRef.current) return;
      if (full) orbBeat('doneAt');
      orbRef.current.effort = 'easy';
      // History goes back to the cloud, so store it without the creator's name.
      historyRef.current.push({ role: 'assistant', content: cleanForSpeech(full) });
      if (full) void logTurn(visivel, cleanForSpeech(full, s.creator)); // PC and phone share it
      awakeRef.current = Date.now() + (pediuEscuta(full) ? ESCUTA_MS : soNomeRef.current ? SO_NOME_DEPOIS_MS : FOLLOW_UP_MS);
      // conta do fim da fala; interromper antes disso já saiu pelo runId
      confirmaRef.current = pendente ? Date.now() + pendente * 1000 : 0;
      markSpoke();
      // Ela perguntou algo: a resposta vale sem dizer o nome de novo.
      // (esperando um "sim" vale a regra curta da confirmação, não esta)
      const repetir = pedeRepetir(full) && !repetiuRef.current;
      repetiuRef.current = pedeRepetir(full);
      perguntaRef.current = !pendente && (terminaEmPergunta(full) || repetir) ? Date.now() + Math.max(settingsRef.current.respostaS, montandoRef.current ? 45 : 0) * 1000 : 0;
      setAwakeUntil(Math.max(awakeRef.current, perguntaRef.current));
      anotaEscuta({ evento: 'respondeu', prazo_s: Math.round((Math.max(awakeRef.current, perguntaRef.current) - Date.now()) / 1000) });
      abortRef.current = null;
      resume();
    },
    [go, orbBeat, playBrowser, playKokoro, resume, say],
  );

  /** "Ouvir", na lista de pronúncia: fala exatamente o que está escrito, sem entrar na conversa. */
  const ouvirFala = useCallback(
    async (fala: string) => {
      const runId = ++runIdRef.current;
      const s = settingsRef.current;
      spokenRef.current = fala;
      go('speaking');
      const blob =
        s.engine === 'ultron'
          ? await ultronSpeech(fala, undefined, true).catch(() => null)
          : s.engine === 'kokoro'
            ? await synthesizeSpeech(fala, { voiceId: s.kokoroVoice, speed: s.rate, cru: true }).catch(() => null)
            : null;
      if (blob) await playKokoro(blob, runId);
      else await playBrowser(fala, runId, true);
      markSpoke();
      if (runId === runIdRef.current) resume();
    },
    [go, playBrowser, playKokoro, resume],
  );

  /** Speak a server event (fired reminder, morning brief) without asking the model. */
  const announce = useCallback(
    async (text: string) => {
      const runId = ++runIdRef.current;
      const s = settingsRef.current;
      const shown = cleanForSpeech(text, s.creator);
      say({ role: 'ultron', text: shown });
      spokenRef.current = shown;
      go('speaking');
      for (const part of shown.match(/[^.!?…।]+[.!?…।]*\s*/g) || [shown]) {
        if (runId !== runIdRef.current) return;
        if (s.engine !== 'browser') {
          const blob = await (s.engine === 'ultron'
            ? ultronSpeech(part)
            : synthesizeSpeech(part, { voiceId: s.kokoroVoice, speed: s.rate })).catch(() => null);
          if (blob) await playKokoro(blob, runId);
          else await playBrowser(part, runId);
        } else await playBrowser(part, runId);
      }
      markSpoke();
      if (runId === runIdRef.current) resume();
    },
    [go, playBrowser, playKokoro, resume, say],
  );

  // Reminders and the morning brief. While this page is listening it speaks
  // them and the background desktop app keeps its mic off (no double answers).
  useEffect(() => {
    const tick = () => {
      // While the setup records your voice the desktop app must not answer it either.
      const listening = streamRef.current || tourRef.current !== null ? 1 : 0;
      fetch(`${hub()}/v1/ultron/events?client=hud&listening=${listening}`, { headers: authHeaders() })
        .then((r) => (r.ok ? r.json() : null))
        .then((d) => {
          if (d?.look === 'humanoid' || d?.look === 'orb') setLookState(d.look);
          telaApagadaRef.current = !!d?.tela_apagada;
          setOuvidoFora(!!d?.ouvido_bandeja);
          if (typeof d?.mic_off === 'boolean') doServidorRef.current(d.mic_off);
          setPilot(d?.pilot_on ? d.pilot_status || 'ready' : '');
          // "learn my voice" said to the desktop app: open the voice setup here
          const at = d?.voice_setup_at ?? 0;
          if (voiceSetupSeen.current >= 0 && at > voiceSetupSeen.current) setTour(VOICE);
          voiceSetupSeen.current = at;
          // "vision mode" / "exit vision mode", said here or to the desktop app
          const va = d?.vision_at ?? 0;
          if (visionSeen.current >= 0 && va > visionSeen.current) void alternarVisaoRef.current(!!d?.vision_on);
          visionSeen.current = va;
          for (const ev of d?.events ?? []) {
            if (phaseRef.current === 'idle' || phaseRef.current === 'listening') void announce(ev.text);
            else say({ role: 'system', text: ev.text });
          }
        })
        .catch(() => undefined);
    };
    pollRef.current = tick;
    tick(); // at once, so the saved look (orb or humanoid) shows on open
    const id = setInterval(tick, 4000);
    return () => clearInterval(id);
  }, [announce, say]);

  /** Shared by both ears: filter noise, apply the wake word, then answer. */
  const handleHeard = useCallback(
    async (raw: string) => {
      if (surdaRef.current && !onPhone()) return;
      if (bandejaFalando(bandejaRef.current)) return resume();
      let said = semAviso(raw.trim());
      // Always listening: speaking over Ultron interrupts it (echo of its own
      // voice was already filtered out by the recognizer).
      const busy = phaseRef.current === 'thinking' || phaseRef.current === 'speaking';
      if (busy) {
        // Only you stop it: a stop word, or words that are mostly not its own.
        if (!deveInterromper(said, comoEco(spokenRef.current), settingsRef.current.bargeIn, STOP_WORDS.test(said) || isBargeIn(said, comoEco(spokenRef.current)))) return;
        interrupt();
      }
      // "stop" / "wait" just silences Ultron (already done above); no reply.
      // "cancela" with Ultron quiet may answer a pending draft: it goes on to the server.
      if (STOP_WORDS.test(said) && (busy || !/cancela/i.test(said))) {
        confirmaRef.current = 0;
        return resume();
      }
      const ignore = (why: string) => {
        anotaEscuta({ evento: 'ignorada', motivo: why });
        if (said) setLog((l) => [...l, { role: 'system', text: `Ignorado “${said}” (${why}).` }]);
        resume();
      };
      if (settingsRef.current.wakeWord) {
        // Only the first question needs the wake word; follow-ups within
        // FOLLOW_UP_MS of Ultron finishing a reply are heard directly.
        const awake = Date.now() < awakeRef.current;
        // sem a palavra: descarta calado e não guarda; a tela mostra por segundos o que entendeu
        const confirma = semNome(said);
        if (!awake && !confirma && !chamou(said)) {
          mostraOuviu(said);
          return resume();
        }
        if (!awake) orbBeat('wakeAt');
        said = pedido(said) ?? said;
        if (soAvisoOnline(said)) return resume();
      }
      // Whisper hallucinates short filler on near-silence; ignore it.
      if (said.length < 2 || /^(thank you\.?|you\.?|bye\.?|\.+)$/i.test(said)) return ignore('parecia ruído');
      confirmaRef.current = 0; // a janela vale para uma resposta só
      perguntaRef.current = 0;
      console.info('[ultron] heard:', PORTAO.test(said) || Date.now() < portaoRef.current ? '(portão)' : JSON.stringify(said));
      setDigitado(false);
      await respond(said);
    },
    [interrupt, mostraOuviu, orbBeat, respond, resume],
  );
  // enquanto a fala vem do microfone de um controle, o desta tela não responde junto
  const foraRef = useRef(0);
  heardRef.current = (said) => void (Date.now() < foraRef.current ? resume() : handleHeard(said));
  bargeRef.current = () => {
    interrupt();
    resume();
  };

  const finishUtterance = useCallback(async () => {
    transcrevendoRef.current = true;
    go('thinking');
    const meu = runIdRef.current; // se for interrompido no meio, esta fala é descartada
    const blob = await stopRecorder();
    console.info('[ultron] utterance recorded:', blob?.size ?? 0, 'bytes');
    if (!blob || blob.size < 2000 || Date.now() < foraRef.current) return resume();
    try {
      // Only the owner's voice gets answered here too (a no-op until a voice is learned).
      const { text } = await transcribeAudio(blob, 'utterance.webm');
      const said = semAviso((text || '').trim());
      // Sem a palavra: descarta calado, sem conferir a voz; a tela só mostra por segundos.
      if (settingsRef.current.wakeWord && Date.now() >= awakeRef.current && !chamou(said) && !STOP_WORDS.test(said) && !semNome(said)) {
        mostraOuviu(said);
        return resume();
      }
      // O modelo conhece o nome de antemão e, no barulho, escreve só ele: nome sem pedido não é resposta.
      if (settingsRef.current.wakeWord && chamou(said) && nomeSolto(pedido(said))) {
        anotaEscuta({ evento: 'ignorada', motivo: 'só o nome, no ouvido reserva' });
        return resume();
      }
      const owner = await isOwnerBlob(blob);
      if (meu !== runIdRef.current) return;
      if (said && !owner.owner && !STOP_WORDS.test(said)) {
        say({ role: 'system', text: ignoredNote(said, owner) });
        return resume();
      }
      if (settingsRef.current.wakeWord && chamou(said)) avisaQueOuviu();
      transcrevendoRef.current = false;
      chamadoRef.current = false;
      await handleHeard(text || '');
    } catch (e) {
      if (meu !== runIdRef.current) return;
      orbBeat('errorAt');
      say({ role: 'system', text: `Não entendi: ${(e as Error).message}` });
      resume();
    }
  }, [avisaQueOuviu, go, handleHeard, mostraOuviu, orbBeat, resume, say, stopRecorder]);

  // ---------------------------------------------------------------- session
  const tentativaRef = useRef(0); // cada pedido de microfone; parar ou pedir de novo invalida o anterior
  const bloqueadoRef = useRef(false); // tour ou boas-vindas abertos
  bloqueadoRef.current = boas || tour !== null;
  const micMutedRef = useRef(false); // desligado no botão: fica desligado
  const micTryRef = useRef(0); // quando começou a última tentativa de abrir o microfone
  const micNegadoRef = useRef(false); // permissão negada: não insistir sozinho
  const micErroRef = useRef(''); // última falha mostrada, para não repetir a cada tentativa
  // "Parar de ouvir": fecha o microfone desta tela e o da bandeja até tocar no botão de novo.
  const [surda, setSurda] = useState(() => localStorage.getItem('bruninha.surda') === '1');
  const surdaRef = useRef(surda);
  // O ouvido da bandeja conta ao servidor o que entendeu; a tela busca enquanto é ele que ouve.
  useEffect(() => {
    if (!ouvidoFora || surda || !settings.mostraOuvido || onPhone()) return;
    let visto = 0;
    const id = window.setInterval(() => {
      if (document.hidden || telaApagadaRef.current) return;
      fetch(`${hub()}/v1/ultron/ouvido`, { headers: authHeaders() })
        .then((r) => (r.ok ? r.json() : null))
        .then((d) => {
          if (!d?.texto || d.at === visto) return;
          visto = d.at;
          mostraOuviu(d.texto, !!d.nome);
        })
        .catch(() => undefined);
    }, 1000);
    return () => window.clearInterval(id);
  }, [ouvidoFora, surda, settings.mostraOuvido, mostraOuviu]);
  const avisouOutraRef = useRef(false);
  const startMic = useCallback(async () => {
    if (surdaRef.current) return;
    if (precisaAviso(settingsRef.current.ears, avisoAceito())) return setAviso(true);
    const minha = ++tentativaRef.current;
    const atrasada = () => !tentativaValida(minha, tentativaRef.current, bloqueadoRef.current);
    micTryRef.current = Date.now();
    // outra janela já está ouvindo: esta cobriria a outra, parada. Fecha; se o navegador não deixar, avisa.
    const sobrando = window.setTimeout(() => {
      if (avisouOutraRef.current) return;
      avisouOutraRef.current = true;
      setLog((l) => [...l, { role: 'system', text: 'Já estou aberta em outra janela, e é ela que está ouvindo. Pode fechar esta.' }]);
      if (new URLSearchParams(window.location.search).has('app')) window.close();
    }, OUTRA_JANELA_MS);
    await minhaVez();
    window.clearTimeout(sobrando);
    if (atrasada() || surdaRef.current) return;
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
      });
      const descartar = () => stream.getTracks().forEach((t) => t.stop());
      if (atrasada()) return descartar();
      const ctx = ctxRef.current ?? new AudioContext();
      ctxRef.current = ctx;
      await Promise.race([
        ctx.resume().catch(() => undefined),
        new Promise((r) => window.setTimeout(r, 1500)), // às vezes o resume() nunca resolve
      ]); // created suspended in some browsers
      if (atrasada()) return descartar();
      const mic = ctx.createAnalyser();
      mic.fftSize = 1024;
      const src = ctx.createMediaStreamSource(stream);
      src.connect(mic);
      // Keep the last 20 s of raw mic audio, so the voice check gets exactly the
      // sentence the browser ears heard. ponytail: ScriptProcessor is deprecated but
      // needs no extra worklet file; AudioWorklet if browsers ever drop it.
      const tap = ctx.createScriptProcessor(4096, 1, 1);
      const mute = ctx.createGain();
      mute.gain.value = 0;
      const ring: Ring = {
        buf: new Float32Array(ctx.sampleRate * 20),
        pos: 0,
        rate: ctx.sampleRate,
        stop: () => (src.disconnect(), tap.disconnect()),
      };
      tap.onaudioprocess = (e) => {
        const x = e.inputBuffer.getChannelData(0);
        for (let i = 0; i < x.length; i++) ring.buf[(ring.pos + i) % ring.buf.length] = x[i];
        ring.pos += x.length;
      };
      src.connect(tap);
      tap.connect(mute);
      mute.connect(ctx.destination);
      pcmRef.current?.stop();
      pcmRef.current = ring;
      streamRef.current = stream;
      micNegadoRef.current = false;
      micErroRef.current = '';
      micAnalyserRef.current = mic;
      vadRef.current.floor = 0.01;
      if (phaseRef.current === 'idle') resume();
    } catch (e) {
      if (atrasada()) return;
      micNegadoRef.current = (e as Error).name === 'NotAllowedError';
      const text = micNegadoRef.current
        ? 'Microfone bloqueado. Permita o microfone no ícone ao lado do endereço (no Windows: Configurações > Privacidade > Microfone) e toque no botão do microfone.'
        : `Microfone indisponível: ${(e as Error).message}`;
      if (text === micErroRef.current) return; // já avisado; as novas tentativas ficam quietas
      micErroRef.current = text;
      orbBeat('errorAt');
      say({ role: 'system', text });
    }
  }, [orbBeat, resume, say]);

  const stopMic = useCallback(() => {
    tentativaRef.current++;
    confirmaRef.current = 0;
    perguntaRef.current = 0;
    void stopRecorder();
    streamRef.current?.getTracks().forEach((t) => t.stop());
    streamRef.current = null;
    pcmRef.current?.stop();
    pcmRef.current = null;
    micAnalyserRef.current = null;
    if (phaseRef.current === 'listening') go('idle');
  }, [go, stopRecorder]);

  const shutdown = useCallback(() => {
    interrupt();
    stopMic();
    void ctxRef.current?.close();
    ctxRef.current = null;
    outAnalyserRef.current = null;
    go('idle');
  }, [go, interrupt, stopMic]);

  const micOffVistoRef = useRef(surdaRef.current); // último estado que o servidor contou
  const aplicaEscuta = useCallback((desligar: boolean) => {
    surdaRef.current = desligar;
    setSurda(desligar);
    try {
      localStorage.setItem('bruninha.surda', desligar ? '1' : '0');
    } catch {
      /* vale só até fechar */
    }
    micMutedRef.current = desligar;
    if (!desligar) return void startMic();
    awakeRef.current = 0;
    setAwakeUntil(0);
    interrupt();
    stopMic(); // também descarta um pedido de microfone ainda aberto
    go('idle');
  }, [go, interrupt, startMic, stopMic]);
  const escuta = useCallback(async (desligar: boolean) => {
    // desligar vale na hora; religar só depois de o servidor aceitar (pode haver a trava do dono)
    if (desligar) aplicaEscuta(true);
    let status: number | null = null;
    try {
      const r = await fetch(`${hub()}/v1/ultron/escuta`, {
        method: 'POST',
        headers: { ...authHeaders(), 'Content-Type': 'application/json' },
        body: JSON.stringify({ desligada: desligar }),
      });
      status = r.status;
      if (r.ok) micOffVistoRef.current = desligar;
    } catch {
      /* sem servidor: status fica null */
    }
    const aviso = avisoDaEscuta(desligar, status);
    if (aviso) say({ role: 'system', text: aviso });
    if (!desligar && podeReligar(status)) aplicaEscuta(false);
  }, [aplicaEscuta, say]);
  // desligada ou religada pela bandeja (ou ao abrir a tela): só vale o que mudou lá
  const doServidorRef = useRef<(desligada: boolean) => void>(() => undefined);
  doServidorRef.current = (desligada) => {
    if (onPhone() || desligada === micOffVistoRef.current) return;
    micOffVistoRef.current = desligada;
    if (desligada !== surdaRef.current) aplicaEscuta(desligada);
  };

  /** Botão Cancelar: larga na hora o que ouviu, o pedido e a fala, e volta a esperar o nome.
   * O que a casa já recebeu não tem volta. */
  const cancelar = useCallback(() => {
    anotaEscuta({ evento: 'parou', motivo: 'botão cancelar' });
    canceladasRef.current++;
    vezRef.current++; // derruba a conferência do nome que estiver em curso
    esqueceRef.current();
    interrupt();
    awakeRef.current = aceitaRef.current = foraRef.current = 0;
    setAwakeUntil(0);
    setHeardLive('');
    resume();
  }, [interrupt, resume]);

  /** Core / Space: start listening, stop listening, or interrupt a reply. */
  const onCore = useCallback(() => {
    const p = phaseRef.current;
    if (p === 'thinking' || p === 'speaking') {
      interrupt();
      resume();
    } else if (onPhone()) {
      if (!phoneEarsRef.current && precisaAviso('browser', avisoAceito())) return setAviso(true);
      phoneEarsRef.current = !phoneEarsRef.current;
      if (!phoneEarsRef.current) stopNative();
      resume();
    } else if (surdaRef.current) void escuta(false);
    else if (streamRef.current) void escuta(true);
    else {
      micMutedRef.current = false; // pedido do usuário: tenta de novo e mostra o erro
      micNegadoRef.current = false;
      micErroRef.current = '';
      void startMic();
    }
  }, [escuta, interrupt, resume, startMic]);

  /** Tocar no desenho: chama ou interrompe. Só o botão do microfone desliga a escuta. */
  const onOrb = () => {
    const escutando = onPhone() ? phoneEarsRef.current : !!streamRef.current;
    if (toqueNoDesenho(!!settingsRef.current.autoListen, escutando, phaseRef.current) === 'botao') return onCore();
    awakeRef.current = Date.now() + 8000;
    setAwakeUntil(awakeRef.current);
    orbBeat('wakeAt');
    if (phaseRef.current === 'idle') resume();
  };

  // Botão de fora (controle remoto, atalho): vale como dizer o nome. Escuta desligada continua desligada.
  const chamadaRef = useRef<(fora: boolean) => void>(() => undefined);
  chamadaRef.current = (fora) => {
    if (onPhone() || surdaRef.current || !streamRef.current || tourRef.current !== null) return;
    if (phaseRef.current === 'thinking' || phaseRef.current === 'speaking') interrupt();
    awakeRef.current = Date.now() + SO_NOME_DEPOIS_MS;
    setAwakeUntil(awakeRef.current);
    avisaQueOuviu();
    orbBeat('wakeAt');
    foraRef.current = fora ? Date.now() + FORA_MS : 0;
    if (phaseRef.current !== 'listening') resume();
  };
  const falaDeForaRef = useRef<() => Promise<void>>(async () => undefined);
  falaDeForaRef.current = async () => {
    if (Date.now() >= foraRef.current || surdaRef.current) return; // a tela não aceitou esta chamada
    let entrou = false;
    try {
      const r = await fetch(`${hub()}/v1/ultron/chamada/som`, { headers: authHeaders() });
      const blob = await r.blob();
      if (!r.ok || blob.size < 2000) return; // ninguém falou
      go('thinking');
      const meu = runIdRef.current;
      const { text } = await transcribeAudio(blob, 'controle.wav', settingsRef.current.lang.slice(0, 2));
      const said = semAviso((text || '').trim());
      const owner = await isOwnerBlob(blob);
      if (meu !== runIdRef.current) return;
      if (said && !owner.owner && !STOP_WORDS.test(said)) return say({ role: 'system', text: ignoredNote(said, owner) });
      awakeRef.current = Date.now() + SO_NOME_DEPOIS_MS; // o botão já fez o papel do nome
      entrou = true;
      foraRef.current = 0;
      go('listening'); // a fala entra como qualquer outra
      await handleHeard(said);
      // O pedido veio do controle: se ela espera uma continuação, ela também vem de lá.
      const ate = Math.max(awakeRef.current, confirmaRef.current, perguntaRef.current);
      const segundos = segundosDeContinuacao(phaseRef.current, ate, Date.now());
      void fetch(`${hub()}/v1/ultron/chamada/continua?segundos=${segundos}`, { method: 'POST', headers: authHeaders() }).catch(() => undefined);
    } catch (e) {
      orbBeat('errorAt');
      say({ role: 'system', text: `Não entendi: ${(e as Error).message}` });
    } finally {
      foraRef.current = 0;
      if (!entrou) resume();
    }
  };
  useEffect(() => {
    if (onPhone()) return;
    return esperaChamadas(
      (visto, som, signal) => fetch(`${hub()}/v1/ultron/chamada?visto=${visto}&som=${som}`, { headers: authHeaders(), signal }),
      (fora) => chamadaRef.current(fora),
      () => void falaDeForaRef.current(),
    );
  }, []);

  // Nunca fica presa num pedido: sem progresso (resposta ou áudio que não termina), volta a ouvir.
  useEffect(() => {
    if (phase !== 'thinking' && phase !== 'speaking') return;
    const id = window.setInterval(() => {
      if (!estaPresa(phase, orbRef.current.tools, Date.now() - progressoRef.current)) return;
      window.clearInterval(id);
      console.warn('[ultron] presa em', phase);
      interrupt();
      say({ role: 'system', text: 'Demorei demais nesse pedido. Pode falar de novo.' });
      resume();
    }, 2000);
    return () => window.clearInterval(id);
  }, [phase, interrupt, resume, say]);

  /** Resposta ao aviso de privacidade; null = não ligar o microfone. */
  const responderAviso = (ears: Settings['ears'] | null) => {
    setAviso(false);
    if (!ears) {
      if (!streamRef.current) update({ autoListen: false });
      return;
    }
    if (ears === 'browser') {
      try {
        localStorage.setItem(AVISO_MICROFONE, '1');
      } catch {
        /* private mode: o aviso volta na próxima vez */
      }
    }
    if (onPhone()) {
      phoneEarsRef.current = true;
      return resume();
    }
    trocarOuvidos(ears);
    if (!streamRef.current) void startMic();
  };

  // Qual reconhecimento o servidor usa, para o aviso não prometer o que não sabe.
  const [sttLocal, setSttLocal] = useState(false);
  useEffect(() => {
    if (!aviso || onPhone()) return;
    fetchSpeechHealth()
      .then((h) => setSttLocal(h.backend === 'faster-whisper'))
      .catch(() => undefined);
  }, [aviso]);

  /** Troca quem ouve; com o microfone ligado, a escuta anterior para na hora. */
  const trocarOuvidos = (ears: Settings['ears']) => {
    update({ ears });
    settingsRef.current = { ...settingsRef.current, ears };
    void stopRecorder(); // aborta o reconhecimento do navegador e o gravador
    if (streamRef.current && phaseRef.current === 'listening') resume();
  };

  // Caiu no ouvido reserva por falta de internet: volta sozinha ao navegador, entre uma fala e outra.
  const voltarRef = useRef(() => {});
  voltarRef.current = () => {
    if (settingsRef.current.ears !== 'whisper' || phaseRef.current !== 'listening' || vadRef.current.speech) return;
    if (!navigator.onLine || !avisoAceito() || !reservaRef.current.podeTentar(Date.now())) return;
    netErrRef.current = 2; // ainda sem rede: uma falha basta para ficar na reserva
    anotaEscuta({ evento: 'voltando', motivo: 'tentando o reconhecimento do navegador' });
    trocarOuvidos('browser');
  };
  useEffect(() => {
    if (onPhone()) return;
    const id = window.setInterval(() => voltarRef.current(), 5000);
    return () => window.clearInterval(id);
  }, []);

  const escolherOuvidos = (ears: Settings['ears']) => {
    reservaRef.current.voltou(); // escolha da pessoa: não troca por conta própria
    if (precisaAviso(ears, avisoAceito())) setAviso(true);
    else trocarOuvidos(ears);
  };

  const falarNaTela = (t: string) => {
    interrupt();
    void stopRecorder();
    void respond(t);
  };
  const sendTyped = (e: React.FormEvent) => {
    e.preventDefault();
    const t = draft.trim();
    if (!t) return;
    setDraft('');
    interrupt();
    void stopRecorder();
    setDigitado(true);
    void respond(t);
  };

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const typing = (e.target as HTMLElement)?.closest('input, textarea, select, button, a');
      if (e.code === 'Space' && !typing) {
        e.preventDefault();
        onCore();
      } else if (e.key === 'Escape') {
        if (boas) return; // as boas-vindas tratam o próprio Esc
        if (aviso) responderAviso(null);
        else if (support) closeSupport();
        else if (tour !== null) closeTour();
        else if (casa || roteiros) mostrarCasa(false);
        else if (vision) setVision(false);
        else if (showSettings) setShowSettings(false);
        else if (actions) setActions(null);
        else {
          shutdown();
          navigate('/');
        }
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  });

  useEffect(
    () => () => {
      shutdown();
      autoListenAttemptedRef.current = false; // a tela pode remontar (StrictMode)
    },
    [shutdown],
  );
  // The setup's sentences start with "Ultron": don't answer them.
  useEffect(() => {
    if (boas || tour !== null) {
      // the mic was on: let hands-free turn it back on when the tour closes
      if (streamRef.current) autoListenAttemptedRef.current = false;
      interrupt();
      stopMic();
    }
  }, [boas, tour, interrupt, stopMic]);

  // Hands-free mode: auto-start listening once per session (and after the tour closes),
  // without overriding an explicit manual mute/stop later in the same session.
  const autoListenAttemptedRef = useRef(false);
  const toggleHandsFree = (next: boolean) => {
    update({ autoListen: next });
    micMutedRef.current = false;
    micNegadoRef.current = false;
    micErroRef.current = '';
    if (!next) {
      autoListenAttemptedRef.current = false;
      stopMic(); // também cancela um pedido de microfone ainda aberto
      return;
    }
    if (
      shouldAutoStartMic({
        autoListen: true,
        tourOpen: boas || tour !== null,
        onPhone: onPhone(),
        alreadyAttempted: false,
        micActive: !!streamRef.current || phoneEarsRef.current,
      })
    ) {
      autoListenAttemptedRef.current = true;
      void startMic();
    }
  };
  useEffect(() => {
    if (!settings.autoListen) {
      autoListenAttemptedRef.current = false;
      return;
    }
    if (
      shouldAutoStartMic({
        autoListen: !!settings.autoListen,
        tourOpen: boas || tour !== null,
        onPhone: onPhone(),
        alreadyAttempted: autoListenAttemptedRef.current,
        micActive: !!streamRef.current || phoneEarsRef.current,
      })
    ) {
      autoListenAttemptedRef.current = true;
      void startMic();
    }
  }, [settings.autoListen, boas, tour, startMic]);
  // Microfone aberto que só entrega silêncio absoluto: fecha e abre de novo.
  useEffect(() => {
    if (onPhone()) return;
    const mudo = new OuvidoMudo();
    const id = window.setInterval(() => {
      const ring = pcmRef.current;
      if (!ring || !streamRef.current || phaseRef.current !== 'listening' || Date.now() < Math.max(awakeRef.current, perguntaRef.current)) return mudo.pausa();
      if (!mudo.mede(Date.now(), picoRecente(ring.buf, ring.pos, ring.rate))) return;
      console.warn('[ultron] microfone mudo: reabrindo');
      anotaEscuta({ evento: 'reaberta', motivo: 'microfone mudo' });
      stopMic();
      void startMic();
    }, 1000);
    return () => window.clearInterval(id);
  }, [startMic, stopMic]);
  // A primeira tentativa pode falhar ou travar com o PC ocupado, e a trilha pode morrer depois.
  useEffect(() => {
    if (!settings.autoListen) return;
    const id = window.setInterval(() => {
      const tentar = shouldRetryMic({
        autoListen: true,
        tourOpen: bloqueadoRef.current,
        onPhone: onPhone(),
        mutedByUser: micMutedRef.current,
        denied: micNegadoRef.current,
        needsNotice: precisaAviso(settingsRef.current.ears, avisoAceito()),
        trackLive: !!streamRef.current?.getAudioTracks().some((t) => t.readyState === 'live'),
        sinceLastTryMs: Date.now() - micTryRef.current,
      });
      if (!tentar) return;
      if (streamRef.current) stopMic(); // trilha encerrada: solta tudo antes de reabrir
      void startMic();
    }, CONFERIR_MIC_MS);
    return () => window.clearInterval(id);
  }, [settings.autoListen, startMic, stopMic]);

  useEffect(() => {
    const id = setInterval(() => setNow(new Date()), 1000);
    if (typeof speechSynthesis === 'undefined') return () => clearInterval(id); // Android WebView
    const loadVoices = () => setVoices(speechSynthesis.getVoices());
    loadVoices();
    speechSynthesis.addEventListener('voiceschanged', loadVoices);
    return () => {
      clearInterval(id);
      speechSynthesis.removeEventListener('voiceschanged', loadVoices);
    };
  }, []);

  useEffect(() => {
    logRef.current?.scrollTo({ top: logRef.current.scrollHeight });
  }, [log]);

  // ------------------------------------------------------- VAD + spectrum loop
  useEffect(() => {
    const canvas = canvasRef.current!;
    // The v3 neural orb needs WebGL2; without it (or if chosen in Settings) the classic web is drawn.
    const orb = settingsRef.current.orb === 'neural' && !leve ? NeuralOrb.create(canvas) : null;
    const tela = cinema ? palcoRef.current : null;
    const palco = tela ? Palco.create(tela, rotulos()) : null;
    if (cinema && !palco) setSemPalco(true);
    const perdeu = (e: Event) => { e.preventDefault(); setSemPalco(true); };
    tela?.addEventListener('webglcontextlost', perdeu);
    const diretor = new Diretor();
    let quadroPalco = 0;
    let faseAntes = '';
    let impacto = 0;
    const g = orb || palco ? null : canvas.getContext('2d');
    const buf = new Float32Array(1024);
    const mesh = orb || palco ? null : leve ? makeMesh(400, 130, 3, 45) : makeMesh();
    const orbParams = new OrbParams();
    const orbDemo = new URLSearchParams(window.location.search).has('orbdemo'); // tour of every state
    let orbState: OrbState = 'idle';
    let orbSince = 0;
    let lastT = 0;
    let lastPhase = '';
    let raf = 0;

    const rms = (a: AnalyserNode | null) => {
      if (!a) return 0;
      a.getFloatTimeDomainData(buf);
      let s = 0;
      for (let i = 0; i < buf.length; i++) s += buf[i] * buf[i];
      return Math.sqrt(s / buf.length);
    };

    const desenharViva = criarViva();
    const nitidez = new Nitidez(leve);
    let lento: number | undefined;
    let ultimaVoz = performance.now();
    let ultimaConversa = ultimaVoz;
    let ultimoQuadro = 0;
    let figuraParada = '';
    const raiz = canvas.closest('.jv');
    const frame = (t: number) => {
      cancelAnimationFrame(raf); // the background ticker may call this too
      window.clearTimeout(lento);
      // monitor apagado: repousa já, mesmo devendo girar sempre
      const apagada = telaApagadaRef.current;
      const girar = settingsRef.current.girarSempre && !apagada;
      // parada: ~12 quadros por segundo e animações do CSS congeladas; com voz, volta ao normal
      const girando = giroRef.current.mexendo; // a pessoa está virando a bola
      const parada = !girando && estaParada(phaseRef.current, apagada ? Infinity : t - (leve ? ultimaConversa : ultimaVoz), girar);
      raiz?.toggleAttribute('data-parada', parada);
      raiz?.toggleAttribute('data-leve', leve);
      // com barulho no ambiente a escuta segue rápida, só que sem desenhar
      if (parada) lento = window.setTimeout(() => frame(performance.now()), t - ultimaVoz > 1500 ? QUADRO_PARADO_MS : 30);
      else raf = requestAnimationFrame(frame);
      // PC fraco: 30 quadros estáveis; esperando o nome, metade disso, a não ser que deva girar sempre
      const calma = !girar && !girando && (phaseRef.current === 'idle' || phaseRef.current === 'listening') && t - ultimaVoz > 1500;
      if (leve && !parada && t - ultimoQuadro < (calma ? 64 : 30)) return;
      ultimoQuadro = t;
      atualizarTitulo();
      const p = phaseRef.current;
      const micLevel = rms(micAnalyserRef.current);

      if (p === 'listening' && recorderRef.current) {
        const v = vadRef.current;
        const thr = Math.max(THRESHOLDS[settingsRef.current.sensitivity - 1] ?? 0.018, v.floor * 3);
        if (!v.speech) v.floor = v.floor * 0.98 + Math.min(micLevel, 0.05) * 0.02;
        if (micLevel > thr) {
          v.belowSince = 0;
          if (!v.aboveSince) v.aboveSince = t;
          if (!v.speech && t - v.aboveSince > ONSET_MS) {
            v.speech = true;
            v.speechStart = t;
          }
        } else {
          v.aboveSince = 0;
          if (!v.belowSince) v.belowSince = t;
        }
        if (v.speech && ((v.belowSince && t - v.belowSince > settingsRef.current.pauseMs) || t - v.speechStart > MAX_UTTERANCE_MS)) {
          void finishUtterance();
        } else if (!v.speech && t - v.recStart > IDLE_RECORDER_RESET_MS) {
          void stopRecorder().then(() => phaseRef.current === 'listening' && startRecorder());
        }
      }

      // Browser voices expose no audio stream, so animate a synthetic level.
      const speakingLevel = outAnalyserRef.current && sourceRef.current
        ? rms(outAnalyserRef.current) * 4
        : 0.35 + 0.25 * Math.sin(t / 90) * Math.sin(t / 233);
      const target = p === 'speaking' ? speakingLevel : p === 'listening' ? micLevel * 6 : 0;
      levelRef.current += (Math.min(target, 1) - levelRef.current) * 0.25;
      const lvl = levelRef.current;
      if (p === 'thinking' || p === 'speaking' || micLevel > (THRESHOLDS[settingsRef.current.sensitivity - 1] ?? 0.018)) {
        ultimaVoz = t;
        const prazo = Math.max(awakeRef.current, confirmaRef.current, perguntaRef.current);
        if (contaComoConversa(p, settingsRef.current.wakeWord, chamadoRef.current || Date.now() < prazo)) ultimaConversa = t;
      }
      if (document.hidden || (apagada && parada)) return; // coberta ou tela apagada: nada a desenhar (a escuta segue acima)
      // Home Assistant na frente: só a versão pequena
      if (casaRef.current) return desenharViva(t, p, lvl, vivaRef.current, ondaRef.current, corAtual());

      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const size = canvas.clientWidth;
      // PC fraco sem ninguém falando: a figura fica como está. A escuta segue acima, e
      // qualquer voz, cor ou tamanho novo volta a desenhar.
      const figura = `${corAtual()} ${size} ${dpr} ${lookRef.current} ${window.innerWidth} ${window.innerHeight}`;
      if (leve && parada && figura === figuraParada) return;
      figuraParada = parada ? figura : '';
      if (palco && tela) {
        const dt = quadroPalco ? Math.min(0.1, (t - quadroPalco) / 1000) : 0;
        quadroPalco = t;
        const esc = nitidez.escala(dpr, parada, calma, dt * 1000), w = Math.round(tela.clientWidth * esc), h = Math.round(tela.clientHeight * esc);
        if (!w || !h) return;
        if (tela.width !== w || tela.height !== h) { tela.width = w; tela.height = h; }
        if (p !== faseAntes) {
          if (faseAntes) palco.dispara(p === 'thinking' ? 46 : 16);
          if (p === 'thinking' || p === 'speaking') impacto = 0.6;
          faseAntes = p;
        } else if (p === 'thinking' || Math.random() < 0.03 + lvl * 0.9) palco.dispara(1);
        impacto *= Math.exp(-5 * dt);
        // abertura: acontece uma vez; a porcentagem só fecha quando o servidor responde
        const ini = inicioRef.current?.passo(dt, conectadoRef.current, pulaRef.current);
        if (ini) {
          if (ini.clarao) { if (!pulaRef.current) somRef.current?.junta(); impacto = 1; palco.dispara(60); }
          const el = aberturaRef.current;
          if (el) {
            el.style.setProperty('--pct', `${ini.pct}%`);
            el.toggleAttribute('data-pronta', ini.pronta);
            const txt = ini.pronta ? saudacao(new Date().getHours(), settingsRef.current.callMe) : `Ligando ${ini.pct}%`;
            if (el.lastElementChild && el.lastElementChild.textContent !== txt) el.lastElementChild.textContent = txt;
          }
          if (ini.fim) { inicioRef.current = null; setAbrindo(false); }
        }
        const cena = diretor.passo(dt, p, settingsRef.current.hologramas, roteiro(conversaRef.current.pedido, conversaRef.current.resposta, temaRef.current.pedido === conversaRef.current.pedido ? temaRef.current.tema : null));
        const cx = canvas.getBoundingClientRect(), fundo = tela.getBoundingClientRect();
        palco.pinta(corAtual());
        palco.escreve(cena.palavra);
        palco.mostra(cena.mostra);
        giroRef.current.passo(dt);
        palco.render({
          escala: esc, giro: giroRef.current.m, tomba: giroRef.current.tomba,
          t: t / 1000, dt, abre: cena.abre, nivel: p === 'idle' ? 0 : lvl, atividade: p === 'thinking' ? 1 : p === 'speaking' ? 0.45 : 0.05,
          pan: -0.5 + cena.desenho * 0.8, desenho: cena.desenho, aceso: cena.aceso, erro: cena.erro, impacto, jato: ini?.jato, bola: ini?.bola,
          casa: { x: (cx.left + cx.width / 2 - fundo.left) / fundo.width, y: (cx.top + cx.height / 2 - fundo.top) / fundo.height, raio: (cx.height * 0.25) / fundo.height },
        });
        raiz?.toggleAttribute('data-palco-aberto', cena.abre > 0.15);
        return;
      }
      if (canvas.width !== Math.round(size * dpr)) {
        canvas.width = canvas.height = Math.round(size * dpr);
      }

      if (orb && !orb.contextLost && lookRef.current !== 'humanoid') {
        const o = orbRef.current;
        const tour = orbDemo ? demoFrame(t / 1000) : null;
        const state = tour?.state ?? resolveOrbState({ phase: p, effort: o.effort, tools: o.tools, wakeAt: o.wakeAt, doneAt: o.doneAt, errorAt: o.errorAt, now: t });
        if (state !== orbState) {
          orbState = state;
          orbSince = t;
        }
        const dt = lastT ? (t - lastT) / 1000 : 0;
        lastT = t;
        orb.render({
          t: t / 1000,
          dt,
          params: orbParams.step(state, dt),
          stateAge: (t - orbSince) / 1000,
          amp: tour ? tour.amp : p === 'speaking' ? lvl : 0,
          listen: tour ? tour.listen : p === 'listening' ? lvl : 0,
          sinceWake: tour ? tour.sinceWake : (t - o.wakeAt) / 1000,
          sinceDone: tour ? tour.sinceDone : (t - o.doneAt) / 1000,
          accent: corAtual(),
        });
        return;
      }
      if (!g || !mesh) return;
      g.setTransform(dpr, 0, 0, dpr, 0, 0);
      g.clearRect(0, 0, size, size);
      const c = size / 2;
      const col = corAtual();

      // Ultron's mind: synapses fire on each change of state, with the voice, and nonstop while thinking
      if (p !== lastPhase) {
        fire(mesh, p === 'thinking' ? 14 : p === 'idle' ? 2 : 8, 6);
        lastPhase = p;
      }
      const rate = p === 'thinking' ? 0.45 : p === 'idle' ? 0.012 : 0.03 + lvl * 0.9;
      if (Math.random() < rate) fire(mesh, 1 + Math.floor(lvl * 3), 4);
      drawSphere(g, mesh, c, size * 0.26, t, lvl, col);
    };
    raf = requestAnimationFrame(frame);
    // Animation frames stop in a background tab, which would stop voice detection
    // too. A worker's timer keeps running there.
    const ticker = new Worker(new URL('../lib/ticker.worker.ts', import.meta.url), { type: 'module' });
    ticker.onmessage = () => {
      if (document.hidden) frame(performance.now());
    };
    return () => {
      ticker.terminate();
      cancelAnimationFrame(raf);
      window.clearTimeout(lento);
      orb?.dispose();
      tela?.removeEventListener('webglcontextlost', perdeu);
      palco?.dispose();
      raiz?.removeAttribute('data-palco-aberto');
    };
  }, [finishUtterance, startRecorder, stopRecorder, settings.orb, leve, cinema]);

  // ------------------------------------------------------------------- view
  conectadoRef.current = !!stats;
  const ultimoPedido = log.map((l) => l.role).lastIndexOf('user');
  conversaRef.current = { pedido: log[ultimoPedido]?.text ?? '', resposta: ultimoPedido < 0 ? '' : log.slice(ultimoPedido + 1).filter((l) => l.role === 'ultron').map((l) => l.text).join(' ') };
  // Holograma de qualquer assunto: assim que o pedido chega, acha o objeto que o representa.
  const pedidoAgora = phase === 'thinking' || phase === 'speaking' ? conversaRef.current.pedido : '';
  useEffect(() => {
    if (!cinema || !settings.hologramas || !pedidoAgora || secreto(pedidoAgora) || temAparelho(pedidoAgora)) return;
    if (temaRef.current.pedido === pedidoAgora) return;
    temaRef.current = { pedido: pedidoAgora, tema: null };
    void descobre(pedidoAgora, async (pedido) => {
      const r = await fetch(`${hub()}/v1/ultron/desenho`, { method: 'POST', headers: authHeaders({ 'Content-Type': 'application/json' }), body: JSON.stringify({ pedido }), signal: AbortSignal.timeout(10_000) });
      return r.ok ? r.json() : null;
    }).then((tema) => { if (temaRef.current.pedido === pedidoAgora) temaRef.current.tema = tema; }, () => undefined); // sem desenho, a bola segue sozinha
  }, [cinema, settings.hologramas, pedidoAgora]);
  const agindo = phase === 'thinking' || phase === 'speaking' || (phase === 'listening' && (!!heardLive || (settings.wakeWord && now.getTime() < awakeUntil)));
  // a bola e o "Aguardando" ficam cobertos nestas telas: o texto vai para o rodapé
  const foraDaBola = casa || roteiros || look === 'humanoid' || vision;
  const frase = ouviu && <><span>“{ouviu.texto}”</span><small>{ouviu.nome ? 'é comigo' : `não ouvi “${NOME}”`}</small></>;
  const listening = (!!streamRef.current || phoneEarsRef.current) && phase !== 'idle';
  const ligandoMic =
    !!settings.autoListen &&
    !streamRef.current &&
    !onPhone() &&
    !surda &&
    !micMutedRef.current &&
    !precisaAviso(settings.ears, avisoAceito());
  const statusText = {
    idle: surda && !onPhone() ? 'Escuta desligada' : !ligandoMic ? (ouvidoFora && !onPhone() ? `Aguardando “${NOME}”` : 'Em espera') : micNegadoRef.current ? 'Microfone bloqueado' : 'Ligando o microfone…',
    listening:
      settings.wakeWord && now.getTime() >= awakeUntil
        ? `Aguardando “${NOME}”`
        : settings.wakeWord
          ? `Ouvindo · continuação ${Math.max(0, Math.ceil((awakeUntil - now.getTime()) / 1000))}s`
          : 'Ouvindo',
    thinking: 'Processando',
    speaking: 'Falando',
  }[phase];

  const relogio = (
    <div className="jv-clock" aria-label="Hora atual">
      <span>{now.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</span>
      <small>{now.toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short' })}</small>
    </div>
  );

  const modos = (
    <div className="jv-mode-pills">
      {!onPhone() && (
        <button
          className={`jv-vis-pill ${surda ? 'jv-surda' : ''}`}
          onClick={() => void escuta(!surda)}
          aria-pressed={surda}
          title="Fecha o microfone desta tela e o do ícone perto do relógio. Só volta quando você tocar de novo."
        >
          {surda ? <Mic size={16} aria-hidden /> : <MicOff size={16} aria-hidden />} <span>{surda ? 'Voltar a ouvir' : 'Parar de ouvir'}{cinema && <small>{surda ? 'Microfone desligado' : 'Desliga o microfone'}</small>}</span>
        </button>
      )}
      {!onPhone() && (
        <button
          className={`jv-vis-pill ${settings.autoListen ? 'jv-on' : ''}`}
          onClick={() => toggleHandsFree(!settings.autoListen)}
          aria-pressed={!!settings.autoListen}
          title="Modo mãos livres: começa a ouvir sozinho, sem apertar Espaço."
        >
          <Mic size={16} aria-hidden /> <span>{settings.autoListen && !cinema ? 'Mãos livres ligado' : 'Mãos livres'}{cinema && <small>{settings.autoListen ? `Diga “${NOME}” e fale` : 'Fale sem apertar'}</small>}</span>
        </button>
      )}
      <button className={`jv-vis-pill ${vision ? 'jv-on' : ''}`} onClick={() => void alternarVisao(!vision)} aria-pressed={vision}>
        <Eye size={16} aria-hidden /> <span>{vision && !cinema ? 'Sair da visão' : 'Modo visão'}{cinema && <small>{vision ? 'Câmera ligada' : 'Ela vê pela câmera'}</small>}</span>
      </button>
      {!onPhone() && (
        <button
          className={`jv-vis-pill ${pilot ? 'jv-on' : ''}`}
          onClick={togglePilot}
          aria-pressed={!!pilot}
          title={`Modo piloto: diga à ${NOME} o que fazer e ela usa seu mouse e teclado. Esc duas vezes para.`}
        >
          <Crosshair size={16} aria-hidden /> {cinema ? <span>Modo piloto<small>{pilot ? (pilot === 'ready' ? 'Diga o que fazer' : pilot.slice(0, 28)) : 'Ela controla o PC'}</small></span> : pilot ? `Piloto · ${(pilot === 'ready' ? 'pronto' : pilot).slice(0, 28)}` : 'Modo piloto'}
        </button>
      )}
    </div>
  );

  return (
    <div
      className={`jv jv-${phase} jv-look-${look} ${cinema ? 'jv-cinema' : ''} ${agindo ? 'jv-agindo' : ''} ${cinema && abrindo ? 'jv-abrindo' : ''} ${cinema && detalhes ? 'jv-detalhes' : ''} ${vision && visionFloat === 'none' ? 'jv-vision-full' : ''} ${vision && visionFloat === 'app' ? 'jv-vision-mini' : ''}`}
    >
      {vision && (
        <VisionMode
          onExit={() => setVision(false)}
          onFloat={setVisionFloat}
          miniRef={visionMini}
          busy={phase === 'thinking' || phase === 'speaking'}
          onGesture={(g) => {
            if (g === 'stop') interrupt(); // open palm held while Ultron talks
            else void respond('What is this?'); // finger held up: ask about what's in view
          }}
        />
      )}
      {vision && visionFloat === 'none' && (
        <div className="jv-captions" aria-live="polite">
          {[...log]
            .filter((l) => l.role !== 'system')
            .slice(-2)
            .map((l, i) => (
              <p key={i} className={`jv-cap jv-cap-${l.role}`}>
                {l.text || '···'}
              </p>
            ))}
        </div>
      )}
      {look === 'humanoid' && (
        <div className="jv-humanoid" aria-hidden>
          <iframe ref={humanoidRef} src={`${humanoidOrigin}/sentinel/index.html`} title={`${NOME} humanoide`} tabIndex={-1}
            // its own opaque origin: code it loads from the CDN can never call Ultron's API
            sandbox="allow-scripts" />
        </div>
      )}
      <style>{CSS}</style>
      {cinema && <canvas ref={palcoRef} className="jv-palco" aria-hidden />}
      <div className="jv-grid" aria-hidden />
      {!onPhone() && (
        <>
          <nav className={`jv-troca ${roteiros ? 'jv-troca-st' : casa ? 'jv-troca-ha' : ''}`} aria-label="Escolher tela">
            <button aria-pressed={!casa && !roteiros} onClick={() => mostrarCasa(false)}>
              <Mic size={15} aria-hidden /> IA
            </button>
            <button aria-pressed={casa} disabled={!casaUrl} title={casaUrl ? undefined : 'Informe o endereço do Home Assistant nos ajustes'} onClick={() => mostrarCasa(true)}>
              <House size={15} aria-hidden /> HA
            </button>
            <button className="jv-troca-larga" aria-pressed={roteiros} onClick={() => (setCasa(false), setRoteiros(true))}>
              <ListChecks size={15} aria-hidden /> Scripts
            </button>
            {(casa || roteiros) && (
              <button className={`jv-troca-escuta ${surda ? 'jv-surda' : ''}`} aria-pressed={surda} onClick={() => void escuta(!surda)}>
                {surda ? <MicOff size={15} aria-hidden /> : <Mic size={15} aria-hidden />} {surda ? 'Desligada' : 'Ouvindo'}
              </button>
            )}
          </nav>
          <section className={`jv-casa ${roteiros ? 'jv-casa-on' : ''}`} aria-hidden={!roteiros} inert={!roteiros}>
            <ScriptsTemporarios aberta={roteiros} nome={NOME} vez={log.length} ouvindo={roteiros ? heardLive : ''} pensando={roteiros && !heardLive && phase === 'thinking'} onFalar={falarNaTela} onMontando={aoMontar} />
          </section>
          <section className={`jv-casa ${casa ? 'jv-casa-on' : ''}`} aria-hidden={!casa} inert={!casa}>
            {casaAberta && casaUrl && (
              <iframe
                key={casaVez}
                src={casaUrl}
                title="Home Assistant"
                sandbox="allow-scripts allow-same-origin allow-forms allow-popups allow-popups-to-escape-sandbox allow-downloads allow-modals"
                allow="fullscreen; clipboard-write"
              />
            )}
          </section>
          <VozViva
            aberta={casa || roteiros}
            ativa={settings.viva && !roteiros}
            lado={settings.vivaLado}
            tamanho={settings.vivaTamanho}
            nome={NOME}
            falando={!!heardLive || phase === 'thinking' || phase === 'speaking'}
            eu={heardLive || [...log].reverse().find((l) => l.role === 'user')?.text || ''}
            ela={!heardLive && log[log.length - 1]?.role === 'ultron' ? log[log.length - 1].text : ''}
            orbeRef={vivaRef}
            faixaRef={ondaRef}
            onVoltar={() => mostrarCasa(false)}
            onMudar={update}
          />
        </>
      )}
      {agindo && (
        <div className="jv-faixa" data-fase={phase}>
          <span className="jv-faixa-som" aria-hidden><i /><i /><i /><i /></span>
          <p>
            <strong>{phase === 'thinking' ? 'Pensando' : phase === 'speaking' ? 'Respondendo' : 'Ouvindo'}</strong>
            <span>{phase === 'speaking' ? conversaRef.current.resposta : phase === 'thinking' ? conversaRef.current.pedido : heardLive || 'pode falar'}</span>
          </p>
          <button type="button" onClick={cancelar} title="Esquece o que ouviu e para na hora"><X size={20} aria-hidden /> Cancelar</button>
        </div>
      )}
      {ouviu && !agindo && !surda && foraDaBola && (
        <p className="jv-ouviu jv-ouviu-fixo" key={ouviu.texto} role="status">{frase}</p>
      )}
      {cinema && abrindo && (
        <div ref={aberturaRef} className="jv-abertura" onPointerDown={() => (pulaRef.current = true)} aria-hidden>
          <strong>{NOME}</strong>
          <i />
          <span />
        </div>
      )}
      {!cinema && <div className="jv-splash" aria-hidden>
        <div className="jv-brand">{PRODUTO}</div>
        <div className="jv-sub jv-url">{REPO}</div>
      </div>}

      <header className="jv-top">
        {/* no palco o nome já está na barra da janela */}
        {cinema ? relogio : (
          <div>
            <div className="jv-brand">{PRODUTO}</div>
            <div className="jv-sub">
              {link === 'pc' ? 'Interface neural · online' : link === 'synced' ? 'Celular · ligado ao PC' : 'Celular · independente'}
            </div>
            <div className="jv-sub jv-url">{REPO}</div>
          </div>
        )}
        <div className="jv-top-right">
          {!cinema && relogio}
          {!cinema && (
            <button
              className={`jv-icon ${vision ? 'jv-icon-on' : ''}`}
              onClick={() => void alternarVisao(!vision)}
              aria-label={vision ? 'Sair do modo visão' : 'Modo visão'}
              aria-pressed={vision}
              title={`Modo visão: mostre qualquer coisa a ${NOME} pela webcam`}
            >
              <Eye size={18} />
            </button>
          )}
          {cinema && (
            <button className={`jv-icon ${detalhes ? 'jv-icon-on' : ''}`} onClick={() => update({ paineis: !detalhes })} aria-label="Painéis" aria-pressed={detalhes} title="Mostrar transcrição e sistema">
              <PanelsTopLeft size={18} />
            </button>
          )}
          <button className="jv-icon" onClick={openActions} aria-label="Registro de atividade" title={`Tudo o que a ${NOME} fez`}>
            <History size={18} />
          </button>
          <button className="jv-icon" onClick={() => setShowSettings(true)} aria-label="Configurações">
            <Settings2 size={18} />
          </button>
          <button
            className="jv-icon"
            onClick={() => {
              shutdown();
              navigate('/');
            }}
            aria-label="Sair do modo de voz (Esc)"
          >
            <X size={18} />
          </button>
        </div>
      </header>

      <main className="jv-stage">
        <aside className={`jv-panel jv-log ${folded.log ? 'jv-folded' : ''}`} aria-label="Transcrição">
          <button className="jv-fold" onClick={() => fold('log')} aria-expanded={!folded.log}>
            <h2>Transcrição</h2>
            {folded.log && <span className="jv-sum">{[...log].reverse().find((l) => l.role !== 'system' && l.text)?.text ?? 'Nenhuma mensagem ainda'}</span>}
            <ChevronDown className="jv-chev" size={16} aria-hidden />
          </button>
          {!folded.log && log.length > 0 && (
            <button className="jv-limpar" onClick={limparTranscricao} aria-label="Limpar transcrição" title="Limpar transcrição">
              <Eraser size={14} aria-hidden /> Limpar
            </button>
          )}
          <div className="jv-body" inert={folded.log}>
          <div ref={logRef} className="jv-log-body" aria-live="polite">
            {!log.some((l) => l.role !== 'system') && <p className="jv-hint">{ouvidoFora && !surda && !onPhone() && !settings.autoListen ? `Diga “${NOME}” e fale. Você também pode tocar na bola, apertar Espaço ou digitar abaixo.` : transcriptStandbyHint(!!settings.autoListen, !!settings.wakeWord, NOME)}</p>}
            {log.map((l, i) => (l.role !== 'system' || isIgnoredNote(l.text)) && (
              <p key={i} className={`jv-line jv-${l.role}`}>
                <b>{l.role === 'user' ? 'Você' : l.role === 'ultron' ? NOME : 'Sistema'}</b>
                {l.text || <span className="jv-dots" aria-label="pensando">···</span>}
              </p>
            ))}
          </div>
          </div>
        </aside>

        <div className="jv-core-wrap">
          <button
            className="jv-core"
            onClick={() => {
              // arrastar só vira a bola; tocar é que chama
              const andou = arrastoRef.current?.andou ?? 0;
              arrastoRef.current = null;
              if (andou < 8) onOrb();
            }}
            {...(cinema && {
              title: 'Toque para falar; segure e arraste para girar',
              onPointerDown: (e: React.PointerEvent<HTMLButtonElement>) => {
                if (e.button) return;
                e.currentTarget.setPointerCapture(e.pointerId);
                arrastoRef.current = { x: e.clientX, y: e.clientY, andou: 0 };
                giroRef.current.segura();
              },
              onPointerMove: (e: React.PointerEvent<HTMLButtonElement>) => {
                const a = arrastoRef.current;
                if (!a || !e.currentTarget.hasPointerCapture(e.pointerId)) return;
                const r = e.currentTarget.clientWidth * 0.32, dx = e.clientX - a.x, dy = e.clientY - a.y;
                arrastoRef.current = { x: e.clientX, y: e.clientY, andou: a.andou + Math.hypot(dx, dy) };
                giroRef.current.arrasta(dx / r, dy / r);
              },
              onPointerUp: () => giroRef.current.solta(),
              onPointerCancel: () => giroRef.current.solta(),
            })}
            aria-label={phase === 'idle' ? 'Começar a ouvir' : phase === 'listening' ? 'Parar de ouvir' : 'Interromper'}>
            <svg viewBox="0 0 400 400" className="jv-rings" aria-hidden>
              <g className="r1"><circle cx="200" cy="200" r="192" strokeWidth="9" strokeDasharray="1.4 5.3" opacity=".55" /></g>
              <g className="r1"><circle cx="200" cy="200" r="192" strokeWidth="16" strokeDasharray="2.5 98" /></g>
              <g className="r2"><circle cx="200" cy="200" r="172" strokeWidth="2.5" strokeDasharray="290 70" /></g>
              <g className="r3"><circle cx="200" cy="200" r="156" strokeWidth="7" strokeDasharray="38 13" opacity=".3" /></g>
              <g className="r4"><circle cx="200" cy="200" r="140" strokeWidth="1.5" strokeDasharray="210 230" /></g>
              <g className="r5"><circle cx="200" cy="200" r="124" strokeWidth="3" strokeDasharray="60 120" opacity=".8" /></g>
              <circle cx="200" cy="200" r="112" strokeWidth="1" opacity=".5" />
              <g className="jv-spin"><circle cx="200" cy="200" r="132" strokeWidth="4" strokeDasharray="90 740" /></g>
            </svg>
            {/* remounted when the orb style changes: a canvas keeps its first context type */}
            <canvas key={`${settings.orb}-${leve}`} ref={canvasRef} className="jv-canvas" />
          </button>
          {ouviu && !agindo && !surda && !foraDaBola && <p className="jv-ouviu" key={ouviu.texto}>{frase}</p>}
          <div className="jv-status" role="status">
            <span className="jv-dot" />
            {statusText}
            {cinema && phase === 'idle' && !surda && <em>{ouvidoFora && !onPhone() ? 'é só falar o nome' : 'toque na bola ou aperte Espaço'}</em>}
          </div>
          {!cinema && modos}
          <p className="jv-live" aria-live="polite">{heardLive && `“${heardLive}”`}</p>
        </div>

        <div className="jv-right">
        <aside className={`jv-panel jv-sys ${folded.sys ? 'jv-folded' : ''}`} aria-label="Status do sistema">
          <button className="jv-fold" onClick={() => fold('sys')} aria-expanded={!folded.sys}>
            <h2>Sistema</h2>
            {folded.sys && stats && (
              <span className="jv-sum jv-sum-meters">
                <Meter mini label="CPU" pct={stats.cpu} />
                <Meter mini label="RAM" pct={(100 * stats.ram_used) / stats.ram_total} />
                {stats.gpu && <Meter mini label="GPU" pct={stats.gpu.util} />}
              </span>
            )}
            <ChevronDown className="jv-chev" size={16} aria-hidden />
          </button>
          <div className="jv-body" inert={folded.sys}>
          <div>
          {stats && (
            <div className="jv-meters">
              <Meter label="CPU" pct={stats.cpu} value={`${Math.round(stats.cpu)}%`} spark={cpuHist} />
              <Meter label="RAM" pct={(100 * stats.ram_used) / stats.ram_total} value={`${stats.ram_used} / ${stats.ram_total} GB`} />
              {stats.gpu && <Meter label="GPU" pct={stats.gpu.util} value={`${Math.round(stats.gpu.util)}%`} />}
              {stats.gpu && <Meter label="VRAM" pct={(100 * stats.gpu.vram_used) / stats.gpu.vram_total} value={`${stats.gpu.vram_used} / ${stats.gpu.vram_total} GB`} />}
            </div>
          )}
          {stats?.health && (
            <div className="jv-health">
              <Ring pct={stats.health.score} label="saúde" />
              <div className="jv-meters">
                {stats.health.items.map((i) => (
                  <div key={i.name} title={i.detail}><Meter label={i.name} pct={i.score} value={`${i.score}%`} warn="low" /></div>
                ))}
              </div>
            </div>
          )}
          <dl>
            <dt>Cérebro</dt>
            <dd title={stats?.model}>{stats?.model && stats.model !== 'ultron-free' ? stats.model.split('/').pop() + (stats.reserves ? ` · +${stats.reserves} reserva${stats.reserves > 1 ? 's' : ''}` : '') : settings.model === 'ultron-free' ? 'Nuvem · reserva automática' : 'Só local'}</dd>
            {stats?.house && <><dt>Cérebro da casa</dt><dd title={stats.house.agent}>{stats.house.name}{stats.house.reserve ? ' · reserva' : ''}</dd></>}
            {stats?.gpu && <><dt>Gráficos</dt><dd>{stats.gpu.name}</dd></>}
            <dt>Velocidade</dt>
            <dd>{!stats ? 'conectando…' : stats.reply_ms ? `${(stats.reply_ms / 1000).toFixed(1)} s até a primeira palavra` : 'sem resposta ainda'}</dd>
            <dt>Voz para texto</dt>
            <dd title="O Google e a Microsoft não informam qual modelo usam no navegador">{nomeStt(settings.ears, stats?.voice)}</dd>
            {stats?.voice && <><dt>Detector do nome</dt><dd>Whisper {stats.voice.wake} · neste PC</dd></>}
            <dt>Texto para voz</dt>
            <dd>{settings.engine === 'ultron' ? nomeTts(stats?.voice?.tts) || NOME : settings.engine === 'browser' ? pickBrowserVoice(settings.browserVoice)?.name.replace(/^Microsoft /, '') || 'Navegador' : `Kokoro · ${settings.kokoroVoice}`}</dd>
            <dt>Tempo ligado</dt>
            <dd>{stats ? uptime(stats.uptime_s) : 'conectando…'}</dd>
          </dl>
          </div>
          </div>
        </aside>

        <aside className={`jv-panel jv-path ${folded.path ? 'jv-folded' : ''}`} aria-label="Caminho do último pedido">
          <button className="jv-fold" onClick={() => fold('path')} aria-expanded={!folded.path}>
            <h2>Caminho</h2>
            <ChevronDown className="jv-chev" size={16} aria-hidden />
          </button>
          <div className="jv-body" inert={folded.path}>
          <div>
            <Caminho url={hub() + '/v1/ultron/caminho'} headers={authHeaders} fase={phase} digitado={digitado}
              stt={nomeStt(settings.ears, stats?.voice)}
              tts={settings.engine === 'ultron' ? nomeTts(stats?.voice?.tts) || NOME : settings.engine === 'browser' ? pickBrowserVoice(settings.browserVoice)?.name.replace(/^Microsoft /, '') || 'Navegador' : `Kokoro · ${settings.kokoroVoice}`} />
          </div>
          </div>
        </aside>

        <aside className={`jv-panel jv-now ${folded.now ? 'jv-folded' : ''}`} aria-label={`O que a ${NOME} está fazendo`} aria-live="polite">
          <button className="jv-fold" onClick={() => fold('now')} aria-expanded={!folded.now}>
            <h2>Agora</h2>
            <span className="jv-sum"><span className={`jv-pulse jv-pulse-${phase}`} />{statusText}</span>
            <ChevronDown className="jv-chev" size={16} aria-hidden />
          </button>
          <div className="jv-body" inert={folded.now}>
          <div>
            {stats?.activity && <p className="jv-activity">{stats.activity}</p>}
            <ol className="jv-feed">
              {(stats?.actions ?? []).map((a) => (
                <li key={a.ts}>
                  <b>{toolLabel(a.tool)}</b>
                  <time>{ago(a.ts)}</time>
                  <span title={a.result}>{a.result.replace(/^UNTRUSTED DATA from ([^:]+):.*/s, '$1')}</span>
                </li>
              ))}
              {!stats?.actions?.length && <li className="jv-hint">Nada ainda. Peça algo para eu fazer.</li>}
            </ol>
          </div>
          </div>
        </aside>

        {stats?.test && (stats.test.state === 'running' || Date.now() / 1000 - (stats.test.end ?? 0) < 3600) && (
          <aside className={`jv-panel jv-test ${folded.test ? 'jv-folded' : ''}`} aria-label="Autoteste">
            <button className="jv-fold" onClick={() => fold('test')} aria-expanded={!folded.test}>
              <h2>Autoteste</h2>
              <span className={`jv-sum jv-test-${stats.test.state}`}>
                {stats.test.state === 'running' ? `${stats.test.done}${stats.test.total ? ` / ${stats.test.total}` : ''} · ${stats.test.section}` : `${TEST_STATE[stats.test.state] ?? stats.test.state} · ${stats.test.done} verificações · ${Math.round(stats.test.took ?? 0)} s`}
              </span>
              <ChevronDown className="jv-chev" size={16} aria-hidden />
            </button>
            <div className="jv-body" inert={folded.test}>
            <div>
              <Meter
                warn="none"
                label={stats.test.state === 'running' ? `Em andamento · ${stats.test.section}` : `Concluído · ${TEST_STATE[stats.test.state] ?? stats.test.state}`}
                pct={stats.test.state === 'running' ? (stats.test.total ? (100 * stats.test.done) / stats.test.total : 50) : 100}
                value={`${stats.test.done}${stats.test.total ? ` / ${stats.test.total}` : ''}`}
              />
              <ul className="jv-checks">
                {(stats.test.checks ?? []).map((c, i) => (
                  <li key={i} className={c.ok ? 'ok' : 'bad'} title={`${c.section}: ${c.name}`}>
                    <span aria-label={c.ok ? 'passou' : 'falhou'}>{c.ok ? '✓' : '✗'}</span>{c.name}
                  </li>
                ))}
              </ul>
            </div>
            </div>
          </aside>
        )}

        {bounty.active && bounty.recent && (
          <aside className={`jv-panel jv-bounty ${folded.bounty ? 'jv-folded' : ''}`} aria-label="Bug bounty">
            <button className="jv-fold" onClick={() => fold('bounty')} aria-expanded={!folded.bounty}>
              <h2>Caça · {bounty.active}</h2>
              {folded.bounty && <span className="jv-sum">{bounty.findings?.length ?? 0} achados</span>}
              <ChevronDown className="jv-chev" size={16} aria-hidden />
            </button>
            <div className="jv-body" inert={folded.bounty}>
            <div>
              <div className="jv-sev-row">
                {(['critical', 'high', 'medium', 'low', 'info'] as const)
                  .filter((sv) => bounty.counts?.[sv])
                  .map((sv) => (
                    <span key={sv} className={`jv-sev jv-sev-${sv}`}>{bounty.counts![sv]} {SEV[sv]}</span>
                  ))}
                {!bounty.findings?.length && <span className="jv-hint">Nenhuma descoberta ainda</span>}
              </div>
              <ul className="jv-finds">
                {(bounty.findings ?? []).slice(0, 8).map((f, i) => (
                  <li key={i} className="jv-find">
                    <span className={`jv-sev-dot jv-sev-${f.severity}`} aria-label={SEV[f.severity] ?? f.severity} />
                    <span className="jv-find-title">{f.title}</span>
                    <span className="jv-find-target">{f.target}</span>
                  </li>
                ))}
              </ul>
            </div>
            </div>
          </aside>
        )}
        </div>
      </main>

      <div className="jv-doca">
      {cinema && modos}
      <form className="jv-bar" onSubmit={sendTyped}>
        <button type="button" className={`jv-mic ${listening ? 'on' : ''}`} onClick={onCore} aria-label={listening ? 'Parar de ouvir' : 'Começar a ouvir'}>
          {phase === 'speaking' || phase === 'thinking' ? <Square size={18} /> : listening ? <Mic size={20} /> : <MicOff size={20} />}
        </button>
        <label className="sr-only" htmlFor="jv-input">Mensagem para a {NOME}</label>
        <input id="jv-input" value={draft} onChange={(e) => setDraft(e.target.value)} placeholder="Digite um comando…" autoComplete="off" />
        <button type="submit" className="jv-icon" aria-label="Enviar" disabled={!draft.trim()}>
          <Send size={18} />
        </button>
      </form>
      </div>

      {actions && (
        <div className="jv-scrim" onClick={() => setActions(null)}>
          <aside className="jv-drawer jv-actions" role="dialog" aria-label="Registro de atividade" onClick={(e) => e.stopPropagation()}>
            <div className="jv-drawer-head">
              <h2>Atividade</h2>
              <button className="jv-icon" onClick={() => setActions(null)} aria-label="Fechar registro de atividade">
                <X size={18} />
              </button>
            </div>
            <p className="jv-hint">Cada ferramenta que a {NOME} usou, a mais nova primeiro. Segredos e códigos ficam ocultos.</p>
            {actions.length === 0 && <p className="jv-hint">Nada ainda.</p>}
            <ol>
              {actions.map((a, i) => (
                <li key={i}>
                  <div>
                    <b>{toolLabel(a.tool)}</b>
                    <time>
                      {new Date(a.ts * 1000).toLocaleString([], { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })} · {a.channel}
                    </time>
                  </div>
                  {a.args !== '{}' && <code>{a.args}</code>}
                  <span>{a.result}</span>
                </li>
              ))}
            </ol>
          </aside>
        </div>
      )}

      {boas && <Boasvindas product_name={PRODUTO} name={NOME} onFinish={() => (setBoas(false), closeTour())} />}
      {!boas && tour !== null && <UltronTour key={tour} start={tour} onClose={closeTour} />}
      {aviso && (
        <div className="jv-scrim jv-tour-scrim" onClick={() => responderAviso(null)}>
          <section className="jv-panel jv-support jv-aviso" role="dialog" aria-label="Privacidade do microfone" onClick={(e) => e.stopPropagation()}>
            <h2>Antes de ligar o microfone</h2>
            {onPhone() ? (
              <>
                <p>
                  O reconhecimento de voz do celular pode enviar o áudio do microfone ao Google ou ao fabricante enquanto
                  estiver ligado.
                </p>
                <button className="jv-reset" onClick={() => responderAviso('browser')} autoFocus>
                  Ligar o microfone
                </button>
              </>
            ) : (
              <>
                <p>
                  O reconhecimento de voz do navegador envia o áudio do microfone ao Google (Chrome) ou à Microsoft (Edge)
                  enquanto estiver ligado. A outra opção, um pouco mais lenta, manda o áudio{' '}
                  {sttLocal
                    ? `ao Whisper do próprio servidor do ${PRODUTO}, sem serviço de nuvem.`
                    : 'pelo servidor de voz configurado; se for um serviço de nuvem, o áudio sai do PC.'}
                </p>
                <button className="jv-reset" onClick={() => responderAviso('whisper')} autoFocus>
                  Usar o servidor de voz
                </button>
                <button className="jv-reset" onClick={() => responderAviso('browser')}>
                  Usar o reconhecimento do navegador
                </button>
              </>
            )}
            <button className="jv-reset" onClick={() => responderAviso(null)}>
              Agora não
            </button>
          </section>
        </div>
      )}
      {support && tour === null && (
        <div className="jv-scrim jv-tour-scrim" onClick={closeSupport}>
          <section className="jv-panel jv-support jv-aviso" role="dialog" aria-label="Créditos" onClick={(e) => e.stopPropagation()}>
            <header className="jv-support-top">
              <small>{PRODUTO}</small>
              <button className="jv-icon" onClick={closeSupport} aria-label="Fechar" autoFocus>
                <X size={18} />
              </button>
            </header>
            <h2>Crédito</h2>
            <p>
              Baseado no OpenUltron, de Nitish (Apache-2.0). Para conhecer o projeto
              original:{' '}
              <a href={`https://${ORIGEM}`} target="_blank" rel="noopener noreferrer">
                {ORIGEM}
              </a>
            </p>
          </section>
        </div>
      )}

      {showSettings && (
        <div className="jv-scrim" onClick={() => setShowSettings(false)}>
          <aside className="jv-drawer" role="dialog" aria-label={`Configurações da ${NOME}`} onClick={(e) => e.stopPropagation()}>
            <div className="jv-drawer-head">
              <h2>Configurações</h2>
              <button className="jv-icon" onClick={() => setShowSettings(false)} aria-label="Fechar configurações">
                <X size={18} />
              </button>
            </div>

            {!onPhone() && (
              <fieldset>
                <legend>Home Assistant</legend>
                <button className="jv-reset" onClick={() => navigate('/settings#casa')}>
                  {casaUrl ? 'Mudar o endereço ou a chave' : 'Informar o endereço e a chave'}
                </button>
                <button className="jv-reset" onClick={() => navigate('/settings#assistente')}>
                  Abrir todas as configurações
                </button>
              </fieldset>
            )}

            <fieldset>
              <legend>Nome da assistente</legend>
              <CampoNome />
              <FalaDoNome buscar={buscarNoPc} ouvir={ouvirFala} />
            </fieldset>

            <fieldset>
              <legend>Cor</legend>
              <SeletorCor />
            </fieldset>

            <label>
              Aparência
              <select value={look} onChange={(e) => setLook(e.target.value as Look)}>
                <option value="orb">Orbe</option>
                <option value="humanoid">Humanoide (holograma Sentinel, tela cheia)</option>
              </select>
            </label>

            <label>
              Núcleo
              <select value={settings.orb} onChange={(e) => update({ orb: e.target.value as Settings['orb'] })}>
                <option value="cinema">Cinema (neurônios com luz de cinema e abertura)</option>
                <option value="neural">Orbe neural (nuvem de poeira, reage a cada estado)</option>
                <option value="classic">Web clássico (mais leve, sem WebGL)</option>
              </select>
            </label>

            <label className="jv-check">
              <input type="checkbox" checked={settings.mostraOuvido} onChange={(e) => update({ mostraOuvido: e.target.checked })} />
              Mostrar o que ouvi (escreve por segundos a fala que não virou pedido; não guarda)
            </label>
            {settings.orb === 'cinema' && (
              <label className="jv-check">
                <input type="checkbox" checked={settings.hologramas} onChange={(e) => update({ hologramas: e.target.checked })} />
                Hologramas (desenha o aparelho e escreve o resultado enquanto fala)
              </label>
            )}
            {settings.orb === 'cinema' && (
              <label className="jv-check">
                <input type="checkbox" checked={settings.somAbertura} onChange={(e) => update({ somAbertura: e.target.checked })} />
                Som da abertura (os dois lados se juntando)
              </label>
            )}

            <label className="jv-check">
              <input
                type="checkbox"
                checked={leve}
                onChange={(e) => {
                  definirLeve(e.target.checked);
                  setLeve(e.target.checked);
                }}
              />
              Modo leve (PC fraco: sem humanoide, desenho mais leve, gestos desligados)
            </label>

            <label className="jv-check">
              <input
                type="checkbox"
                checked={settings.girarSempre}
                onChange={(e) => update({ girarSempre: e.target.checked })}
              />
              Animação sempre girando (desligue se o PC esquentar)
            </label>

            <label>
              Cérebro
              <select value={settings.model} onChange={(e) => update({ model: e.target.value as Settings['model'] })}>
                <option value="ultron-free">Nuvem primeiro (rápido, grátis, com reserva automática)</option>
                <option value="qwen3.5:2b">Só local (privado, mais lento)</option>
              </select>
            </label>

            <label>
              Reconhecimento de voz
              <select value={settings.ears} onChange={(e) => escolherOuvidos(e.target.value as Settings['ears'])}>
                <option value="browser">Instantânea (navegador, legendas ao vivo; o áudio vai para Microsoft/Google)</option>
                <option value="whisper">Servidor de voz (Whisper, ~2–4 s mais lento)</option>
              </select>
            </label>

            <label>
              Idioma que você fala
              <select value={settings.lang} onChange={(e) => update({ lang: e.target.value as Settings['lang'] })}>
                <option value="en-IN">Inglês (Índia)</option>
                <option value="en-GB">Inglês (Reino Unido)</option>
                <option value="en-US">Inglês (EUA)</option>
                <option value="hi-IN">Hindi (a {NOME} responde em hindi)</option>
                <option value="pt-BR">Português (Brasil)</option>
              </select>
            </label>

            <label>
              Motor de voz
              <select value={settings.engine} onChange={(e) => update({ engine: e.target.value as Settings['engine'] })}>
                <option value="ultron">{NOME} (grave, metálica)</option>
                <option value="browser">Instantânea (vozes neurais do navegador)</option>
                <option value="kokoro">Kokoro (local, ~3 s por frase)</option>
              </select>
            </label>

            {settings.engine === 'browser' ? (
              <label>
                Voz
                <select value={settings.browserVoice} onChange={(e) => update({ browserVoice: e.target.value })}>
                  <option value="">Automática (melhor voz disponível)</option>
                  {voices
                    .filter((v) => /^en/i.test(v.lang))
                    .map((v) => (
                      <option key={v.name} value={v.name}>
                        {v.name.replace(/^Microsoft /, '')} · {v.lang}
                      </option>
                    ))}
                </select>
              </label>
            ) : (
              <label>
                Voz
                <select value={settings.kokoroVoice} onChange={(e) => update({ kokoroVoice: e.target.value })}>
                  {KOKORO_VOICES.map(([id, name]) => (
                    <option key={id} value={id}>
                      {name}
                    </option>
                  ))}
                </select>
              </label>
            )}

            <label>Velocidade da fala<output>{settings.rate.toFixed(2)}×</output>
              <input type="range" min="0.7" max="1.5" step="0.05" value={settings.rate} onChange={(e) => update({ rate: Number(e.target.value) })} />
            </label>

            <fieldset>
              <legend>Pronúncia</legend>
              <Pronuncia buscar={buscarNoPc} ouvir={ouvirFala} />
            </fieldset>

            <label>
              Respostas
              <select value={settings.replyStyle} onChange={(e) => update({ replyStyle: e.target.value as Settings['replyStyle'] })}>
                <option value="short">Curtas e diretas</option>
                <option value="detailed">Detalhado</option>
              </select>
            </label>

            <label>
              A {NOME} te chama de
              <input value={settings.callMe} onChange={(e) => update({ callMe: e.target.value })} placeholder="senhor" />
            </label>

            <label>
              Criado por (fica só neste PC)
              <input value={settings.creator} onChange={(e) => update({ creator: e.target.value })} placeholder="Seu nome" />
            </label>

            <label>Pausa antes de a {NOME} responder<output>{(settings.pauseMs / 1000).toFixed(1)} s</output>
              <input type="range" min="800" max="3000" step="100" value={settings.pauseMs} onChange={(e) => update({ pauseMs: Number(e.target.value) })} />
            </label>

            <label className="jv-check">
              <input type="checkbox" checked={settings.bargeIn} onChange={(e) => update({ bargeIn: e.target.checked })} />
              Interromper a {NOME} falando por cima (melhor com fones)
            </label>

            <label>
              Palavra para ela parar de falar
              <input value={settings.palavraParar} onChange={(e) => update({ palavraParar: e.target.value })} placeholder={PALAVRA_PARAR} />
            </label>

            <label>Sensibilidade do microfone<output>{['Sala barulhenta', 'Baixa', 'Normal', 'Alta', 'Sala silenciosa'][settings.sensitivity - 1]}</output>
              <input type="range" min="1" max="5" step="1" value={settings.sensitivity} onChange={(e) => update({ sensitivity: Number(e.target.value) })} />
            </label>

            <label className="jv-check">
              <input type="checkbox" checked={!!settings.autoListen} onChange={(e) => toggleHandsFree(e.target.checked)} />
              Mãos livres (começa a ouvir sozinho, sem apertar Espaço)
            </label>
            <label className="jv-check">
              <input type="checkbox" checked={settings.wakeWord} onChange={(e) => update({ wakeWord: e.target.checked })} />
              Só responder quando a frase tiver “{NOME}”
            </label>
            <label className="jv-check">
              <input type="checkbox" checked={settings.somNome} onChange={(e) => update({ somNome: e.target.checked })} />
              Tocar um som quando ouvir “{NOME}”
            </label>

            <fieldset>
              <legend>Sua voz</legend>
              <button className="jv-reset" onClick={() => (setShowSettings(false), setTour(VOICE))}>
                Gravar minha voz
              </button>
              <button
                className="jv-reset"
                onClick={() => {
                  // start fresh: delete the voiceprint, then record a new one
                  void fetch(hub() + '/v1/ultron/voice', { method: 'DELETE', headers: authHeaders() })
                    .catch(() => undefined)
                    .then(() => (setShowSettings(false), setTour(VOICE)));
                }}
              >
                Apagar minha voz e começar de novo
              </button>
            </fieldset>
            <fieldset>
              <legend>Trava do dono</legend>
              <label className="jv-check">
                <input type="checkbox" checked={locked} onChange={(e) => toggleOwner(e.target.checked)} />
                Travar a {NOME} só para mim
              </label>
              <p className="jv-hint">
                Ligada, só esta janela pode alterar ou reiniciar a {NOME}. Uma cópia do programa não tem a
                chave, então não pode se passar pela sua. Desligada, a {NOME} fica aberta a qualquer um.
              </p>
            </fieldset>
            <fieldset>
              <legend>Celular</legend>
              {onPhone() ? (
                <>
                  <label>
                    Endereço do PC (Tailscale)
                    <input value={phoneLink.address} onChange={(e) => setPhoneLink({ ...phoneLink, address: e.target.value })} placeholder="https://meu-pc.tail1234.ts.net" />
                  </label>
                  <label>
                    Chave de pareamento (do PC)
                    <input type="password" value={phoneLink.key} onChange={(e) => setPhoneLink({ ...phoneLink, key: e.target.value })} />
                  </label>
                  <label>
                    Independente: endereço da API na nuvem
                    <input value={phoneLink.cloudBase} onChange={(e) => setPhoneLink({ ...phoneLink, cloudBase: e.target.value })} />
                  </label>
                  <label>
                    Independente: chave da API na nuvem
                    <input type="password" value={phoneLink.cloudKey} onChange={(e) => setPhoneLink({ ...phoneLink, cloudKey: e.target.value })} />
                  </label>
                  <label>
                    Independente: modelo
                    <input value={phoneLink.cloudModel} onChange={(e) => setPhoneLink({ ...phoneLink, cloudModel: e.target.value })} />
                  </label>
                  <button className="jv-reset" onClick={() => (saveLink(phoneLink), void relink())}>
                    Salvar e conectar ({link === 'synced' ? 'ligado' : 'não ligado'})
                  </button>
                  <p className="jv-hint">As chaves ficam neste celular. A chave da nuvem só é usada quando o PC está fora de alcance.</p>
                </>
              ) : (
                <>
                  <button
                    className="jv-reset"
                    onClick={() =>
                      void fetch('/v1/ultron/phone', { method: 'POST', headers: authHeaders() })
                        .then((r) => r.json())
                        .then((d) => setPairing({ key: d.key, address: d.address }))
                    }
                  >
                    Parear meu celular
                  </button>
                  {pairing && (
                    <p className="jv-hint jv-pair">
                      Endereço do PC: {pairing.address ?? 'instale o Tailscale, entre na conta e aperte Parear de novo'}
                      <br />Chave de pareamento:<code>{pairing.key}</code>
                      <br />Uma vez, num terminal neste PC:<code>tailscale serve --bg 8001</code>
                    </p>
                  )}
                  <button
                    className="jv-reset"
                    onClick={() => void fetch('/v1/ultron/phone', { method: 'DELETE', headers: authHeaders() }).then(() => setPairing(null))}
                  >
                    Desparear todos os celulares
                  </button>
                </>
              )}
            </fieldset>
            <button className="jv-reset" onClick={() => (setShowSettings(false), setTour(0))}>
              Rever o tour de configuração
            </button>
            <button className="jv-reset" onClick={() => (update(DEFAULTS), definirTema('azul'))}>
              Restaurar o padrão
            </button>
            <button className="jv-reset" onClick={() => (setShowSettings(false), setSupport(true))}>
              Créditos
            </button>
            <p className="jv-hint">Sobre: {PRODUTO}. Baseado no OpenUltron (Apache-2.0) e no GLaSSIST (MIT).</p>
          </aside>
        </div>
      )}
    </div>
  );
}

/** A labelled glowing bar; `spark` draws a history line in it, `mini` is the folded chip. */
/** "45s", "12m 5s", "3h 20m" for the Uptime row. */
function uptime(s: number): string {
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60);
  return h ? `${h}h ${m}m` : m ? `${m}m ${s % 60}s` : `${s}s`;
}

/** "12s ago", "4m ago" for the Now feed. */
function ago(ts: number): string {
  const s = Math.max(0, Date.now() / 1000 - ts);
  return s < 60 ? `há ${Math.round(s)} s` : s < 3600 ? `há ${Math.round(s / 60)} min` : `há ${Math.round(s / 3600)} h`;
}

/** A circular score gauge, for the system check's overall health. */
function Ring({ pct, label }: { pct: number; label: string }) {
  const c = 2 * Math.PI * 34;
  return (
    <div className={`jv-ring${pct < 60 ? ' jv-hot' : ''}`} role="img" aria-label={`${Math.round(pct)}% ${label}`}>
      <svg viewBox="0 0 80 80" aria-hidden>
        <circle cx="40" cy="40" r="34" className="bg" />
        <circle cx="40" cy="40" r="34" className="fg" strokeDasharray={`${(c * pct) / 100} ${c}`} />
      </svg>
      <b>{Math.round(pct)}<small>%</small></b><span>{label}</span>
    </div>
  );
}

function Meter({ label, pct, value, spark, mini, warn = 'high' }: { label: string; pct: number; value?: string; spark?: number[]; mini?: boolean; warn?: 'high' | 'low' | 'none' }) {
  const p = Math.max(0, Math.min(100, pct));
  // warn=high: a busy CPU is the worry; warn=low: a low health score is; none: progress
  const hot = (warn === 'high' && p > 85) || (warn === 'low' && p < 30) ? ' jv-hot' : '';
  const v = { '--v': `${p}%` } as React.CSSProperties;
  if (mini) return <span className={`jv-mini${hot}`} title={`${label} ${Math.round(p)}%`}><i>{label}</i><b style={v} /></span>;
  return (
    <div className={`jv-meter${hot}`}>
      <span>{label}</span><b>{value}</b>
      <div className="jv-track" style={v}>
        {spark && spark.length > 1 && (
          <svg viewBox="0 0 39 10" preserveAspectRatio="none" aria-hidden>
            <polyline points={spark.map((x, i) => `${i + 40 - spark.length},${10 - x / 10}`).join(' ')} />
          </svg>
        )}
      </div>
    </div>
  );
}

const CSS = `
.jv{--bg:color-mix(in srgb,var(--acc-fill) 5%,#000);--panel:color-mix(in srgb,color-mix(in srgb,var(--acc-fill) 9%,#050505) 42%,transparent);--line:color-mix(in srgb,var(--acc) 28%,transparent);--text:color-mix(in srgb,var(--acc) 8%,#f6f6f6);--muted:color-mix(in srgb,var(--acc) 38%,#a9adad);
  position:fixed;inset:0;display:flex;flex-direction:column;overflow:hidden;color:var(--text);
  background:radial-gradient(ellipse at 50% 45%,color-mix(in srgb,var(--acc-fill) 16%,#030304) 0%,var(--bg) 55%,#000 100%);
  font:15px/1.5 "Segoe UI Variable","Segoe UI",system-ui,sans-serif;-webkit-font-smoothing:antialiased}
.jv *{box-sizing:border-box}
.jv[data-parada] *,.jv[data-parada] *::before,.jv[data-parada] *::after{animation-play-state:paused}
/* entrada curta nunca congela: parada no primeiro quadro, a janela ficaria aberta e invisível */
.jv[data-parada] :is(.jv-splash,.jv-sum,.jv-checks li,.jv-feed li,.jv-scrim,.jv-drawer,.jv-faixa,.jv-ouviu){animation-play-state:running}
.jv[data-leve]:not(.jv-thinking):not(.jv-speaking) .jv-rings g,.jv[data-leve]:not(.jv-thinking):not(.jv-speaking) .jv-dot{animation:none!important}
.jv[data-leve] .jv-rings,.jv[data-leve] .jv-track svg,.jv[data-leve] .jv-ring .fg{filter:none!important}
.jv-troca{position:fixed;top:12px;left:50%;transform:translateX(-50%);z-index:71;display:flex;padding:3px;border:1px solid var(--line);border-radius:999px;background:color-mix(in srgb,var(--bg) 84%,transparent)}
.jv-troca::before{content:'';position:absolute;top:3px;left:3px;width:72px;height:34px;border-radius:999px;background:color-mix(in srgb,var(--acc) 30%,transparent);box-shadow:0 0 14px color-mix(in srgb,var(--acc) 45%,transparent);transition:transform .28s cubic-bezier(.2,.8,.2,1)}
.jv-troca-ha::before{transform:translateX(72px)}
.jv-troca-st::before{transform:translateX(144px);width:112px}
.jv-troca button{position:relative;width:72px;height:34px;display:flex;align-items:center;justify-content:center;gap:7px;border:0;background:none;color:var(--text);font:600 13px/1 "Cascadia Mono",Consolas,monospace;letter-spacing:.14em;cursor:pointer}
.jv-troca .jv-troca-larga{width:112px}
.jv-troca button:disabled{opacity:.4;cursor:default}
.jv-troca button.jv-troca-escuta{width:auto;padding:0 12px;border-radius:999px}
.jv .jv-surda{color:#ffb4a8;border-color:#ff6b57;background:rgba(255,90,70,.16)}
.jv-casa{position:fixed;inset:0;z-index:70;padding-top:58px;background:var(--bg);transform:translateX(100%);visibility:hidden;will-change:transform;transition:transform .28s cubic-bezier(.2,.8,.2,1),visibility 0s .28s}
.jv-casa-on{transform:none;visibility:visible;transition:transform .28s cubic-bezier(.2,.8,.2,1),visibility 0s}
.jv-casa iframe{display:block;width:100%;height:100%;border:0;background:var(--bg)}
.jv-viva{position:fixed;bottom:10px;z-index:72;display:flex;align-items:flex-end;gap:4px;pointer-events:none;opacity:0;transform:scale(.3);visibility:hidden;--viva:170px;transition:opacity .35s,transform .45s cubic-bezier(.2,1.3,.4,1),visibility 0s .4s}
.jv-viva-direita{right:14px;transform-origin:100% 100%}
.jv-viva-esquerda{left:14px;transform-origin:0 100%;flex-direction:row-reverse}
.jv-viva-p{--viva:120px}.jv-viva-g{--viva:230px}
.jv-viva-on{opacity:1;transform:none;visibility:visible;transition:opacity .35s .15s,transform .45s cubic-bezier(.2,1.3,.4,1) .15s,visibility 0s}
.jv-viva button{pointer-events:auto;cursor:pointer}
.jv-viva-corpo{display:flex;flex-direction:column;align-items:center}
.jv-viva-orbe{width:var(--viva);height:var(--viva);padding:0;border:0;border-radius:50%;background:radial-gradient(circle,color-mix(in srgb,var(--bg) 40%,transparent) 20%,transparent 68%);transition:transform .35s cubic-bezier(.2,1.3,.4,1)}
.jv-viva-fala .jv-viva-orbe{transform:scale(1.15)}
.jv-viva-orbe canvas{display:block;width:100%;height:100%}
.jv-viva-opcoes{display:flex;gap:4px;opacity:0;transition:opacity .2s}
.jv-viva-corpo:hover .jv-viva-opcoes,.jv-viva-opcoes:focus-within{opacity:1}
.jv-viva-opcoes button,.jv-viva-mostrar{padding:4px 8px;border:1px solid var(--line);border-radius:999px;background:color-mix(in srgb,var(--bg) 90%,transparent);color:var(--text);font-size:11px;white-space:nowrap}
.jv-viva-txt{width:min(440px,46vw);max-height:210px;overflow:hidden;margin-bottom:24px;padding:12px 16px;border:1px solid var(--line);border-radius:16px;background:color-mix(in srgb,var(--bg) 92%,transparent);color:var(--text);opacity:0;transition:opacity .25s}
.jv-viva-fala .jv-viva-txt{opacity:1}
.jv-viva-txt canvas{display:block;width:100%;height:34px}
.jv-viva-txt p{margin:8px 0 0;font-size:16px;line-height:1.4;overflow-wrap:anywhere}
.jv-viva-txt .jv-viva-eu{font-size:14px;color:var(--acc)}
.jv-palco{position:fixed;inset:0;width:100%;height:100%;z-index:0;pointer-events:none}
.jv-cinema{background:#01030a;font-family:"Geist Variable","Segoe UI",system-ui,sans-serif}
.jv-cinema .jv-grid,.jv-cinema .jv-rings,.jv-cinema .jv-canvas{visibility:hidden}
.jv-cinema{--lado:min(300px,23vw);--borda:max(32px,calc((100vw - 1560px)/2));--curva:20px;--fio:color-mix(in srgb,var(--acc) 30%,transparent);font-family:"Bahnschrift","Geist Variable","Segoe UI",system-ui,sans-serif}
.jv-cinema .jv-core{width:min(calc(100vh - 272px),60vw,860px);touch-action:none;cursor:grab}.jv-cinema .jv-core:active{cursor:grabbing}
.jv-cinema .jv-core-wrap{gap:12px;--meio:min(900px,94vw)}
.jv-cinema.jv-detalhes .jv-core{width:min(calc(100vh - 272px),calc(100vw - 2*var(--lado) - 2*var(--borda) - 48px))}
.jv-cinema .jv-stage{padding:0 var(--borda)}
.jv-cinema :is(.jv-log,.jv-right){width:var(--lado);top:8px;bottom:20px;max-height:none;transition:opacity .6s,transform .6s cubic-bezier(.2,.8,.2,1),visibility .6s}
.jv-cinema .jv-log{left:var(--borda)}.jv-cinema .jv-right{right:var(--borda);gap:24px;padding:0}
.jv-cinema:is(:not(.jv-detalhes),[data-palco-aberto]) :is(.jv-log,.jv-right){opacity:0;visibility:hidden}
.jv-cinema[data-palco-aberto] .jv-log{transform:translateX(-40px)}.jv-cinema[data-palco-aberto] .jv-right{transform:translateX(40px)}
.jv-cinema :is(.jv-log,.jv-right>.jv-panel){padding:0;border:0;border-radius:0;background:none;box-shadow:none;backdrop-filter:none}
.jv-cinema :is(.jv-log,.jv-right>.jv-panel)::before,.jv-cinema :is(.jv-log,.jv-right>.jv-panel)::after{display:none}
.jv-cinema :is(.jv-log,.jv-right) *{font-family:inherit;letter-spacing:0;text-transform:none}
.jv-cinema :is(.jv-log,.jv-right) h2{font-size:17px;font-weight:600;line-height:1.2;color:#fff}
.jv-cinema :is(.jv-log,.jv-right) .jv-fold{min-height:36px;padding:0 0 8px;margin:0 0 12px;border-bottom:1px solid var(--fio)}
.jv-cinema :is(.jv-line,.jv-hint){font-size:15.5px;line-height:1.5}.jv-cinema .jv-line b{font-size:13.5px}
.jv-cinema .jv-right dl{gap:8px 12px;border-top:0;padding-top:4px}.jv-cinema .jv-right dl :is(dt,dd){font-size:14.5px;line-height:1.35}
.jv-cinema .jv-meters *{font-size:14.5px}.jv-cinema .jv-sys .jv-meters{grid-template-columns:1fr;gap:14px}
.jv-cinema :is(.jv-status,.jv-clock,.jv-clock small,.jv-troca button){font-family:inherit;letter-spacing:0;text-transform:none}
.jv-cinema .jv-top{height:84px;padding:0 var(--borda)}
.jv-cinema .jv-clock{flex-direction:row;align-items:baseline;gap:12px;margin:0}
.jv-cinema .jv-clock span{font-size:30px;font-weight:400;line-height:1;font-variant-numeric:tabular-nums}
.jv-cinema .jv-clock small{font-size:15.5px}
.jv-cinema .jv-top-right{gap:4px;margin-right:-11px;transition:opacity .35s}
.jv-cinema .jv-icon{border-color:transparent;border-radius:50%}.jv-cinema .jv-icon svg{width:21px;height:21px}
.jv-cinema .jv-icon-on{background:color-mix(in srgb,var(--acc) 26%,transparent);color:#fff}
.jv-cinema .jv-troca{top:19px;padding:5px;height:46px;box-sizing:border-box;border-color:var(--fio);border-radius:23px;background:color-mix(in srgb,var(--acc) 8%,#01030a)}
.jv-cinema .jv-troca::before{top:5px;left:5px;width:84px;height:34px;border-radius:17px;box-shadow:none;background:color-mix(in srgb,var(--acc) 42%,transparent)}
.jv-cinema .jv-troca-ha::before{transform:translateX(84px)}.jv-cinema .jv-troca-st::before{transform:translateX(168px);width:112px}
.jv-cinema .jv-troca button{width:84px;height:34px;min-height:0;font-size:16px;line-height:1}.jv-cinema .jv-troca .jv-troca-larga{width:112px}.jv-cinema .jv-troca button.jv-troca-escuta{width:auto}
.jv-cinema .jv-status{font-size:17px;gap:10px;transition:opacity .35s}.jv-cinema .jv-status em{font-style:normal;font-weight:400;color:var(--muted)}
.jv-faixa{position:fixed;left:50%;bottom:24px;z-index:73;display:flex;align-items:center;gap:16px;box-sizing:border-box;width:min(760px,calc(100vw - 32px));height:74px;padding:7px 7px 7px 22px;transform:translateX(-50%);border:1px solid var(--fio);border-radius:37px;background:color-mix(in srgb,var(--acc) 10%,#01030af0);animation:jv-faixa .32s cubic-bezier(.2,.8,.2,1)}
@keyframes jv-faixa{from{opacity:0;transform:translate(-50%,14px)}}
.jv:not(.jv-cinema) .jv-faixa{--fio:var(--line);bottom:18px}.jv-agindo:not(.jv-cinema) .jv-bar{visibility:hidden}.jv-vision-full .jv-faixa{bottom:96px}
.jv-faixa p{flex:1;min-width:0;margin:0;display:grid;gap:4px;line-height:1.2}
.jv-faixa strong{font-size:17px;font-weight:600;color:#fff}
.jv-faixa p span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-size:15px;color:var(--muted)}
.jv-faixa button{flex:none;display:inline-flex;align-items:center;justify-content:center;gap:9px;height:58px;padding:0 26px 0 22px;border:1px solid rgba(255,120,120,.5);border-radius:29px;background:rgba(235,64,64,.2);color:#ffdcdc;font:600 17px/1 inherit;font-family:inherit;cursor:pointer;touch-action:manipulation;transition:background .18s,color .18s}
.jv-faixa button:hover,.jv-faixa button:active{background:#d93636;color:#fff}
.jv-faixa button:focus-visible{outline:2px solid #fff;outline-offset:3px}
.jv-faixa-som{flex:none;display:flex;align-items:center;gap:4px;height:26px}
.jv-faixa-som i{width:4px;height:100%;border-radius:2px;background:var(--acc);transform:scaleY(.25);animation:jv-som 1s ease-in-out infinite alternate}
.jv-faixa-som i:nth-child(2){animation-duration:.72s}.jv-faixa-som i:nth-child(3){animation-duration:.86s}.jv-faixa-som i:nth-child(4){animation-duration:.64s}
.jv-faixa[data-fase=thinking] i{animation-duration:1.5s}
@keyframes jv-som{to{transform:scaleY(1)}}
@media (prefers-reduced-motion:reduce){.jv-faixa,.jv-faixa-som i{animation:none}.jv-faixa-som i{transform:scaleY(.6)}}
.jv-agindo.jv-cinema :is(.jv-live,.jv-status){visibility:hidden}
.jv-cinema[data-palco-aberto] :is(.jv-status,.jv-live,.jv-clock,.jv-top-right){opacity:0;pointer-events:none}
.jv-vision-full .jv-palco{display:none}
.jv-doca{display:contents}
.jv-cinema .jv-doca{position:relative;z-index:1;display:flex;align-items:stretch;gap:6px;box-sizing:border-box;width:auto;margin:0 var(--borda) 24px;padding:6px;border:1px solid var(--fio);border-radius:var(--curva);background:color-mix(in srgb,var(--acc) 8%,#01030ae0)}
.jv-cinema:is(.jv-agindo,[data-palco-aberto]) .jv-doca{opacity:0;visibility:hidden}
.jv-cinema .jv-mode-pills{flex:1 1 62%;display:grid;grid-template-columns:repeat(4,1fr);gap:4px;max-width:none}
.jv-cinema .jv-vis-pill{justify-content:flex-start;gap:11px;min-width:0;min-height:60px;padding:8px 12px;border-color:transparent;border-radius:calc(var(--curva) - 7px);background:none;color:#fff;font-family:inherit;font-size:16.5px;font-weight:600;line-height:1.2;text-align:left;text-transform:none;letter-spacing:0}
.jv-cinema .jv-vis-pill svg{flex:none;width:22px;height:22px;color:var(--acc)}
.jv-cinema .jv-vis-pill span{min-width:0}.jv-cinema .jv-vis-pill small{display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;margin-top:3px;font-size:14px;font-weight:400;color:var(--muted)}
.jv-cinema .jv-vis-pill:hover{background:color-mix(in srgb,var(--acc) 12%,transparent);color:#fff;box-shadow:none}
.jv-cinema .jv-vis-pill.jv-on{background:color-mix(in srgb,var(--acc) 30%,transparent);color:#fff;box-shadow:none}
.jv-cinema .jv-vis-pill.jv-on :is(small,svg){color:#fff}
.jv-cinema .jv-bar{flex:1 1 38%;width:auto;min-width:0;margin:0;padding:0 6px;gap:4px;border:0;border-radius:calc(var(--curva) - 7px);background:color-mix(in srgb,var(--acc) 9%,transparent);backdrop-filter:none}
.jv-cinema .jv-bar input{font-family:inherit;font-size:17px}
.jv-cinema .jv-bar .jv-mic{border-radius:10px}
@media (max-width:1240px){.jv-cinema .jv-doca{flex-direction:column}.jv-cinema .jv-bar{min-height:56px}.jv-cinema .jv-core,.jv-cinema.jv-detalhes .jv-core{width:min(calc(100vh - 336px),calc(100vw - 2*var(--lado) - 2*var(--borda) - 48px))}}
@media (max-width:1023px){.jv-cinema :is(.jv-log,.jv-right){display:none}.jv-cinema .jv-core,.jv-cinema.jv-detalhes .jv-core{width:min(86vw,calc(100vh - 400px))}.jv-cinema .jv-status{flex-wrap:wrap;justify-content:center}}
@media (max-width:760px){.jv-cinema{--borda:16px}.jv-cinema .jv-mode-pills{grid-template-columns:1fr 1fr}.jv-cinema .jv-clock small{display:none}}
.jv-cinema>:is(.jv-top,.jv-stage,.jv-troca,.jv-doca){transition:opacity .9s}
.jv-abrindo>:is(.jv-top,.jv-stage,.jv-troca,.jv-doca){opacity:0}
.jv-abertura{position:fixed;inset:0;z-index:74;display:flex;flex-direction:column;align-items:center;justify-content:flex-end;gap:14px;padding-bottom:7vh;color:#fff}
.jv-abertura strong{font-size:36px;font-weight:600;line-height:1.2}
.jv-abertura i{width:min(260px,60vw);height:2px;border-radius:2px;background:linear-gradient(90deg,var(--acc) var(--pct,0%),color-mix(in srgb,var(--acc) 20%,transparent) 0);transition:opacity .3s}
.jv-abertura span{min-height:1.5em;color:var(--text);font-size:16px;font-variant-numeric:tabular-nums}
.jv-abertura[data-pronta] i{opacity:0}.jv-abertura[data-pronta] span{font-size:20px}
${CSS_ARRASTO}.jv-grid{position:absolute;inset:0;pointer-events:none;
  background-image:linear-gradient(color-mix(in srgb,var(--acc) 6%,transparent) 1px,transparent 1px),linear-gradient(90deg,color-mix(in srgb,var(--acc) 6%,transparent) 1px,transparent 1px);
  background-size:56px 56px;mask-image:radial-gradient(ellipse at center,#000 25%,transparent 75%)}
.jv-support{width:min(860px,calc(100% - 32px));max-height:calc(100% - 32px);overflow-y:auto;gap:10px;padding:18px 24px;color:var(--text);text-align:center}
.jv-support.jv-aviso{width:min(560px,calc(100% - 32px));overflow-x:hidden}.jv-support.jv-aviso::before,.jv-support.jv-aviso::after{display:none}
.jv-support-top{display:flex;justify-content:space-between;align-items:center;text-align:left}.jv-support-top small{letter-spacing:.18em;color:var(--acc);font:600 11px "Cascadia Mono",Consolas,monospace}


.jv-support h2{margin:4px 0 0;letter-spacing:.14em;text-transform:uppercase;color:var(--acc)}
.jv-pair code{user-select:all;word-break:break-all;color:var(--acc)}
.jv-splash{position:fixed;inset:0;z-index:30;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:10px;background:var(--bg);pointer-events:none;animation:jv-splash 2.6s ease forwards}
.jv-splash .jv-brand{font-size:34px}
.jv-splash .jv-url,.jv-top .jv-url{text-transform:none;letter-spacing:.1em}
@keyframes jv-splash{0%,75%{opacity:1}100%{opacity:0;visibility:hidden}}
@media (prefers-reduced-motion:reduce){.jv-splash{display:none}}
.jv-top{position:relative;display:flex;justify-content:space-between;align-items:center;padding:18px 24px}
.jv-brand{font:600 20px/1 "Cascadia Mono",Consolas,ui-monospace,monospace;letter-spacing:.42em;color:var(--acc);text-shadow:0 0 14px color-mix(in srgb,var(--acc) 60%,transparent)}
.jv-sub{margin-top:6px;font:12px/1 "Cascadia Mono",Consolas,monospace;letter-spacing:.2em;text-transform:uppercase;color:var(--muted)}
.jv-top-right{display:flex;align-items:center;gap:10px}
.jv-clock{display:flex;flex-direction:column;align-items:flex-end;margin-right:8px;font-family:"Cascadia Mono",Consolas,monospace}
.jv-clock span{font-size:22px;letter-spacing:.06em}
.jv-clock small{font-size:12px;color:var(--muted);text-transform:uppercase;letter-spacing:.15em}
.jv-icon{display:grid;place-items:center;width:44px;height:44px;border:1px solid var(--line);border-radius:10px;background:transparent;color:var(--text);cursor:pointer;transition:background .2s,border-color .2s}
.jv-icon:hover:not(:disabled){background:color-mix(in srgb,var(--acc) 14%,transparent);border-color:var(--acc)}
.jv-icon:disabled{opacity:.4;cursor:default}
.jv button:focus-visible,.jv input:focus-visible,.jv select:focus-visible{outline:2px solid var(--acc);outline-offset:2px}
.jv-stage{position:relative;flex:1;min-height:0;display:flex;align-items:center;justify-content:center;padding:0 24px}
.jv-panel{display:flex;flex-direction:column;min-height:0;padding:14px 16px;border:1px solid var(--line);border-radius:14px;background:linear-gradient(160deg,color-mix(in srgb,var(--acc) 7%,transparent),transparent 45%),var(--panel);backdrop-filter:blur(10px) saturate(1.2);box-shadow:0 10px 40px rgba(0,0,0,.45),inset 0 1px 0 color-mix(in srgb,var(--acc) 18%,transparent);position:relative;transition:padding .3s ease,box-shadow .3s ease}
.jv-panel::before,.jv-panel::after{content:"";position:absolute;width:14px;height:14px;border-color:var(--acc);border-style:solid}
.jv-panel::before{top:-1px;left:-1px;border-width:2px 0 0 2px;border-top-left-radius:14px}
.jv-panel::after{bottom:-1px;right:-1px;border-width:0 2px 2px 0;border-bottom-right-radius:14px}
.jv-panel h2{margin:0 0 12px;font:600 12px/1 "Cascadia Mono",Consolas,monospace;letter-spacing:.3em;text-transform:uppercase;color:var(--acc)}
.jv-log{position:absolute;top:8px;left:24px;width:min(340px,27vw);max-height:calc(100% - 16px)}
.jv-right{position:absolute;top:8px;right:24px;bottom:8px;width:min(320px,26vw);display:flex;flex-direction:column;gap:12px;overflow-y:auto;overscroll-behavior:contain;scrollbar-width:none;padding-bottom:8px;mask-image:linear-gradient(#000 calc(100% - 24px),transparent)}
.jv-right>.jv-panel{flex:none}
.jv-log-body{overflow-y:auto;display:flex;flex-direction:column;gap:12px;padding-right:6px;scrollbar-width:thin;scrollbar-color:var(--line) transparent}
.jv-line{flex:none;margin:0;font-size:15px;line-height:1.55}
.jv-line b{display:block;font:600 11px/1.6 "Cascadia Mono",Consolas,monospace;letter-spacing:.2em;text-transform:uppercase;color:var(--muted)}
.jv-ultron b{color:var(--acc)}
.jv-system{color:color-mix(in srgb,var(--acc) 45%,#fff);font-size:13px}
.jv-hint{margin:0;color:var(--muted);font-size:14px}
.jv-dots{animation:jv-blink 1s steps(2) infinite}
.jv-sys{flex:none}
.jv-sys dd{font-size:12px}
.jv-sys dl{display:grid;grid-template-columns:auto 1fr;gap:5px 12px;margin:12px 0 0;padding-top:10px;border-top:1px solid var(--line);font-size:13px}
.jv-sys dt{color:var(--muted);font:11px/1.7 "Cascadia Mono",Consolas,monospace;letter-spacing:.14em;text-transform:uppercase}
.jv-sys dd{margin:0;text-align:right;overflow-wrap:anywhere}
.jv-sev-row{display:flex;flex-wrap:wrap;gap:6px;margin:2px 0 10px}
.jv-sev{font:600 10px/1 "Cascadia Mono",Consolas,monospace;letter-spacing:.08em;text-transform:uppercase;padding:4px 7px;border-radius:6px;border:1px solid currentColor;white-space:nowrap}
.jv-finds{list-style:none;margin:0;padding:0;display:flex;flex-direction:column;gap:7px;max-height:200px;overflow-y:auto;scrollbar-width:thin;scrollbar-color:var(--line) transparent}
.jv-find{flex:none;display:grid;grid-template-columns:10px 1fr auto;align-items:center;gap:8px;font-size:12px}
.jv-find-title{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.jv-find-target{color:var(--muted);font:11px/1.4 "Cascadia Mono",Consolas,monospace;max-width:120px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.jv-sev-dot{width:9px;height:9px;border-radius:50%;background:currentColor;box-shadow:0 0 8px currentColor}
.jv-sev-critical{color:#ff3b3b}
.jv-sev-high{color:#ff6b3d}
.jv-sev-medium{color:#ffb13d}
.jv-sev-low{color:#ffe14d}
.jv-sev-info{color:#8fb9c9}
/* --meio: o espaço livre entre os dois painéis laterais; nada do centro passa por baixo deles */
.jv-core-wrap{--meio:calc(100vw - 2*min(340px,27vw) - 80px);display:flex;flex-direction:column;align-items:center;gap:14px}
.jv-core{position:relative;width:min(56vh,46vw,520px,var(--meio));aspect-ratio:1;padding:0;border:0;border-radius:50%;background:none;cursor:pointer}
.jv-rings{position:absolute;inset:0;width:100%;height:100%;fill:none;stroke:var(--acc);overflow:visible;filter:drop-shadow(0 0 6px color-mix(in srgb,var(--acc) 55%,transparent))}
.jv-rings g{transform-origin:200px 200px;will-change:transform}
.jv-canvas{position:absolute;inset:0;width:100%;height:100%}
.jv-humanoid{position:absolute;inset:0;z-index:0;pointer-events:none}
.jv-mode-pills{display:flex;gap:10px;flex-wrap:wrap;justify-content:center;max-width:var(--meio)}
.jv-vis-pill{display:inline-flex;align-items:center;gap:8px;padding:9px 18px;border-radius:999px;border:1px solid var(--acc);
  background:rgba(0,0,0,.45);color:#fff;font:600 13px/1 inherit;letter-spacing:.08em;text-transform:uppercase;cursor:pointer}
.jv-vis-pill:hover,.jv-vis-pill.jv-on{background:var(--acc-fill);color:var(--acc-on);box-shadow:0 0 18px var(--acc)}
.jv-icon-on{color:var(--acc-on);background:var(--acc-fill)}
.jv-vision-full{background:transparent}
.jv-vision-full .jv-grid,.jv-vision-full .jv-humanoid{display:none}
.jv-vision-full .jv-stage{pointer-events:none}
.jv-vision-full .jv-stage>*{pointer-events:auto}
.jv-vision-full .jv-core,.jv-vision-full .jv-panel,.jv-vision-full .jv-right,.jv-vision-full .jv-live,.jv-vision-full .jv-credit,.jv-vision-full .jv-sub{display:none}
.jv-vision-full .jv-core-wrap{align-self:end;margin-bottom:6px}
.jv-vision-full .jv-status{background:rgba(0,0,0,.55);padding:6px 12px;border-radius:999px}
.jv-vision-mini>:not(.jv-vis){display:none!important}
.jv-captions{position:fixed;left:50%;bottom:150px;transform:translateX(-50%);z-index:2;width:min(760px,86vw);
  display:flex;flex-direction:column;gap:6px;align-items:center;pointer-events:none;text-align:center}
.jv-cap{margin:0;padding:8px 14px;border-radius:12px;background:rgba(0,0,0,.62);color:#fff;font-size:17px;line-height:1.4;
  max-height:5.6em;overflow:hidden;display:-webkit-box;-webkit-line-clamp:4;-webkit-box-orient:vertical}
.jv-cap-user{font-size:14px;color:rgba(255,255,255,.75)}
.jv-humanoid iframe{width:100%;height:100%;border:0;display:block;filter:hue-rotate(var(--giro))}
.jv-look-humanoid .jv-grid{display:none}
.jv-look-humanoid .jv-core{display:none}

.jv-look-humanoid .jv-core-wrap{align-self:end;margin-bottom:6px}

.jv-look-humanoid{background:#020203;--panel:rgba(4,4,6,.28)}
.jv-top,.jv-stage,.jv-bar{z-index:1}
.jv-limpar{position:absolute;top:13px;right:44px;display:flex;align-items:center;gap:5px;min-height:28px;padding:0 9px;border:1px solid var(--line);border-radius:999px;background:none;color:var(--muted);cursor:pointer;font:inherit;font-size:12px}
.jv-cinema .jv-limpar{top:-1px;border-color:transparent;font-size:13.5px}
.jv-limpar:hover,.jv-limpar:focus-visible{color:var(--acc);border-color:var(--acc)}
.jv-fold{display:flex;align-items:center;gap:10px;width:100%;min-height:28px;padding:0;border:0;background:none;color:var(--acc);cursor:pointer;font:inherit;text-align:left}
.jv-fold h2{margin:0!important}
.jv-fold h2{flex:none}
.jv-chev{margin-left:auto;flex:none;color:var(--muted);transition:transform .35s cubic-bezier(.2,.8,.2,1)}
.jv-folded .jv-chev{transform:rotate(-90deg)}
.jv-fold:hover .jv-chev{color:var(--acc)}
.jv-sum{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;color:var(--muted);font-size:12px;animation:jv-fade .35s ease}
.jv-sum-meters{display:flex;gap:10px;justify-content:flex-end}
.jv-body{display:grid;grid-template-rows:minmax(0,1fr);flex:1;min-height:0;opacity:1;margin-top:12px;transition:grid-template-rows .4s cubic-bezier(.2,.8,.2,1),opacity .3s ease,margin-top .4s ease}
.jv-body>*{min-height:0;overflow:hidden}
.jv-body>.jv-log-body{overflow-y:auto}
.jv-folded .jv-body{grid-template-rows:minmax(0,0fr);opacity:0;margin-top:0}
.jv-meters{display:grid;grid-template-columns:1fr 1fr;gap:10px 14px}
.jv-meter:has(svg){grid-column:1/-1}
.jv-meter{display:grid;grid-template-columns:1fr auto;gap:5px 10px;align-items:baseline}
.jv-meter span{font:11px/1 "Cascadia Mono",Consolas,monospace;letter-spacing:.14em;text-transform:uppercase;color:var(--muted);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.jv-meter b{font:600 12px/1 "Cascadia Mono",Consolas,monospace;color:var(--text);font-variant-numeric:tabular-nums}
.jv-track{grid-column:1/-1;position:relative;height:6px;border-radius:3px;background:color-mix(in srgb,var(--acc) 12%,transparent);overflow:hidden}
.jv-track::before{content:"";position:absolute;inset:0 auto 0 0;width:var(--v);border-radius:3px;background:linear-gradient(90deg,color-mix(in srgb,var(--acc) 55%,transparent),var(--acc));box-shadow:0 0 10px var(--acc);transition:width .8s cubic-bezier(.2,.8,.2,1)}
.jv-meter:has(svg) .jv-track{height:22px;background:color-mix(in srgb,var(--acc) 8%,transparent)}
.jv-meter:has(svg) .jv-track::before{display:none}
.jv-track svg{position:absolute;inset:0;width:100%;height:100%;fill:none;stroke:var(--acc);stroke-width:1.2;vector-effect:non-scaling-stroke;filter:drop-shadow(0 0 3px var(--acc))}
.jv-hot b{color:#ffcf6b}
.jv-health{display:grid;grid-template-columns:64px 1fr;gap:12px;align-items:center;margin:14px 0 0;padding-top:12px;border-top:1px solid var(--line)}
.jv-health .jv-meters{grid-template-columns:1fr;gap:6px}
.jv-health .jv-meter{grid-template-columns:92px 1fr 36px;align-items:center;gap:8px}
.jv-health .jv-meter span{grid-column:1;grid-row:1;letter-spacing:.04em}
.jv-health .jv-meter b{grid-column:3;grid-row:1;text-align:right;font-size:11px}
.jv-health .jv-track{grid-column:2;grid-row:1;height:4px}

.jv-ring{position:relative;width:64px;aspect-ratio:1;display:grid;place-items:center;align-content:center}
.jv-ring svg{position:absolute;inset:0;transform:rotate(-90deg);fill:none;stroke-width:6}
.jv-ring .bg{stroke:color-mix(in srgb,var(--acc) 14%,transparent)}
.jv-ring .fg{stroke:var(--acc);stroke-linecap:round;filter:drop-shadow(0 0 5px var(--acc));transition:stroke-dasharray 1s cubic-bezier(.2,.8,.2,1)}
.jv-ring.jv-hot .fg{stroke:#ffb13d;filter:drop-shadow(0 0 5px #ffb13d)}
.jv-ring b{font:600 17px/1 "Cascadia Mono",Consolas,monospace;color:var(--text)}
.jv-ring small{font-size:11px;color:var(--muted)}
.jv-ring span{font:11px/1.6 "Cascadia Mono",Consolas,monospace;letter-spacing:.2em;text-transform:uppercase;color:var(--muted)}
.jv-checks{list-style:none;margin:12px 0 0;padding:0;display:grid;grid-template-columns:1fr 1fr;gap:5px 10px;max-height:190px;overflow-y:auto;scrollbar-width:thin;scrollbar-color:var(--line) transparent}
.jv-checks li{display:flex;gap:6px;align-items:center;min-width:0;font-size:11px;color:var(--muted);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;animation:jv-fade .35s ease}
.jv-checks li span{flex:none;width:14px;height:14px;display:grid;place-items:center;border-radius:50%;font-size:11px;color:#06110a;background:#5fe08a;box-shadow:0 0 6px #5fe08a}
.jv-checks li.bad{color:var(--text)}
.jv-checks li.bad span{background:#ff3b3b;color:#fff;box-shadow:0 0 6px #ff3b3b}
.jv-test-passed{color:#5fe08a}
.jv-now .jv-sum{display:flex;align-items:center;gap:7px;color:var(--text)}
.jv-pulse{flex:none;width:7px;height:7px;border-radius:50%;background:var(--muted)}
.jv-pulse-listening,.jv-pulse-thinking,.jv-pulse-speaking{background:var(--acc);box-shadow:0 0 8px var(--acc);animation:jv-blink 1.1s ease-in-out infinite}
@keyframes jv-blink{50%{opacity:.35}}
.jv-activity{margin:0 0 10px;padding:8px 10px;border-left:2px solid var(--acc);background:color-mix(in srgb,var(--acc) 8%,transparent);font-size:12px;line-height:1.5}
.jv-feed{list-style:none;margin:0;padding:0;display:flex;flex-direction:column;gap:8px;max-height:200px;overflow-y:auto;scrollbar-width:thin;scrollbar-color:var(--line) transparent}
.jv-path:not(.jv-folded)~.jv-now .jv-feed{max-height:104px}
.jv-feed li{flex:none;display:grid;grid-template-columns:1fr auto;gap:2px 8px;padding-left:10px;border-left:1px solid var(--line);animation:jv-fade .35s ease}
.jv-feed li:first-child{border-left-color:var(--acc)}
.jv-feed b{font:600 11px/1.4 "Cascadia Mono",Consolas,monospace;letter-spacing:.08em;text-transform:uppercase;color:var(--acc)}
.jv-feed time{font:10px/1.4 "Cascadia Mono",Consolas,monospace;color:var(--muted)}
.jv-feed span{grid-column:1/-1;font-size:12px;color:var(--muted);overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.jv-test-failed{color:#ff6b6b}

.jv-hot .jv-track::before{background:linear-gradient(90deg,#ff9a3d,#ffcf6b);box-shadow:0 0 10px #ffb13d}
.jv-mini{display:flex;flex-direction:column;gap:3px;width:42px}
.jv-mini i{font:600 11px/1 "Cascadia Mono",Consolas,monospace;font-style:normal;letter-spacing:.12em;color:var(--muted)}
.jv-mini b{position:relative;height:4px;border-radius:2px;background:color-mix(in srgb,var(--acc) 14%,transparent);overflow:hidden}
.jv-mini b::before{content:"";position:absolute;inset:0 auto 0 0;width:var(--v);background:var(--acc);box-shadow:0 0 6px var(--acc);transition:width .8s ease}
.jv-hot.jv-mini b::before{background:#ffb13d}
@keyframes jv-fade{from{opacity:0;transform:translateY(-2px)}to{opacity:1;transform:none}}
.jv-folded{padding:10px 14px}
.jv-folded:hover{box-shadow:0 10px 40px rgba(0,0,0,.45),0 0 0 1px color-mix(in srgb,var(--acc) 40%,transparent)}
.r1{animation:jv-rot 120s linear infinite}
.r2{animation:jv-rot 40s linear infinite reverse}
.r3{animation:jv-rot 70s linear infinite}
.r4{animation:jv-rot 22s linear infinite reverse}
.r5{animation:jv-rot 30s linear infinite}
.jv-spin{opacity:0;transition:opacity .3s}
.jv-thinking .jv-spin{opacity:1;animation:jv-rot 1.1s linear infinite}
.jv-thinking .r2,.jv-thinking .r4{animation-duration:6s}
.jv-idle .jv-rings{opacity:.12}
.jv-rings{transition:opacity .4s;opacity:.22}
.jv-status{display:flex;align-items:center;gap:10px;font:600 13px/1 "Cascadia Mono",Consolas,monospace;letter-spacing:.35em;text-transform:uppercase;color:var(--acc)}
.jv-ouviu{position:relative;top:-8px;display:flex;align-items:flex-end;justify-content:center;gap:10px;height:0;margin:0 0 -12px;padding:0;overflow:visible;white-space:nowrap;font-size:19px;line-height:1.3;color:var(--text);animation:jv-ouviu 6s ease both;pointer-events:none}
.jv-ouviu span{overflow:hidden;text-overflow:ellipsis}
.jv-ouviu-fixo{position:fixed;left:0;right:0;top:auto;bottom:24px;z-index:73;align-items:center;width:fit-content;max-width:calc(100vw - 32px);box-sizing:border-box;height:auto;margin:0 auto;padding:12px 22px;border:1px solid var(--line);border-radius:26px;background:rgba(3,10,24,.94)}
.jv-ouviu small{font-size:14px;line-height:1.7;color:var(--muted)}
@keyframes jv-ouviu{0%{opacity:0;transform:translateY(6px)}5%,82%{opacity:1;transform:none}100%{opacity:0}}
.jv-live{min-height:1.6em;max-width:min(560px,var(--meio));margin:0;text-align:center;font-size:17px;color:var(--text);opacity:.9}
.jv-dot{width:8px;height:8px;border-radius:50%;background:var(--acc);box-shadow:0 0 10px var(--acc)}
.jv-listening .jv-dot,.jv-speaking .jv-dot{animation:jv-blink 1.2s ease-in-out infinite}
.jv-bar{position:relative;display:flex;gap:10px;align-items:center;width:min(760px,calc(100% - 32px));margin:0 auto 22px;padding:8px;border:1px solid var(--line);border-radius:16px;background:var(--panel);backdrop-filter:blur(6px)}
.jv-bar input{flex:1;min-width:0;height:44px;padding:0 12px;border:0;background:transparent;color:var(--text);font:16px/1 inherit}
.jv-bar input::placeholder{color:var(--muted)}
.jv-bar input:focus-visible{outline:none}
.jv-bar:focus-within{border-color:var(--acc)}
.jv-mic{display:grid;place-items:center;width:48px;height:48px;border-radius:12px;border:1px solid var(--line);background:transparent;color:var(--muted);cursor:pointer;transition:all .2s}
.jv-mic.on{background:var(--acc-fill);color:var(--acc-on);border-color:var(--acc);box-shadow:0 0 18px color-mix(in srgb,var(--acc) 60%,transparent)}
.jv-scrim{position:fixed;inset:0;background:rgba(0,0,0,.45);display:flex;justify-content:flex-end;z-index:10;animation:jv-fade .2s ease-out}
.jv-drawer{width:min(380px,100%);height:100%;overflow-y:auto;display:flex;flex-direction:column;gap:18px;padding:20px 22px;background:color-mix(in srgb,var(--acc-fill) 6%,#050505);border-left:1px solid var(--line);animation:jv-slide .25s ease-out}
.jv-drawer-head{display:flex;justify-content:space-between;align-items:center}
.jv-actions{width:min(520px,100%)}
.jv-actions ol{list-style:none;margin:0;padding:0;display:flex;flex-direction:column;gap:10px}
.jv-actions li{display:flex;flex-direction:column;gap:4px;padding:10px 12px;border:1px solid var(--line);border-radius:8px;font-size:13px;line-height:1.45;color:var(--muted);overflow-wrap:anywhere}
.jv-actions li div{display:flex;justify-content:space-between;gap:8px}
.jv-actions b{color:var(--acc);font-weight:600}
.jv-actions time{font-size:12px}
.jv-actions code{font:12px/1.4 "Cascadia Mono",Consolas,monospace;color:var(--text)}
.jv-drawer h2{margin:0;font:600 13px/1 "Cascadia Mono",Consolas,monospace;letter-spacing:.3em;text-transform:uppercase;color:var(--acc)}
.jv-drawer label,.jv-drawer fieldset{display:flex;flex-direction:column;gap:8px;margin:0;padding:0;border:0;font-size:14px;color:var(--muted)}
.jv-drawer legend{margin-bottom:8px}
.jv-drawer output{float:right;color:var(--text)}
.jv-drawer select,.jv-drawer label>input:not([type]){height:44px;padding:0 10px;border:1px solid var(--line);border-radius:10px;background:color-mix(in srgb,var(--acc-fill) 10%,#080808);color:var(--text);font-size:15px}
.jv-drawer input[type=range]{accent-color:var(--acc);height:28px}
.jv-check{flex-direction:row!important;align-items:center;gap:12px!important;min-height:44px;color:var(--text)!important}
.jv-check input{width:20px;height:20px;accent-color:var(--acc)}
.jv-reset{height:44px;border:1px solid var(--line);border-radius:10px;background:transparent;color:var(--muted);cursor:pointer}
.jv-reset:hover{color:var(--text);border-color:var(--acc)}
.jv-tour-scrim{justify-content:center;align-items:center;z-index:20;background:rgba(0,0,0,.6)}
.jv-tour{width:min(560px,calc(100% - 32px));max-height:calc(100% - 48px);overflow-y:auto;gap:12px;padding:24px 28px;font-size:15px;line-height:1.55;color:var(--text)}
.jv-tour h2{margin:0;font:600 15px/1.2 "Cascadia Mono",Consolas,monospace;letter-spacing:.25em;text-transform:uppercase;color:var(--acc)}
.jv-tour p,.jv-tour ul{margin:0;color:var(--muted)}
.jv-tour ul{padding-left:20px;display:flex;flex-direction:column;gap:6px}
.jv-tour b{color:var(--text)}
.jv-tour kbd{padding:1px 6px;border:1px solid var(--line);border-radius:4px;font:12px "Cascadia Mono",Consolas,monospace}
.jv-tour-dots{display:flex;gap:6px}
.jv-tour-dots span{width:24px;height:4px;border-radius:2px;background:var(--line)}
.jv-tour-dots .done{background:color-mix(in srgb,var(--acc) 50%,transparent)}
.jv-tour-dots .on{background:var(--acc)}
.jv-tour-count{color:var(--muted);font-size:12px;letter-spacing:.08em}
.jv-tour-foot{display:flex;gap:10px;margin-top:8px}
.jv-tour-foot span{flex:1}
.jv-tour .jv-reset{padding:0 18px}
.jv-go{border-color:var(--acc)!important;color:var(--text)!important;background:color-mix(in srgb,var(--acc) 18%,transparent)!important}
.jv-go:disabled{opacity:.4;cursor:default}
.jv-skills{margin:0;display:flex;flex-direction:column;gap:8px}
.jv-skills div{display:grid;grid-template-columns:130px 1fr;gap:12px}
.jv-skills dt{color:var(--acc);font:600 12px/1.6 "Cascadia Mono",Consolas,monospace;letter-spacing:.06em;text-transform:uppercase}
.jv-skills dd{margin:0;color:var(--muted);font-size:14px;line-height:1.45}
.jv-skills small{display:block;color:var(--text);font-size:13px}
.jv-voice{list-style:none;margin:0;padding:0;display:flex;flex-direction:column;gap:8px}
.jv-voice li{display:flex;flex-wrap:wrap;align-items:center;gap:10px;padding:10px 12px;border:1px solid var(--line);border-radius:10px}
.jv-voice li.next{border-color:color-mix(in srgb,var(--acc) 60%,transparent)}
.jv-voice li.rec{border-color:var(--acc);box-shadow:0 0 16px color-mix(in srgb,var(--acc) 35%,transparent)}
.jv-voice li.ok .jv-icon{color:#4ade80}
.jv-voice-line{flex:1;min-width:0;color:var(--text)}
.jv-voice-rec{width:100%;color:var(--acc);animation:jv-blink 1s infinite}
.jv-voice-actions{display:flex;gap:10px}
.jv-voice-status{min-height:1.5em;color:var(--text)!important}
.sr-only{position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0 0 0 0)}
@keyframes jv-rot{to{transform:rotate(360deg)}}
@keyframes jv-blink{50%{opacity:.35}}
@keyframes jv-fade{from{opacity:0}}
@keyframes jv-slide{from{transform:translateX(30px);opacity:0}}
@media (max-width:1023px){
  .jv-stage{flex-direction:column;padding:0 16px;gap:8px}
  .jv-core-wrap{--meio:100%}
  .jv-right{display:none}
  .jv-log{position:static;order:2;width:100%;max-height:28vh}
  .jv-core{width:min(70vw,46vh)}
  .jv-clock{display:none}
}
@media (prefers-reduced-motion:reduce){
  .jv-rings g,.jv-dots,.jv-dot{animation:none!important}
  .jv-scrim,.jv-drawer{animation:none}
}
`;
