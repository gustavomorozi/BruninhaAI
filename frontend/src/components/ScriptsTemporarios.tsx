import { useCallback, useEffect, useRef, useState } from 'react';
import { ArrowUp, Code, House, Pencil, Play, Plus, Send, Trash2, Undo2, X } from 'lucide-react';

/** Aba dos scripts temporários: à esquerda a pessoa e a assistente montam juntas; à direita, os guardados. */

interface Rascunho {
  em: string;
  nome: string;
  passos: string[];
  sugestao: string[];
  conversa: { de: 'eu' | 'ela'; texto: string }[];
  /** Skills lidas para a última resposta. */
  consultou?: string[];
  /** O que o agente está consultando para a última fala. */
  etapas?: string[];
  /** Respostas prontas para a dúvida dele. */
  opcoes?: string[];
  /** Aparelho, cômodo e comando de cada passo. */
  onde?: string[];
  codigo?: string;
}
interface Script {
  id: string;
  nome: string;
  /** O que a pessoa fala para ativar. */
  frases?: string[];
  grupo: string;
  passos: string[];
  no_ha: boolean;
  desfaz: boolean;
  onde?: string[];
  rodando: boolean;
  codigo?: string;
}
interface Estado {
  modo?: 'criar' | 'fazer';
  ordem?: {
    texto: string; passos: string[]; onde: string[]; situacao: string; etapas?: string[]; opcoes?: string[]; fazendo?: number;
  } | null;
  rascunho: Rascunho | null;
  scripts: Script[];
  grupos: string[];
  lixeira: string;
  modelo?: {
    id: string; nome: string; modelo: string; usado: { nome: string; reserva: boolean };
    opcoes: { id: string; nome: string; pronta: boolean; padrao?: string }[];
  };
  skills?: { fonte: string; situacao?: string; lista: { nome: string; sobre: string; ligada: boolean; trancada: boolean }[] };
  ha: boolean;
}

const URL_API = '/v1/ultron/scripts';

/** "criar script temporário", "ative o modo script", "abre os scripts temporários": abre a aba. Mais nada abre. */
export function pedeScripts(frase: string): boolean {
  const t = frase.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
  if (/\b(?:nao|nunca)\b/.test(t)) return false;
  return (
    /\b(?:cri\w+|faz\w*|faca|mont\w+|abr\w+|mostr\w+)\b.{0,20}\b(?:e?scripts?|e?scrip|e?strips?|clip(?:e|es|s)?|crip\w*|esquip\w*) temporarios?\b/.test(t) ||
    /\b(?:ativ\w+|abr\w+|entr\w+|lig\w+|inici\w+)\b.{0,12}\bmodo (?:de )?e?scripts?\b/.test(t)
  );
}

export function porGrupo(scripts: Script[], grupos: string[]): [string, Script[]][] {
  const ordem = [...grupos, ...scripts.map((s) => s.grupo).filter((g) => !grupos.includes(g))];
  return [...new Set(ordem)]
    .map((g): [string, Script[]] => [g, scripts.filter((s) => s.grupo === g)])
    .filter(([, l]) => l.length > 0);
}

/** O código que iria para o Home Assistant, com as linhas novas em destaque enquanto a lista cresce. */
function Codigo({ texto }: { texto: string }) {
  const [copiado, setCopiado] = useState(false);
  const antes = useRef<string[]>([]);
  const linhas = texto.split('\n');
  const velhas = antes.current;
  useEffect(() => {
    antes.current = texto.split('\n');
  }, [texto]);
  return (
    <div className="st-codigo">
      <pre aria-label="Código do script">
        {linhas.map((l, i) => (
          <code key={`${i}-${l}`} className={velhas.length && velhas[i] !== l ? 'st-nova' : undefined}>{l + '\n'}</code>
        ))}
      </pre>
      <button
        onClick={() =>
          void navigator.clipboard.writeText(texto).then(() => {
            setCopiado(true);
            window.setTimeout(() => setCopiado(false), 2000);
          })
        }
      >
        {copiado ? 'Copiado' : 'Copiar código'}
      </button>
    </div>
  );
}

export function ScriptsTemporarios(p: {
  aberta: boolean;
  nome: string;
  /** Muda a cada fala: a lista se atualiza na hora. */
  vez: number;
  /** O que a pessoa está falando agora, enquanto a voz vira texto. */
  ouvindo?: string;
  pensando?: boolean;
  onFalar: (texto: string) => void;
  onMontando: (montando: boolean) => void;
}) {
  const { aberta, onMontando } = p;
  const [est, setEst] = useState<Estado | null>(null);
  const [erro, setErro] = useState(false);
  const [aviso, setAviso] = useState('');
  const [texto, setTexto] = useState('');
  const [nome, setNome] = useState('');
  const [ordem, setOrdem] = useState('');
  const [versao, setVersao] = useState<string | null>(null);
  const [fonte, setFonte] = useState<string | null>(null);
  const [mudando, setMudando] = useState<{ n: number; texto: string } | null>(null);
  const [certeza, setCerteza] = useState(''); // "enviar:cinema": espera o segundo toque
  const [ocupado, setOcupado] = useState(false);
  const [verCodigo, setVerCodigo] = useState('');
  const fim = useRef<HTMLDivElement>(null);

  const ler = useCallback(async () => {
    try {
      const r = await fetch(URL_API);
      if (!r.ok) throw new Error(String(r.status));
      setEst((await r.json()) as Estado);
      setErro(false);
    } catch {
      setErro(true);
    }
  }, []);
  useEffect(() => {
    if (!aberta) return;
    void ler();
    const t = window.setInterval(() => void ler(), 1500);
    return () => window.clearInterval(t);
  }, [aberta, ler, p.vez]);

  // ao abrir a aba, busca as IAs que o Home Assistant tem agora
  useEffect(() => {
    if (!aberta) return;
    void fetch(URL_API, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ acao: 'modelos' }) }).catch(() => {});
  }, [aberta]);

  const fazer = est?.modo === 'fazer';
  const r = est?.rascunho ?? null;
  const falas = r?.conversa.length ?? 0;
  const montando = aberta; // nesta aba, depois de uma pergunta ("Qual filme?"), ela espera mais pela resposta
  useEffect(() => {
    onMontando(montando);
  }, [montando, onMontando]);
  // Com chaves: o Chrome novo devolve uma promessa aqui, e o React a tomaria por função de limpeza.
  useEffect(() => {
    void fim.current?.scrollIntoView?.({ block: 'nearest' });
  }, [falas, p.ouvindo, p.pensando, r?.etapas?.length]);
  useEffect(() => setNome(r?.nome ?? ''), [r?.nome]);

  const agir = async (corpo: Record<string, unknown>) => {
    setOcupado(true);
    setCerteza('');
    try {
      const resp = await fetch(URL_API, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(corpo),
      });
      const d = (await resp.json()) as { fala?: string };
      setAviso(resp.ok ? d.fala || '' : 'Não deu certo. Tente de novo.');
    } catch {
      setAviso('Não consegui falar com o programa. Tente de novo.');
    }
    await ler();
    setOcupado(false);
  };
  /** Enviar e excluir pedem um segundo toque. */
  const comCerteza = (acao: string, s: Script) =>
    certeza === `${acao}:${s.id}` ? void agir({ acao, id: s.id }) : setCerteza(`${acao}:${s.id}`);

  const aoVivo = (p.ouvindo || p.pensando) && (
    <p className={p.ouvindo ? 'st-eu st-ouvindo' : 'st-ela st-ouvindo'} aria-live="off">{p.ouvindo || 'Pensando...'}</p>
  );

  const etapas = (lista?: string[]) => !!lista?.length && (
    <ul className="st-etapas" aria-label="O que ela consultou">{lista.map((x, i) => <li key={i}>{x}</li>)}</ul>
  );
  const respostas = (lista?: string[]) => !!lista?.length && (
    <div className="st-opcoes" role="group" aria-label="Respostas">
      {lista.map((x) => <button key={x} disabled={ocupado || p.pensando} onClick={() => p.onFalar(x)}>{x}</button>)}
    </div>
  );

  return (
    <div className="st">
      <style>{CSS}</style>
      <section className="st-caixa st-montar" aria-label="Montar um script">
        <div className="st-modos" role="group" aria-label="O que fazer">
          <button aria-pressed={!fazer} disabled={ocupado} onClick={() => void agir({ acao: 'modo', modo: 'criar' })}>Criar script</button>
          <button aria-pressed={fazer} disabled={ocupado} onClick={() => void agir({ acao: 'modo', modo: 'fazer' })}>Fazer agora</button>
        </div>
        {est?.modelo && (
          <div className="st-modelo">
            <label htmlFor="st-qual-modelo">Modelo que ela usa aqui</label>
            <select id="st-qual-modelo" value={est.modelo.id} disabled={ocupado}
              onChange={(e) => (setVersao(null), void agir({ acao: 'modelo', id: e.target.value }))}>
              {!est.modelo.opcoes.some((o) => o.id === est.modelo?.id) && <option value={est.modelo.id}>{est.modelo.nome}</option>}
              {est.modelo.opcoes.map((o) => (
                <option key={o.id} value={o.id} disabled={!o.pronta}>{o.nome}{o.pronta ? '' : ' (falta a chave)'}</option>
              ))}
            </select>
            {est.modelo.id.startsWith('nuvem:') && (
              <form className="st-linha" onSubmit={(e) => {
                e.preventDefault();
                void agir({ acao: 'modelo', id: est.modelo?.id, modelo: versao ?? est.modelo?.modelo ?? '' });
                setVersao(null);
              }}>
                <input aria-label="Nome do modelo" value={versao ?? est.modelo.modelo} onChange={(e) => setVersao(e.target.value)}
                  placeholder={est.modelo.opcoes.find((o) => o.id === est.modelo?.id)?.padrao || 'Nome do modelo'} />
                <button disabled={ocupado}>Usar</button>
              </form>
            )}
            {est.modelo.usado.nome && (
              <small role="status">Última resposta: {est.modelo.usado.nome}{est.modelo.usado.reserva && ' (reserva: o escolhido não respondeu)'}</small>
            )}
          </div>
        )}
        <h2>{fazer ? 'Peça, e ela faz e confere' : r ? 'Montando juntos' : 'O que é um script temporário?'}</h2>
        {fazer ? (
          <>
            <p>
              Fale ou escreva o que quer. A {p.nome} consulta a casa e as suas skills, faz na hora, olha no aparelho se deu certo e, se
              falhar, tenta uma vez de outro jeito. Nada é guardado.
            </p>
            {r && <p className="st-vazio">O script que você estava montando continua em Criar script.</p>}
            <form
              className="st-linha"
              onSubmit={(e) => {
                e.preventDefault();
                if (ordem.trim()) p.onFalar(est?.ordem?.opcoes?.length ? ordem.trim() : `faz agora: ${ordem.trim()}`);
                setOrdem('');
              }}
            >
              <input value={ordem} onChange={(e) => setOrdem(e.target.value)} aria-label="Ordem para agora" placeholder="Abrir um filme no Stremio da TV" />
              <button className="st-forte" disabled={p.pensando}>Fazer agora</button>
            </form>
            {aoVivo && <div className="st-conversa st-so-agora">{aoVivo}</div>}
            {est?.ordem && (
              <div className="st-ordem" role="status">
                <b>{est.ordem.texto}</b>
                {etapas(est.ordem.etapas)}
                <ol className="st-passos">
                  {est.ordem.passos.map((x, i) => (
                    <li key={`${i}-${x}`} className={est.ordem?.fazendo === i ? 'st-fazendo' : undefined}>
                      <span>{x}{est.ordem?.onde[i] && <small>{est.ordem.onde[i]}</small>}</span>
                    </li>
                  ))}
                </ol>
                <p>{est.ordem.situacao}</p>
                {respostas(est.ordem.opcoes)}
              </div>
            )}
            <p className="st-vazio">Portão, porta, fechadura, alarme, câmera, gás e internet ficam de fora também aqui.</p>
          </>
        ) : !r ? (
          <>
            {aoVivo && <div className="st-conversa st-so-agora">{aoVivo}</div>}
            <p>
              É uma lista de ações da casa com um nome só. Você diz o nome e a {p.nome} faz tudo, na ordem. Ele fica guardado
              com ela, fora do Home Assistant, até você decidir enviar.
            </p>
            <ul className="st-frases">
              <li><b>Criar script temporário</b> começa um novo</li>
              <li><b>{p.nome}, cinema</b> usa o script chamado cinema</li>
              <li><b>Eu vou falar cheguei cansado</b> define a frase que ativa</li>
              <li><b>Você fala descansa um pouco</b> é o que ela vai dizer</li>
              <li><b>Toca no projetor</b>, <b>muda o ar para 20</b>, <b>tira as fitas</b> ou <b>desfaz</b> muda a lista</li>
              <li><b>Só isso</b> termina, e ela pergunta se pode guardar</li>
            </ul>
            <button className="st-forte" onClick={() => p.onFalar('Criar script temporário')}>
              <Plus size={16} aria-hidden /> Criar script temporário
            </button>
            <h3>Travas de segurança</h3>
            <ul className="st-travas">
              <li>Ela só cria quando você pede e só guarda com o seu sim.</li>
              <li>Portão, porta, fechadura, alarme, câmera, gás, internet e geladeira ficam de fora.</li>
              <li>O ar só aceita de 16 a 30 graus.</li>
              <li>A IA sugere passos, mas não aciona nada enquanto monta.</li>
              <li>No Home Assistant, ela nunca troca nem apaga um script que não saiu daqui.</li>
            </ul>
          </>
        ) : (
          <>
            <div className="st-conversa" role="log" aria-label="Conversa">
              {r.conversa.map((c, i) => (
                <p key={i} className={c.de === 'eu' ? 'st-eu' : 'st-ela'}>{c.texto}</p>
              ))}
              {aoVivo}
              {etapas(r.etapas)}
              <div ref={fim} />
            </div>
            {respostas(r.opcoes)}
            <p className="st-ativa">
              <small>Você fala</small> {r.nome ? <b>“{r.nome}”</b> : <span className="st-vazio">Diga “eu vou falar...” e a frase que ativa.</span>}
            </p>
            <ol className="st-passos" aria-label="Passos">
              {r.passos.map((x, i) => (
                <li key={`${i}-${x}`}>
                  {mudando?.n === i ? (
                    <form
                      className="st-linha st-editar"
                      onSubmit={(e) => {
                        e.preventDefault();
                        void agir({ acao: 'editar_passo', n: i + 1, texto: mudando.texto });
                        setMudando(null);
                      }}
                    >
                      <input autoFocus maxLength={900} aria-label={`Mudar o passo ${i + 1}`} value={mudando.texto}
                        onChange={(e) => setMudando({ n: i, texto: e.target.value })}
                        onKeyDown={(e) => e.key === 'Escape' && setMudando(null)} />
                      <button>Pronto</button>
                    </form>
                  ) : (
                    <>
                      <span>{x}{r.onde?.[i] && <small>{r.onde[i]}</small>}</span>
                      {i > 0 && (
                        <button aria-label={`Subir ${x}`} title="Fazer antes" disabled={ocupado} onClick={() => void agir({ acao: 'subir', n: i + 1 })}>
                          <ArrowUp size={15} aria-hidden />
                        </button>
                      )}
                      <button aria-label={`Mudar ${x}`} title="Mudar" disabled={ocupado} onClick={() => setMudando({ n: i, texto: x })}>
                        <Pencil size={15} aria-hidden />
                      </button>
                    </>
                  )}
                  <button aria-label={`Tirar ${x}`} disabled={ocupado} onClick={() => void agir({ acao: 'tirar', n: i + 1 })}>
                    <X size={15} aria-hidden />
                  </button>
                </li>
              ))}
              {!r.passos.length && <li className="st-vazio">Os passos aparecem aqui enquanto você fala.</li>}
            </ol>
            {!!r.consultou?.length && <p className="st-vazio"><small>Consultei: {r.consultou.join(', ')}</small></p>}
            {r.sugestao.length > 0 && (
              <div className="st-sugestao">
                <p>Sugestão: {r.sugestao.join('; ')}</p>
                <button disabled={ocupado} onClick={() => void agir({ acao: 'sugestao', aceita: true })}>Colocar na lista</button>
                <button disabled={ocupado} onClick={() => void agir({ acao: 'sugestao', aceita: false })}>Deixar de fora</button>
              </div>
            )}
            <form
              className="st-linha"
              onSubmit={(e) => {
                e.preventDefault();
                if (texto.trim()) p.onFalar(texto.trim());
                setTexto('');
              }}
            >
              <input value={texto} onChange={(e) => setTexto(e.target.value)} aria-label="Próximo passo" placeholder="Fale ou digite o próximo passo" />
              <button aria-label="Enviar passo"><Send size={16} aria-hidden /></button>
            </form>
            <div className="st-linha">
              <input value={nome} onChange={(e) => setNome(e.target.value)} maxLength={200} aria-label="Frase que ativa" placeholder="Frase que ativa" />
              <button className="st-forte" disabled={ocupado || !r.passos.length || !nome.trim()} onClick={() => void agir({ acao: 'guardar', nome })}>
                Guardar
              </button>
              <button disabled={ocupado || !r.passos.length} title="Faz tudo uma vez, sem guardar" onClick={() => p.onFalar('faz agora')}>Testar</button>
              <button disabled={ocupado} onClick={() => void agir({ acao: 'cancelar' })}>Cancelar</button>
            </div>
          </>
        )}
      </section>
      <section className="st-caixa st-lista" aria-label="Scripts guardados">
        {r && !fazer && (
          <>
            <h2>Código</h2>
            {r.codigo ? <Codigo texto={r.codigo} /> : <p className="st-vazio">O código aparece aqui assim que entrar o primeiro passo.</p>}
          </>
        )}
        <h2>Guardados</h2>
        <p className="st-aviso" role="status">{erro ? 'Sem contato com o programa. Tentando de novo.' : aviso}</p>
        {est?.lixeira && (
          <button disabled={ocupado} onClick={() => void agir({ acao: 'restaurar' })}>
            <Undo2 size={15} aria-hidden /> Trazer {est.lixeira} de volta
          </button>
        )}
        {est && !est.scripts.length && <p className="st-vazio">Nenhum ainda. Diga “criar script temporário”.</p>}
        {est && porGrupo(est.scripts, est.grupos).map(([grupo, lista]) => (
          <div key={grupo}>
            <h3>{grupo}</h3>
            {lista.map((s) => (
              <article key={s.id}>
                <header>
                  <b>{s.nome}</b>
                  <small>{s.rodando ? 'Rodando' : s.no_ha ? 'Também no Home Assistant' : 'Só aqui'}</small>
                </header>
                {(s.frases?.length ?? 0) > 1 && <p>Você fala: {s.frases?.join(' ou ')}</p>}
                <p>{s.passos.join(' → ')}</p>
                <div className="st-botoes">
                  <button disabled={ocupado || s.rodando} onClick={() => void agir({ acao: 'rodar', id: s.id })}>
                    <Play size={14} aria-hidden /> Usar
                  </button>
                  <button disabled={ocupado || s.no_ha || !est.ha} onClick={() => comCerteza('enviar', s)}>
                    <House size={14} aria-hidden /> {certeza === `enviar:${s.id}` ? 'Confirmar envio' : 'Enviar pro HA'}
                  </button>
                  <button disabled={ocupado || !s.desfaz} onClick={() => void agir({ acao: 'desfazer', id: s.id })}
                    title={s.no_ha ? 'Tira do Home Assistant' : 'Volta à versão anterior'}>
                    <Undo2 size={14} aria-hidden /> Desfazer
                  </button>
                  <button disabled={ocupado || !!r} title={r ? 'Guarde ou cancele o que está montando primeiro' : undefined}
                    onClick={() => void agir({ acao: 'editar', id: s.id })}>
                    <Pencil size={14} aria-hidden /> Editar
                  </button>
                  <button aria-expanded={verCodigo === s.id} onClick={() => setVerCodigo(verCodigo === s.id ? '' : s.id)}>
                    <Code size={14} aria-hidden /> Código
                  </button>
                  <button className="st-perigo" disabled={ocupado} onClick={() => comCerteza('excluir', s)}>
                    <Trash2 size={14} aria-hidden /> {certeza === `excluir:${s.id}` ? 'Confirmar exclusão' : 'Excluir'}
                  </button>
                </div>
                {verCodigo === s.id && s.onde?.some(Boolean) && (
                  <ul className="st-onde">
                    {s.passos.map((x, i) => s.onde?.[i] && <li key={x}>{x}: {s.onde[i]}</li>)}
                  </ul>
                )}
                {verCodigo === s.id && s.codigo && <Codigo texto={s.codigo} />}
              </article>
            ))}
          </div>
        ))}
        {est?.skills && (
          <details className="st-skills">
            <summary>Skills que ela consulta ({est.skills.lista.filter((s) => s.ligada).length} de {est.skills.lista.length})</summary>
            <p>
              Skills são pastas de notas suas (SKILL.md). Ela lê só as ligadas, e só o trecho que tem a ver com o pedido vai para a
              IA. Senhas, chaves, endereços de rede e portão ficam de fora.
            </p>
            <form
              className="st-linha"
              onSubmit={(e) => {
                e.preventDefault();
                void agir({ acao: 'skills', fonte: fonte ?? est.skills?.fonte ?? '' });
                setFonte(null);
              }}
            >
              <input value={fonte ?? est.skills.fonte} onChange={(e) => setFonte(e.target.value)} aria-label="Pasta ou link das skills"
                placeholder="Pasta deste PC ou link do GitHub" />
              <button disabled={ocupado}>{est.skills.fonte && fonte === null ? 'Atualizar' : 'Usar'}</button>
            </form>
            {est.skills.situacao && <p role="status">{est.skills.situacao}</p>}
            <ul>
              {est.skills.lista.map((s) => (
                <li key={s.nome}>
                  <label title={s.sobre}>
                    <input type="checkbox" checked={s.ligada} disabled={ocupado || s.trancada}
                      onChange={(e) => void agir({ acao: 'skill', nome: s.nome, ligada: e.target.checked })} />
                    {s.nome}{s.trancada && <small> não é lida: senha ou portão</small>}
                  </label>
                </li>
              ))}
            </ul>
          </details>
        )}
      </section>
    </div>
  );
}

const CSS = `
.st{display:grid;grid-template-columns:minmax(320px,5fr) minmax(320px,6fr);gap:18px;height:100%;padding:16px 24px 24px;overflow:auto;color:var(--text)}
.st-caixa{display:flex;flex-direction:column;gap:12px;min-height:0;overflow:auto;padding:20px;border:1px solid var(--line);border-radius:16px;background:var(--panel)}
.st-lista{padding-bottom:180px}
.st h2{margin:0;font-size:19px;font-weight:600}
.st h3{margin:10px 0 6px;font-size:14px;font-weight:600;color:var(--acc)}
.st p,.st ul,.st ol{margin:0}
.st ul{padding-left:18px;list-style:disc}
.st li{margin:5px 0}
.st b{font-weight:600}
.st small,.st-vazio{color:var(--muted)}
.st button{display:inline-flex;align-items:center;justify-content:center;gap:6px;min-height:40px;padding:0 13px;border:1px solid var(--line);border-radius:10px;background:transparent;color:inherit;font:inherit;font-size:14px;cursor:pointer}
.st button:hover:not(:disabled),.st button:focus-visible{border-color:var(--acc)}
.st button:disabled{opacity:.4;cursor:default}
.st .st-forte{background:color-mix(in srgb,var(--acc) 26%,transparent);border-color:var(--acc);font-weight:600}
.st .st-perigo{color:#ffb4a8}
.st-conversa{flex:1 1 160px;min-height:120px;overflow:auto;display:flex;flex-direction:column;gap:8px}
.st-conversa p{max-width:86%;padding:8px 12px;border-radius:12px;overflow-wrap:anywhere}
.st-eu{align-self:flex-end;background:color-mix(in srgb,var(--acc) 22%,transparent)}
.st-modos{display:flex;gap:4px;padding:4px;border:1px solid var(--line);border-radius:14px;align-self:flex-start}
.st .st-modos button{border:0;border-radius:10px;min-height:40px;padding:0 16px}
.st .st-modos button[aria-pressed=true]{background:var(--acc);color:#04101f;font-weight:600}
.st .st-etapas{margin:2px 0;padding:0;list-style:none;font-size:13px;color:var(--muted)}
.st-etapas li{padding:2px 0 2px 12px;border-left:2px solid var(--line)}
.st-opcoes{display:flex;flex-wrap:wrap;gap:8px}
.st .st-opcoes button{border-color:var(--acc)}
.st ol li.st-fazendo{border-color:var(--acc)}
.st-ouvindo{border:1px dashed var(--acc);opacity:.85}
.st .st-so-agora{flex:none;min-height:0}
.st-ela{align-self:flex-start;border:1px solid var(--line)}
.st ol{padding:0;list-style:none;counter-reset:p}
.st ol li{counter-increment:p;display:flex;align-items:center;gap:10px;padding:4px 4px 4px 12px;border:1px solid var(--line);border-radius:10px}
.st ol li:not(.st-vazio)::before{content:counter(p);color:var(--acc);font-weight:600}
.st ol li span{flex:1}
.st ol li button{border:0;padding:0 11px}
.st ol .st-vazio{padding:10px 12px;border-style:dashed}
.st .st-ativa{padding:10px 12px;border:1px solid var(--acc);border-radius:10px}
.st-ativa small{display:block}
.st ol li small{display:block;font-size:12.5px;overflow-wrap:anywhere}
.st ol li .st-editar{flex:1;padding:4px 0}
.st ol li .st-editar button{border:1px solid var(--line)}
.st-skills{border-top:1px solid var(--line);padding-top:12px}
.st-skills summary{cursor:pointer;min-height:32px;font-weight:600}
.st-skills p{margin:6px 0 10px;color:var(--muted)}
.st .st-skills ul{margin-top:10px;padding:0;list-style:none;columns:2 220px}
.st-modelo{display:grid;gap:6px}
.st-modelo label{font-size:14px;color:var(--muted)}
.st-modelo small{color:var(--muted)}
.st-modelo select{width:100%;min-width:0;min-height:44px;padding:0 12px;border:1px solid var(--line);border-radius:10px;background:var(--bg,#050b18);color:var(--text)}
.st-skills label{display:flex;align-items:center;gap:8px;min-height:30px;cursor:pointer;overflow-wrap:anywhere}
.st-ordem{display:flex;flex-direction:column;gap:8px;padding:12px;border:1px solid var(--line);border-radius:12px}
.st article .st-onde{margin:10px 0;color:var(--muted);font-size:13px}
.st-sugestao{display:flex;flex-wrap:wrap;gap:8px;padding:12px;border:1px dashed var(--acc);border-radius:12px}
.st-sugestao p{flex:1 0 100%}
.st-linha{display:flex;gap:8px}
.st-linha input{flex:1;min-width:0;height:42px;padding:0 13px;border:1px solid var(--line);border-radius:10px;background:transparent;color:inherit;font:inherit}
.st article{margin-bottom:10px;padding:13px 15px;border:1px solid var(--line);border-radius:12px}
.st article header{display:flex;justify-content:space-between;gap:10px}
.st article p{margin:5px 0 11px;color:var(--muted);overflow-wrap:anywhere}
.st-botoes{display:flex;flex-wrap:wrap;gap:8px}
.st-codigo{display:flex;flex-direction:column;align-items:flex-end;gap:8px}
.st article .st-codigo{margin-top:10px}
.st-codigo pre{width:100%;max-height:46vh;margin:0;padding:14px 16px;overflow:auto;border:1px solid var(--line);border-radius:12px;background:rgba(0,0,0,.35);font:13px/1.55 "Cascadia Mono",Consolas,monospace;user-select:text}
.st-codigo code{display:block;font:inherit;white-space:pre}
.st-codigo .st-nova{animation:st-nova 2.4s ease-out}
@keyframes st-nova{from{background:color-mix(in srgb,var(--acc) 45%,transparent)}to{background:transparent}}
@media(prefers-reduced-motion:reduce){.st-codigo .st-nova{animation:none}}
.st-aviso{color:var(--acc)}
.st-aviso:empty{display:none}
@media(max-width:820px){.st{grid-template-columns:1fr;overflow:auto}.st-caixa{overflow:visible}}
`;
