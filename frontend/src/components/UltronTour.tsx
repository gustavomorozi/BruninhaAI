import { useEffect, useRef, useState } from 'react';
import { Check, Mic, Square } from 'lucide-react';
import { authHeaders } from '../lib/api';
import { falarNome, useMarca } from '../lib/marca';

/** First-run tour of the Ultron window; step VOICE records the owner's voiceprint. */
export const VOICE = 4;
const MAX_MS = 10000;

type Clip = { blob: Blob; secs: number };
type Voice = { lines: string[]; enrolled: boolean } | null;

// What Ultron can do, grouped, with something to say for each (matches its tools).
const skills = (NOME: string): Array<[string, string, string]> => [
  ['Dia a dia', 'Clima, busca na web, notícias, lembretes, seu Google Agenda, um resumo da manhã', `“${NOME}, me lembre às 6 de ligar para a mamãe”`],
  ['E-mail', 'Lê seus e-mails não lidos do Gmail e rascunha respostas; nada é enviado até você dizer sim', `“${NOME}, tem e-mail novo?”`],
  ['Seu PC', 'Abre e fecha apps e sites, encontra e move arquivos, controla música e volume, brilho, bloqueio, suspensão, apps de inicialização e limpa arquivos temporários', `“${NOME}, abra o Spotify e aumente o volume”`],
  ['Tela e navegador', 'Lê o que está na sua tela e controla um navegador (abrir, clicar, digitar, ler páginas)', `“${NOME}, o que tem na minha tela?”`],
  ['Sistema', 'Uso de CPU, memória, gráficos e apps em tempo real; uma verificação completa do sistema com nota em porcentagem', `“${NOME}, faça uma verificação do sistema”`],
  ['Memória', 'Lembra fatos que você conta, relembra ou esquece quando você pedir', `“${NOME}, lembre que eu moro em Pune”`],
  ['Ela mesma', 'Executa seus próprios testes de regressão, verifica a saúde do seu PC e se reinicia', `“${NOME}, execute um autoteste”`],
  ['Segurança', 'Reconhecimento de bug bounty em programas para os quais você tem autorização, com achados e relatório', `“${NOME}, inicie um bug bounty em example.com”`],
  ['Sua voz', 'Responde só à sua voz depois que a aprende. Redefina quando quiser em Configurações', `“${NOME}, aprenda minha voz” · “esqueça minha voz”`],
];

export function UltronTour({ start, onClose }: { start: number; onClose: () => void }) {
  const { name: NOME } = useMarca();
  const [step, setStep] = useState(start);
  const [voice, setVoice] = useState<Voice>(null);
  useEffect(() => {
    fetch('/v1/ultron/voice', { headers: authHeaders() })
      .then((r) => (r.ok ? r.json() : null))
      .then((d) => d && setVoice(d))
      .catch(() => undefined);
  }, []);
  const steps = ['Boas-vindas', 'Conversa', 'O que eu faço', 'Sua tela', 'Sua voz', 'Pronto'];
  const last = step === steps.length - 1;
  // Skipping or finishing without a voiceprint still asks for one (it's what keeps
  // Ultron from obeying its own voice, videos and other people). "Later" on that step closes.
  const close = () => (voice && !voice.enrolled && step !== VOICE ? setStep(VOICE) : onClose());
  return (
    <div className="jv-scrim jv-tour-scrim">
      <section className="jv-panel jv-tour" role="dialog" aria-modal="true" aria-label={`Configuração: ${steps[step]}`}>
        <div className="jv-tour-dots" aria-hidden>
          {steps.map((s, i) => <span key={s} className={i === step ? 'on' : i < step ? 'done' : ''} />)}
        </div>
        <small className="jv-tour-count">Etapa {step + 1} de {steps.length} · {steps[step]}</small>
        {step === 0 && (
          <>
            <h2>Eu sou a {NOME}</h2>
            <p>Sua assistente neste PC. Respondo perguntas, controlo seu PC, leio seu e-mail, crio lembretes e verifico seu sistema, tudo por voz.</p>
            <p>Esta configuração rápida mostra como tudo funciona e aprende sua voz, para que eu só obedeça a você. Leva cerca de um minuto.</p>
          </>
        )}
        {step === 1 && (
          <>
            <h2>Falando comigo</h2>
            <ul>
              <li>Diga <b>“{NOME}”</b> junto do pedido. Toda frase precisa ter “{NOME}”.</li>
              <li>Pressione <kbd>Espaço</kbd>, clique na esfera ou ative o <b>Mãos livres</b> para eu ouvir sem você apertar nada.</li>
              <li>Fale por cima de mim, ou diga <b>“stop”</b>, para me interromper.</li>
              <li>Prefere digitar? Use a caixa na parte de baixo.</li>
              <li>Tudo o que envia, apaga, paga ou publica espera o seu <b>“sim”</b>.</li>
            </ul>
          </>
        )}
        {step === 2 && (
          <>
            <h2>O que eu faço</h2>
            <dl className="jv-skills">
              {skills(NOME).map(([name, what, ex]) => (
                <div key={name}>
                  <dt>{name}</dt>
                  <dd>{what}<small>{ex}</small></dd>
                </div>
              ))}
            </dl>
          </>
        )}
        {step === 3 && (
          <>
            <h2>Sua tela</h2>
            <ul>
              <li><b>Esquerda:</b> a transcrição do que dissemos.</li>
              <li><b>Direita:</b> Sistema (CPU, memória, gráficos, velocidade do cérebro), Agora (o que estou fazendo) e Autoteste.</li>
              <li>Clique no título de um cartão para recolhê-lo.</li>
              <li><b>Canto superior direito:</b> tudo o que eu fiz e as Configurações. Nas Configurações você pode redefinir sua voz e rever este tour.</li>
            </ul>
          </>
        )}
        {step === VOICE && <VoiceSetup voice={voice} setVoice={setVoice} />}
        {last && (
          <>
            <h2>Tudo pronto</h2>
            <p>Experimente dizer:</p>
            <ul>
              <li>“{NOME}, como está o clima?”</li>
              <li>“{NOME}, faça uma verificação do sistema.”</li>
              <li>“{NOME}, me lembre daqui a dez minutos de me alongar.”</li>
            </ul>
            <p>Pressione <kbd>Espaço</kbd> ou ative o <b>Mãos livres</b> abaixo da esfera para eu começar a ouvir.</p>
          </>
        )}
        <footer className="jv-tour-foot">
          {!last && <button className="jv-reset" onClick={step === VOICE ? onClose : close}>{step === VOICE ? 'Depois' : 'Pular configuração'}</button>}
          <span />
          {step > 0 && <button className="jv-reset" onClick={() => setStep(step - 1)}>Voltar</button>}
          <button className="jv-reset jv-go" onClick={() => (last ? close() : setStep(step + 1))} autoFocus>
            {last ? 'Concluir' : 'Próximo'}
          </button>
        </footer>
      </section>
    </div>
  );
}

function VoiceSetup({ voice, setVoice }: { voice: Voice; setVoice: (v: Voice) => void }) {
  const lines = voice?.lines ?? [];
  const enrolled = !!voice?.enrolled;
  const setEnrolled = (e: boolean) => setVoice({ lines, enrolled: e });
  const [clips, setClips] = useState<(Clip | null)[]>([null, null, null]);
  const [rec, setRec] = useState<number | null>(null); // line being recorded
  const [secs, setSecs] = useState(0);
  const [status, setStatus] = useState('');
  const recRef = useRef<{ r: MediaRecorder; stream: MediaStream; t0: number; timer: number } | null>(null);

  useEffect(() => () => recRef.current?.stream.getTracks().forEach((t) => t.stop()), []);

  const stop = () => recRef.current?.r.state === 'recording' && recRef.current.r.stop();

  const record = async (i: number) => {
    if (rec !== null) return stop();
    setStatus('');
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } });
      const r = new MediaRecorder(stream);
      const parts: Blob[] = [];
      r.ondataavailable = (e) => e.data.size && parts.push(e.data);
      const t0 = performance.now();
      r.onstop = () => {
        clearInterval(recRef.current?.timer);
        stream.getTracks().forEach((t) => t.stop());
        const s = (performance.now() - t0) / 1000;
        recRef.current = null;
        setRec(null);
        if (s < 1.5) return setStatus('Ficou curto demais. Pressione gravar, leia a frase inteira e depois pare.');
        setClips((c) => c.map((x, j) => (j === i ? { blob: new Blob(parts, { type: r.mimeType }), secs: s } : x)));
      };
      r.start();
      const timer = window.setInterval(() => {
        const ms = performance.now() - t0;
        setSecs(ms / 1000);
        if (ms > MAX_MS) r.stop();
      }, 100);
      recRef.current = { r, stream, t0, timer };
      setSecs(0);
      setRec(i);
    } catch (e) {
      setStatus(`Microfone indisponível: ${(e as Error).message}`);
    }
  };

  const save = async () => {
    const form = new FormData();
    clips.forEach((c, i) => c && form.append(`clip${i}`, c.blob, `clip${i}.webm`));
    setStatus('Aprendendo sua voz…');
    try {
      const r = await fetch('/v1/ultron/voice', { method: 'POST', headers: authHeaders(), body: form });
      const d = await r.json().catch(() => ({}));
      if (!r.ok) throw new Error(d.detail || `erro ${r.status}`);
      setEnrolled(true);
      setClips([null, null, null]);
      setStatus('Pronto. A partir de agora só obedeço à sua voz.');
    } catch (e) {
      setStatus(`Não consegui salvar: ${(e as Error).message}`);
    }
  };

  const forget = async () => {
    await fetch('/v1/ultron/voice', { method: 'DELETE', headers: authHeaders() }).catch(() => undefined);
    setEnrolled(false);
    setStatus('Esquecida. Respondo a qualquer voz até você gravar de novo.');
  };

  const next = clips.findIndex((c) => !c);
  return (
    <>
      <h2>Sua voz</h2>
      <p>
        {enrolled
          ? 'Eu já conheço sua voz. Grave de novo para substituí-la.'
          : 'Leia cada frase em voz alta, com sua voz normal. Eu uso as gravações para distinguir você da minha própria voz, de vídeos e de outras pessoas.'}
      </p>
      <ol className="jv-voice">
        {(lines.length ? lines : ['…', '…', '…']).map((line, i) => (
          <li key={i} className={rec === i ? 'rec' : clips[i] ? 'ok' : i === next ? 'next' : ''}>
            <span className="jv-voice-line">“{falarNome(line)}”</span>
            <button
              className="jv-icon"
              onClick={() => void record(i)}
              disabled={!lines.length || (rec !== null && rec !== i)}
              aria-label={rec === i ? 'Parar gravação' : clips[i] ? 'Gravar de novo' : 'Gravar'}
            >
              {rec === i ? <Square size={16} /> : clips[i] ? <Check size={16} /> : <Mic size={16} />}
            </button>
            {rec === i && <small className="jv-voice-rec">● Gravando {secs.toFixed(1)} s · clique para parar</small>}
          </li>
        ))}
      </ol>
      <div className="jv-voice-actions">
        <button className="jv-reset jv-go" onClick={() => void save()} disabled={next !== -1 || rec !== null}>
          Salvar como minha voz
        </button>
        {enrolled && <button className="jv-reset" onClick={() => void forget()}>Redefinir minha voz</button>}
      </div>
      <p className="jv-voice-status" role="status">{status}</p>
    </>
  );
}
