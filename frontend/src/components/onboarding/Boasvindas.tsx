import { useCallback, useEffect, useRef, useState } from 'react';
import { type Estado, lerAjustes, salvarAjustes } from '../../lib/ajustes';
import { salvarMarca, validarNome } from '../../lib/marca';
import { CSS_CASA } from '../ajustes/css';
import { FormCasa } from '../ajustes/pecas';
import { enviar } from '../CampoNome';
import { SeletorCor } from '../SeletorCor';

// Primeiro uso: cinco passos curtos (nome, cor, microfone, casa, pronto). Tudo já vem com um
// padrão: quem só apertar Avançar termina funcionando, sem Home Assistant.
// Pode ser pulado e não volta depois de concluído ou pulado. Usa um <dialog> nativo,
// que já prende o foco e fecha com Esc. As cores vêm do HUD (--acc, --text, --muted).

const CHAVE = 'assistente.boasvindas';

/** Quem monta usa isto para decidir se abre a tela. */
export function boasvindasConcluida(): boolean {
  try {
    return localStorage.getItem(CHAVE) === '1';
  } catch {
    return false;
  }
}

export type BoasvindasProps = {
  /** Nome do produto, definido no instalador (ex.: "BruninhaAI"). */
  product_name: string;
  /** Nome da assistente, o que se fala para chamar (ex.: "Bruninha"). */
  name: string;
  /** Chamado ao concluir ou pular: quem monta deve desmontar a tela. */
  onFinish: () => void;
};

const PASSOS = ['Nome', 'Cor', 'Microfone', 'Casa', 'Pronto'];

export function Boasvindas({ product_name, name, onFinish }: BoasvindasProps) {
  const [passo, setPasso] = useState(0);
  // só o que a pessoa digitou: o nome salvo pode chegar depois desta tela abrir
  const [digitado, setNome] = useState<string | null>(null);
  const nome = digitado ?? name;
  const [erro, setErro] = useState('');
  const [ocupado, setOcupado] = useState(false);
  const [estado, setEstado] = useState<Estado | null>(null);
  const [semCasa, setSemCasa] = useState('');
  const confirmarCasa = useRef<() => Promise<boolean>>(async () => true);
  const registrarCasa = useCallback((fn: () => Promise<boolean>) => void (confirmarCasa.current = fn), []);
  const ref = useRef<HTMLDialogElement>(null);
  const titulo = useRef<HTMLHeadingElement>(null);
  const ultimo = passo === PASSOS.length - 1;

  useEffect(() => {
    const d = ref.current;
    if (d && !d.open) d.showModal();
    return () => d?.close();
  }, []);

  const lerCasa = useCallback(() => {
    setSemCasa('');
    lerAjustes().then(setEstado).catch((e: Error) => setSemCasa(e.message));
  }, []);
  useEffect(lerCasa, [lerCasa]);

  // A cada passo o foco vai ao título, para o leitor de tela anunciar o conteúdo novo.
  useEffect(() => titulo.current?.focus(), [passo]);

  const concluir = () => {
    try {
      localStorage.setItem(CHAVE, '1');
    } catch {
      /* modo privado: a tela volta na próxima vez */
    }
    onFinish();
  };

  const irPara = (n: number) => (setErro(''), setPasso(n));
  /** Grava o que foi mudado neste passo e segue; se não der, explica e fica. */
  const avancar = async () => {
    if (ultimo) return concluir();
    setErro('');
    setOcupado(true);
    try {
      if (passo === 0 && nome.trim() !== name) {
        const valido = validarNome(nome);
        if (!valido) return setErro('Use de 2 a 24 letras, números ou espaços.');
        await salvarMarca(valido, enviar);
      }
      if (passo === 3 && !(await confirmarCasa.current())) return;
      irPara(passo + 1);
    } catch (e) {
      setErro(`Não consegui salvar: ${(e as Error).message}`);
    } finally {
      setOcupado(false);
    }
  };

  const h = (texto: string) => (
    <h2 id="bv-titulo" ref={titulo} tabIndex={-1}>
      {texto}
    </h2>
  );

  return (
    <dialog
      ref={ref}
      className="bv"
      aria-labelledby="bv-titulo"
      onCancel={(e) => {
        e.preventDefault();
        concluir();
      }}
      // Espaço e Esc aqui dentro não chegam aos atalhos da tela de voz.
      onKeyDown={(e) => e.stopPropagation()}
    >
      <style>{CSS}</style>
      <small>
        {product_name} · Etapa {passo + 1} de {PASSOS.length} · {PASSOS[passo]}
      </small>
      <div className="bv-pontos" aria-hidden>
        {PASSOS.map((p, i) => (
          <span key={p} className={i <= passo ? 'on' : ''} />
        ))}
      </div>

      {passo === 0 && (
        <>
          {h('Como você quer me chamar?')}
          <p>É por esse nome que você me chama por voz. Pode deixar assim ou trocar.</p>
          <input
            className="bv-nome"
            aria-label="Nome da assistente"
            value={nome}
            maxLength={24}
            onChange={(e) => (setNome(e.target.value), setErro(''))}
            onKeyDown={(e) => e.key === 'Enter' && void avancar()}
          />
          <p>Diga: “{validarNome(nome) ?? name}, que horas são?”</p>
        </>
      )}
      {passo === 1 && (
        <>
          {h('Escolha uma cor')}
          <div className="bv-orbe" aria-hidden />
          <SeletorCor />
          <p>Ela aparece no orbe, no ícone e nos destaques.</p>
        </>
      )}
      {passo === 2 && (
        <>
          {h('Vamos testar o microfone')}
          <TesteMicrofone />
          <p className="bv-fino">
            O microfone só escuta depois que você o liga na tela. No modo padrão, o navegador manda esse áudio ao Google ou à
            Microsoft para virar texto; em Configurações dá para mudar.
          </p>
        </>
      )}
      {passo === 3 && (
        <>
          {h('Você usa o Home Assistant?')}
          <p>Com ele eu controlo a casa. Se não usa ou não sabe o que é, só aperte Avançar: o resto funciona igual.</p>
          {estado ? (
            <FormCasa
              opcoes={estado.opcoes}
              salvar={async (novos) => setEstado(await salvarAjustes(novos))}
              confirmar={registrarCasa}
            />
          ) : (
            <p className="bv-status" role="status">
              {semCasa ? <>{semCasa} <button type="button" onClick={lerCasa}>Tentar de novo</button></> : 'Um instante…'}
            </p>
          )}
        </>
      )}
      {ultimo && (
        <>
          {h('Tudo pronto')}
          <p>Clique na esfera para ligar o microfone e diga:</p>
          <p className="bv-frase">“{name}, que horas são?”</p>
          <p className="bv-fino">
            Evite dizer senhas e números de cartão com o microfone ligado. Para mudar qualquer coisa, abra Configurações.
          </p>
        </>
      )}
      <p className="bv-erro" role="alert">{erro}</p>

      <footer>
        {!ultimo && (
          <button type="button" onClick={() => (passo === 3 ? irPara(4) : concluir())}>
            {passo === 3 ? 'Pular este passo' : 'Pular tudo'}
          </button>
        )}
        <span />
        {passo > 0 && (
          <button type="button" onClick={() => irPara(passo - 1)}>
            Voltar
          </button>
        )}
        <button type="button" className="bv-ir" disabled={ocupado} onClick={() => void avancar()}>
          {ultimo ? 'Começar' : ocupado ? 'Aguarde…' : 'Avançar'}
        </button>
      </footer>
    </dialog>
  );
}

/** Liga o microfone só enquanto este passo está aberto e mostra o nível. Nada é guardado. */
function TesteMicrofone() {
  const [estado, setEstado] = useState<'parado' | 'pedindo' | 'ouvindo' | 'erro'>('parado');
  const [ouviu, setOuviu] = useState(false);
  const [erro, setErro] = useState('');
  const barra = useRef<HTMLDivElement>(null);
  const parar = useRef<() => void>(() => {});
  const vivo = useRef(true);

  useEffect(() => {
    vivo.current = true;
    return () => {
      vivo.current = false;
      parar.current();
    };
  }, []);

  const testar = async () => {
    setEstado('pedindo');
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      const desligar = () => stream.getTracks().forEach((t) => t.stop());
      if (!vivo.current) return desligar(); // saiu do passo enquanto pedia permissão
      const ctx = new AudioContext();
      const an = ctx.createAnalyser();
      an.fftSize = 1024;
      ctx.createMediaStreamSource(stream).connect(an);
      void ctx.resume();
      const buf = new Float32Array(an.fftSize);
      // 10 leituras por segundo bastam para uma barra e pesam pouco em PC fraco.
      const id = window.setInterval(() => {
        an.getFloatTimeDomainData(buf);
        let s = 0;
        for (const x of buf) s += x * x;
        const nivel = Math.min(1, Math.sqrt(s / buf.length) * 8);
        const pct = Math.round(nivel * 100);
        const el = barra.current;
        if (el) {
          el.style.setProperty('--nivel', String(nivel));
          el.setAttribute('aria-valuenow', String(pct));
        }
        if (pct >= 25) setOuviu(true);
      }, 100);
      parar.current = () => {
        clearInterval(id);
        desligar();
        void ctx.close();
      };
      setEstado('ouvindo');
    } catch (e) {
      if (!vivo.current) return;
      const tipo = (e as Error).name;
      setErro(
        tipo === 'NotAllowedError'
          ? 'O acesso ao microfone foi bloqueado. Libere nas permissões do navegador ou do Windows e tente de novo.'
          : tipo === 'NotFoundError'
            ? 'Nenhum microfone encontrado. Conecte um e tente de novo.'
            : 'Não consegui abrir o microfone. Feche outros programas que o usam e tente de novo.',
      );
      setEstado('erro');
    }
  };

  return (
    <>
      <p>Clique em testar, permita o acesso e fale qualquer coisa. A barra deve se mexer.</p>
      <div ref={barra} className="bv-barra" role="meter" aria-label="Nível do microfone" aria-valuemin={0} aria-valuemax={100} aria-valuenow={0}>
        <div />
      </div>
      {estado !== 'ouvindo' && (
        <button type="button" onClick={() => void testar()} disabled={estado === 'pedindo'}>
          {estado === 'pedindo' ? 'Aguardando permissão…' : estado === 'erro' ? 'Tentar de novo' : 'Testar microfone'}
        </button>
      )}
      <p className="bv-status" role="status">
        {estado === 'erro' ? erro : ouviu ? 'Estou ouvindo você. Microfone funcionando.' : estado === 'ouvindo' ? 'Fale agora…' : ''}
      </p>
    </>
  );
}

const CSS = `${CSS_CASA}
.bv{box-sizing:border-box;margin:auto;width:min(560px,calc(100% - 32px));max-height:calc(100% - 32px);overflow-y:auto;
  flex-direction:column;gap:12px;padding:24px 28px;border-radius:14px;border:1px solid color-mix(in srgb,var(--acc,#2f9bff) 45%,transparent);
  background:color-mix(in srgb,var(--acc,#2f9bff) 7%,#08080c);color:var(--text,#f6f6f8);font:16px/1.55 "Segoe UI Variable","Segoe UI",system-ui,sans-serif;
  box-shadow:0 10px 40px rgba(0,0,0,.6)}
.bv[open]{display:flex}
.bv::backdrop{background:rgba(0,0,0,.7)}
.bv *{box-sizing:border-box}
.bv>*{flex:none}
.bv h2{margin:0;font:600 18px/1.3 "Cascadia Mono",Consolas,monospace;letter-spacing:.08em;color:var(--acc,#2f9bff)}
.bv h2:focus{outline:none}
.bv p,.bv ul{margin:0}
.bv ul{padding-left:20px;display:flex;flex-direction:column;gap:8px}
.bv>small{font-size:13px;color:var(--muted,#a8a8b0)}
.bv-pontos{display:flex;gap:6px}
.bv-pontos span{width:32px;height:4px;border-radius:2px;background:rgba(255,255,255,.18)}
.bv-pontos .on{background:var(--acc,#2f9bff)}
.bv-nome,.bv-frase{text-align:center;font-weight:700;overflow-wrap:anywhere}
.bv-nome{font-size:40px;line-height:1.2;letter-spacing:.06em}
.bv-frase{font-size:24px;padding:14px;border:1px dashed var(--acc,#2f9bff);border-radius:12px}
input.bv-nome{width:100%;padding:6px 10px}
.bv input:not([type=color]),.bv select{width:100%;min-height:44px;padding:0 12px;border-radius:10px;border:1px solid rgba(255,255,255,.35);
  background:rgba(255,255,255,.05);color:inherit;font:inherit}
.bv input.bv-nome{font-weight:700;font-size:clamp(24px,8vw,38px);min-height:64px}
.bv input:focus-visible,.bv summary:focus-visible{outline:2px solid var(--text,#f6f6f8);outline-offset:2px}
.bv-orbe{align-self:center;width:96px;height:96px;border-radius:50%;
  background:radial-gradient(circle,#fff 0 10%,var(--acc,#2f9bff) 24%,transparent 27% 40%,var(--acc,#2f9bff) 42% 46%,transparent 49% 60%,var(--acc,#2f9bff) 62% 64%,transparent 67%);
  box-shadow:0 0 36px color-mix(in srgb,var(--acc,#2f9bff) 45%,transparent)}
.bv-fino,.bv .cfg-dica{font-size:14px;color:var(--muted,#a8a8b0)}
.bv-erro,.bv .cfg-erro{color:#ff9aa5}
.bv-erro:empty{display:none}
.bv-barra{height:18px;border-radius:9px;overflow:hidden;background:rgba(255,255,255,.12)}
.bv-barra div{height:100%;background:var(--acc,#2f9bff);transform-origin:left;transform:scaleX(var(--nivel,0));transition:transform .1s linear}
.bv-status{min-height:1.55em}
.bv button{min-height:44px;min-width:88px;padding:0 18px;border-radius:10px;border:1px solid rgba(255,255,255,.35);
  background:transparent;color:var(--text,#f6f6f8);font:inherit;cursor:pointer}
.bv button:hover:not(:disabled){border-color:var(--acc,#2f9bff)}
.bv button:focus-visible{outline:2px solid var(--text,#f6f6f8);outline-offset:2px}
.bv button:disabled{opacity:.6;cursor:default}
.bv button.bv-ir{border-color:var(--acc,#2f9bff);background:color-mix(in srgb,var(--acc,#2f9bff) 25%,transparent)}
.bv footer{display:flex;flex-wrap:wrap;gap:10px}
.bv footer span{flex:1}
@media (max-width:480px){.bv footer button{flex:1 1 auto}.bv footer span{flex:0 0 0}}
`;
