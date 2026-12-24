import { useEffect, useRef, useState } from 'react';
import { Play, Plus, Trash2 } from 'lucide-react';
import { useMarca } from '../lib/marca';
import { aoMudarPronuncias, completa, lerPronuncias, MAX_ESCRITA, MAX_FALA, MAX_ITENS, type Pronuncia as Linha, pronunciaDe, salvarFalaDe, salvarPronuncias, todasAsPronuncias } from '../lib/pronuncia';

/** Como se escreve x como se fala. Salva sozinha ao sair do campo; "Ouvir" fala o que está escrito agora. */
export function Pronuncia({ buscar, ouvir }: {
  buscar: (caminho: string, opcoes?: RequestInit) => Promise<Response>;
  ouvir: (fala: string) => Promise<void> | void;
}) {
  const [linhas, setLinhas] = useState<(Linha & { id: number })[] | null>(null);
  const [nota, setNota] = useState('');
  const [erro, setErro] = useState('');
  const [tocando, setTocando] = useState(0);
  const proximo = useRef(1);
  const fila = useRef<Promise<unknown>>(Promise.resolve()); // uma gravação por vez, na ordem
  const gravado = useRef('');
  const gravando = useRef(0);
  const buscarRef = useRef(buscar);
  buscarRef.current = buscar;

  const limpas = (l: Linha[]) => l.filter(completa).map(({ escrita, fala, ativa }) => ({ escrita, fala, ativa }));
  useEffect(() => {
    let vivo = true;
    lerPronuncias((c, o) => buscarRef.current(c, o))
      .then((l) => {
        if (!vivo) return;
        gravado.current = JSON.stringify(limpas(l));
        setLinhas(l.map((x) => ({ ...x, id: proximo.current++ })));
      })
      .catch((e) => vivo && setErro((e as Error).message));
    // O campo do nome mexe na mesma lista: mostra a nova, sem perder a linha ainda incompleta.
    const parar = aoMudarPronuncias(() => {
      const nova = todasAsPronuncias();
      const texto = JSON.stringify(limpas(nova));
      if (gravando.current || !gravado.current || texto === gravado.current) return;
      gravado.current = texto;
      setLinhas((l) => l && [...nova.map((x) => ({ ...x, id: proximo.current++ })), ...l.filter((x) => !completa(x))]);
    });
    return () => {
      vivo = false;
      parar();
    };
  }, []);

  const salvar = (novas: (Linha & { id: number })[]) => {
    const pronto = limpas(novas);
    const texto = JSON.stringify(pronto);
    if (texto === gravado.current) return;
    setErro('');
    setNota('');
    gravando.current++;
    fila.current = fila.current
      .then(() => salvarPronuncias((c, o) => buscarRef.current(c, o), pronto))
      .then(() => {
        gravado.current = texto;
        setNota('Salvo.');
      })
      .catch((e) => setErro((e as Error).message))
      .finally(() => gravando.current--);
  };
  const muda = (id: number, m: Partial<Linha>) => setLinhas((l) => l && l.map((x) => (x.id === id ? { ...x, ...m } : x)));

  const tocar = async (x: Linha & { id: number }) => {
    setTocando(x.id);
    try {
      await ouvir(x.fala);
    } catch {
      setErro('Não consegui falar agora.');
    } finally {
      setTocando(0);
    }
  };

  return (
    <div className="pron">
      <style>{CSS}</style>
      <p>Quando ela fala uma palavra errado, escreva aqui como deve soar. Só a voz muda: na tela continua a escrita certa. Maiúscula e acento não fazem diferença.</p>
      {linhas?.map((x) => {
        const nome = x.escrita || 'nova palavra';
        return (
          <div key={x.id} className="pron-linha" role="group" aria-label={`Pronúncia de ${nome}`}>
            <label>
              Como se escreve
              <input type="text" value={x.escrita} maxLength={MAX_ESCRITA} placeholder="Wi-Fi" spellCheck={false}
                onChange={(e) => muda(x.id, { escrita: e.target.value })} onBlur={() => salvar(linhas)} />
            </label>
            <label>
              Como se fala
              <input type="text" value={x.fala} maxLength={MAX_FALA} placeholder="uai fai" spellCheck={false}
                onChange={(e) => muda(x.id, { fala: e.target.value })} onBlur={() => salvar(linhas)} />
            </label>
            <div className="pron-botoes">
              <button type="button" role="switch" aria-checked={x.ativa} aria-label={`Usar a pronúncia de ${nome}`}
                onClick={() => {
                  const novas = linhas.map((y) => (y.id === x.id ? { ...y, ativa: !y.ativa } : y));
                  setLinhas(novas);
                  salvar(novas);
                }}>
                {x.ativa ? 'Ligada' : 'Desligada'}
              </button>
              <button type="button" disabled={!completa({ ...x, escrita: 'x' }) || !!tocando} aria-label={`Ouvir ${nome}`} onClick={() => void tocar(x)}>
                <Play size={14} aria-hidden /> {tocando === x.id ? 'Falando' : 'Ouvir'}
              </button>
              <button type="button" aria-label={`Apagar ${nome}`} title="Apagar"
                onClick={() => {
                  const novas = linhas.filter((y) => y.id !== x.id);
                  setLinhas(novas);
                  salvar(novas);
                }}>
                <Trash2 size={14} aria-hidden />
              </button>
            </div>
            {!completa(x) && <small>Preencha os dois campos para salvar.</small>}
          </div>
        );
      })}
      {linhas && linhas.length < MAX_ITENS && (
        <button type="button" className="pron-nova" onClick={() => setLinhas([...linhas, { id: proximo.current++, escrita: '', fala: '', ativa: true }])}>
          <Plus size={14} aria-hidden /> Adicionar palavra
        </button>
      )}
      {!linhas && !erro && <p>Carregando…</p>}
      {erro ? <p className="pron-erro" role="alert">{erro}</p> : nota && <p role="status">{nota}</p>}
    </div>
  );
}

/** Ao lado do nome: como a voz diz o nome dela. É uma linha da mesma lista. */
export function FalaDoNome({ buscar, ouvir }: {
  buscar: (caminho: string, opcoes?: RequestInit) => Promise<Response>;
  ouvir: (fala: string) => Promise<void> | void;
}) {
  const { name } = useMarca();
  const [fala, setFala] = useState('');
  const [aviso, setAviso] = useState('');
  const buscarRef = useRef(buscar);
  buscarRef.current = buscar;

  useEffect(() => {
    const mostrar = () => setFala(pronunciaDe(name)?.fala ?? '');
    setAviso('');
    mostrar();
    lerPronuncias((c, o) => buscarRef.current(c, o)).catch((e) => setAviso((e as Error).message));
    return aoMudarPronuncias(mostrar);
  }, [name]);

  const salvar = () => {
    if (fala.trim() === (pronunciaDe(name)?.fala ?? '')) return;
    setAviso('');
    salvarFalaDe((c, o) => buscarRef.current(c, o), name, fala)
      .then(() => setAviso(fala.trim() ? 'Salvo.' : `Salvo. A voz lê “${name}” como está escrito.`))
      .catch((e) => setAviso((e as Error).message));
  };

  return (
    <div className="pron">
      <style>{CSS}</style>
      <div className="pron-linha">
        <label>
          Como se fala “{name}”
          <input type="text" value={fala} maxLength={MAX_FALA} placeholder={name} spellCheck={false}
            onChange={(e) => setFala(e.target.value)} onBlur={salvar} />
        </label>
        <div className="pron-botoes">
          <button type="button" aria-label={`Ouvir o nome ${name}`}
            onClick={() => void Promise.resolve(ouvir(fala.trim() || name)).catch(() => setAviso('Não consegui falar agora.'))}>
            <Play size={14} aria-hidden /> Ouvir
          </button>
        </div>
      </div>
      <p role="status">{aviso || 'Só se a voz disser o nome errado. Vazio, ela lê como está escrito.'}</p>
    </div>
  );
}

const CSS = `
.pron{display:flex;flex-direction:column;gap:12px;width:100%}
.pron p{margin:0;font-size:13px;opacity:.8}
.pron .pron-erro{color:#ff7b7b;opacity:1}
.pron-linha{display:grid;grid-template-columns:repeat(auto-fit,minmax(130px,1fr));gap:8px;padding:10px;border:1px solid color-mix(in srgb,currentColor 25%,transparent);border-radius:10px}
.pron .pron-linha label{display:flex;flex-direction:column;gap:4px;font-size:12px;min-width:0}
.pron .pron-linha input{width:100%;min-width:0;height:40px;box-sizing:border-box;padding:0 10px;border:1px solid color-mix(in srgb,currentColor 30%,transparent);border-radius:8px;background:transparent;color:inherit;font:inherit;font-size:14px}
.pron-botoes{grid-column:1/-1;display:flex;flex-wrap:wrap;gap:8px}
.pron-linha small{grid-column:1/-1;font-size:12px;opacity:.8}
.pron button{display:inline-flex;align-items:center;justify-content:center;gap:6px;min-height:36px;min-width:36px;padding:0 12px;border:1px solid color-mix(in srgb,currentColor 30%,transparent);border-radius:8px;background:transparent;color:inherit;font:inherit;font-size:13px;cursor:pointer}
.pron button[aria-checked=false]{opacity:.6}
.pron button:disabled{opacity:.45;cursor:default}
.pron-nova{align-self:flex-start}
`;
