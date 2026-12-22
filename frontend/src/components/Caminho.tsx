import { useEffect, useRef, useState } from 'react';
import { Brain, House, Keyboard, Mic, Monitor, ShieldCheck, Volume2, Zap } from 'lucide-react';

type Passo = { kind: string; name: string; state: 'agora' | 'ok' | 'passou' | 'erro'; ms: number };
export type Trajeto = { id: number; running: boolean; steps: Passo[] };

const TIPO: Record<string, [string, typeof Brain]> = {
  casa: ['Casa', House],
  modelo: ['Modelo', Brain],
  pc: ['Computador', Monitor],
  regra: ['Resposta direta', Zap],
  trava: ['Segurança', ShieldCheck],
};
const RESULTADO = { agora: 'trabalhando…', ok: '', passou: 'passou adiante', erro: 'falhou' };

/** Silêncio que encerra a interação: o desenho volta ao começo. */
const SILENCIO_MS = 30_000;

export const tempo = (ms: number) => (ms < 1000 ? `${ms} ms` : `${(ms / 1000).toFixed(1).replace('.', ',')} s`);
export const curto = (nome: string) => nome.split('/').pop() || nome;

/** O caminho de uma interação, de cima para baixo: voz, quem tentou, quem resolveu, fala.
 * Ela começa no pedido e só termina quando a assistente para de falar. */
export function Caminho({ url, headers, fase, digitado, stt, tts }: {
  url: string; headers: () => HeadersInit; fase: string; digitado: boolean; stt: string; tts: string;
}) {
  const [t, setT] = useState<Trajeto | null>(null);
  const inicio = useRef(0);
  const [total, setTotal] = useState(0);
  const [limpo, setLimpo] = useState(true);
  const visto = useRef<number | null>(null);
  const [anterior, setAnterior] = useState(-1);
  useEffect(() => {
    if (fase === 'thinking' && !inicio.current) {
      inicio.current = Date.now();
      setAnterior(t?.id ?? -1); // o caminho antigo sai da tela já
      setTotal(0);
    } else if (fase !== 'thinking' && fase !== 'speaking' && inicio.current) {
      setTotal(Date.now() - inicio.current);
      inicio.current = 0;
    }
  }, [fase, t?.id]);
  const ativo = fase === 'thinking' || fase === 'speaking' || !!t?.running;
  useEffect(() => {
    let vivo = true;
    const ler = () =>
      fetch(url, { headers: headers() })
        .then((r) => (r.ok ? r.json() : null))
        .then((d) => vivo && d && setT(d))
        .catch(() => undefined);
    ler();
    const id = setInterval(ler, ativo ? 500 : 5000);
    return () => { vivo = false; clearInterval(id); };
  }, [url, headers, ativo]);

  useEffect(() => {
    const novo = visto.current !== null && t !== null && t.id !== visto.current;
    if (t) visto.current = t.id;
    if (ativo || novo) setLimpo(false);
    if (ativo) return;
    const id = setTimeout(() => setLimpo(true), SILENCIO_MS);
    return () => clearTimeout(id);
  }, [ativo, t?.id]);

  const passos = limpo && !ativo ? [] : fase === 'thinking' && t?.id === anterior ? [] : t?.steps ?? [];
  const no = (chave: string, Icone: typeof Brain, tipo: string, nome: string, estado: string, fim = '') => (
    <li key={chave} className={`cm-no cm-${estado}`}>
      <span className="cm-bola"><Icone size={13} aria-hidden /></span>
      <span className="cm-txt"><small>{tipo}</small><b title={nome}>{curto(nome)}</b></span>
      <span className="cm-fim">{fim}</span>
    </li>
  );
  if (limpo && !ativo) return <p className="jv-hint">Esperando você chamar. O caminho aparece aqui.</p>;
  return (
    <>
      <style>{CSS}</style>
      <ol className="cm">
        {digitado
          ? no('entrada', Keyboard, 'Entrada', 'Texto digitado', 'ok')
          : no('entrada', Mic, 'Sua voz virou texto', stt, 'ok')}
        {passos.map((p, i) => {
          const [tipo, Icone] = TIPO[p.kind] ?? TIPO.modelo;
          return no(`${t?.id}-${i}`, Icone, tipo, p.name, p.state, [RESULTADO[p.state], p.ms ? tempo(p.ms) : ''].filter(Boolean).join(' · '));
        })}
        {no('fala', Volume2, 'Texto para voz', tts, fase === 'speaking' ? 'agora' : t?.running || fase === 'thinking' ? 'espera' : 'ok',
          fase === 'speaking' ? 'falando…' : !ativo && total ? `fim · ${tempo(total)}` : '')}
      </ol>
    </>
  );
}

const CSS = `
.cm{list-style:none;margin:0;padding:0}
.cm-no{position:relative;display:flex;align-items:center;gap:10px;padding:0 0 8px}
.cm-no:last-child{padding-bottom:2px}
.cm-no:not(:last-child)::after{content:"";position:absolute;left:11px;top:24px;bottom:0;width:2px;background:var(--acc);opacity:.45}
.cm-bola{flex:none;display:grid;place-items:center;width:24px;height:24px;border-radius:50%;border:1.5px solid var(--acc);color:var(--acc)}
.cm-txt{flex:1;min-width:0;display:flex;flex-direction:column;line-height:1.2}
.cm-txt small{font-size:10px;opacity:.65}
.cm-txt b{font-size:12.5px;font-weight:500;color:#fff;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.cm-fim{flex:none;font-size:10.5px;opacity:.75;text-align:right}
.cm-ok .cm-bola{background:color-mix(in srgb,var(--acc) 22%,transparent)}
.cm-agora .cm-bola{background:var(--acc);color:#fff;box-shadow:0 0 12px var(--acc)}
.cm-passou,.cm-espera{opacity:.5}
.cm-passou .cm-bola{border-style:dashed}
.cm-erro .cm-bola{border-color:#ffb020;color:#ffb020}
.cm-erro .cm-fim{color:#ffb020;opacity:1}
`;
