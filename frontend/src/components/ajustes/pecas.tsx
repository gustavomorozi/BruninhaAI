// Peças da central de configurações, usadas também nas boas-vindas.
import { useEffect, useId, useRef, useState } from 'react';
import type { ReactNode } from 'react';
import { type Opcao, type Teste, testarCasa } from '../../lib/ajustes';

export type Salvar = (novos: Record<string, string | null>) => Promise<void>;

/** Uma linha: rótulo e ajuda à esquerda, controle à direita (embaixo, em tela estreita). */
export function Linha({ rotulo, ajuda, reiniciar, children, larga }: {
  rotulo: string; ajuda?: ReactNode; reiniciar?: boolean; children: ReactNode; larga?: boolean;
}) {
  return (
    <div className={`cfg-linha ${larga ? 'cfg-larga' : ''}`}>
      <div className="cfg-texto">
        <b>{rotulo}</b>
        {ajuda && <span>{ajuda}</span>}
        {reiniciar && <small>Vale depois de fechar e abrir a assistente.</small>}
      </div>
      <div className="cfg-controle">{children}</div>
    </div>
  );
}

export function Chave({ rotulo, ligada, mudar, disabled }: {
  rotulo: string; ligada: boolean; mudar: (v: boolean) => void; disabled?: boolean;
}) {
  return (
    <button type="button" role="switch" aria-checked={ligada} aria-label={rotulo} disabled={disabled} className="cfg-chave" onClick={() => mudar(!ligada)}>
      <span aria-hidden />
      <em aria-hidden>{ligada ? 'Ligado' : 'Desligado'}</em>
    </button>
  );
}

/** Precisa de um "sim" antes? Só quando sai do padrão seguro. */
export const pedeAviso = (o: Opcao, novo: string) => !!o.aviso && novo !== o.padrao && novo !== '' && novo !== 'gratis';

/** O controle certo para qualquer opção do catálogo. */
export function CampoOpcao({ opcao: o, salvar }: { opcao: Opcao; salvar: Salvar }) {
  const valor = o.valor ?? '';
  const [texto, setTexto] = useState(valor);
  const [pendente, setPendente] = useState<string | null>(null);
  const [nota, setNota] = useState('');
  const [erro, setErro] = useState('');
  const [ocupado, setOcupado] = useState(false);
  useEffect(() => setTexto(valor), [valor]);

  const gravar = async (novo: string | null) => {
    setPendente(null);
    setOcupado(true);
    setErro('');
    setNota('');
    try {
      await salvar({ [o.chave]: novo });
      if (o.tipo === 'segredo') setTexto('');
      setNota(novo === null ? 'Apagada.' : 'Salvo.');
    } catch (e) {
      setErro((e as Error).message);
    } finally {
      setOcupado(false);
    }
  };
  const mudar = (novo: string) => (pedeAviso(o, novo) ? setPendente(novo) : void gravar(novo));

  let controle: ReactNode;
  if (o.tipo === 'liga')
    controle = <Chave rotulo={o.rotulo} ligada={valor === '1'} disabled={ocupado} mudar={(v) => mudar(v ? '1' : '0')} />;
  else if (o.tipo === 'escolha')
    controle = (
      <select aria-label={o.rotulo} value={valor} disabled={ocupado} onChange={(e) => mudar(e.target.value)}>
        {o.escolhas.map(([v, nome]) => <option key={v} value={v}>{nome}</option>)}
        {!o.escolhas.some(([v]) => v === valor) && <option value={valor}>{valor} (do arquivo)</option>}
      </select>
    );
  else {
    const segredo = o.tipo === 'segredo';
    const sujo = segredo ? !!texto.trim() : texto.trim() !== valor;
    controle = (
      <form className="cfg-form" onSubmit={(e) => (e.preventDefault(), sujo && mudar(texto.trim()))}>
        <input
          type={segredo ? 'password' : o.tipo === 'numero' ? 'number' : 'text'}
          aria-label={o.rotulo}
          autoComplete={segredo ? 'new-password' : 'off'}
          spellCheck={false}
          min={o.tipo === 'numero' ? (o.minimo ?? undefined) : undefined}
          max={o.tipo === 'numero' ? (o.maximo ?? undefined) : undefined}
          placeholder={segredo ? (o.configurado ? 'Configurada' : 'Não configurada') : undefined}
          value={texto}
          onChange={(e) => (setTexto(e.target.value), setNota(''), setErro(''))}
        />
        {o.unidade && <span className="cfg-unidade">{o.unidade}</span>}
        {sujo && <button type="submit" className="cfg-ir" disabled={ocupado}>Salvar</button>}
        {segredo && o.configurado && !sujo && <BotaoApagar rotulo="Apagar" apagar={() => gravar(null)} />}
      </form>
    );
  }

  return (
    <Linha rotulo={o.rotulo} ajuda={o.ajuda} reiniciar={o.reiniciar} larga={!['liga', 'numero'].includes(o.tipo)}>
      {controle}
      {pendente !== null && (
        <div className="cfg-aviso" role="alertdialog" aria-label={`Confirmar: ${o.rotulo}`}>
          <p>{o.aviso}</p>
          <button type="button" autoFocus onClick={() => (setPendente(null), setTexto(valor))}>Cancelar</button>
          <button type="button" className="cfg-ir" onClick={() => void gravar(pendente)}>{o.tipo === 'liga' ? 'Entendi, ligar' : 'Entendi, salvar'}</button>
        </div>
      )}
      <span className={`cfg-nota ${erro ? 'cfg-erro' : ''}`} role="status">{erro || nota}</span>
    </Linha>
  );
}

/** Dois cliques para apagar; o pedido de confirmação some sozinho. */
export function BotaoApagar({ rotulo, apagar }: { rotulo: string; apagar: () => Promise<unknown> }) {
  const [certeza, setCerteza] = useState(false);
  useEffect(() => {
    if (!certeza) return;
    const t = setTimeout(() => setCerteza(false), 6000);
    return () => clearTimeout(t);
  }, [certeza]);
  return (
    <button
      type="button"
      className={certeza ? 'cfg-perigo cfg-certeza' : 'cfg-perigo'}
      onClick={() => (certeza ? (setCerteza(false), void apagar()) : setCerteza(true))}
    >
      {certeza ? 'Apagar mesmo? Não dá para desfazer' : rotulo}
    </button>
  );
}

const origem = (url: string) => {
  try {
    return new URL(url.trim()).origin;
  } catch {
    return '';
  }
};

/** Home Assistant: endereço, chave, teste que só lê e o assistente a usar.
 * `confirmar` recebe a função que grava o que foi digitado; ela devolve false se não deu. */
export function FormCasa({ opcoes, salvar, confirmar }: {
  opcoes: Opcao[]; salvar: Salvar; confirmar?: (fn: () => Promise<boolean>) => void;
}) {
  const id = useId();
  const achar = (chave: string) => opcoes.find((o) => o.chave === chave);
  const urlSalva = achar('HOME_ASSISTANT_URL')?.valor ?? '';
  const temChave = !!achar('HOME_ASSISTANT_TOKEN')?.configurado;
  const agente = achar('HOME_ASSISTANT_AGENT')?.valor ?? '';
  const [url, setUrl] = useState(urlSalva);
  const [chave, setChave] = useState('');
  const [teste, setTeste] = useState<Teste | null>(null);
  const [ocupado, setOcupado] = useState(false);
  const [nota, setNota] = useState('');
  useEffect(() => setUrl(urlSalva), [urlSalva]);
  const sujo = url.trim() !== urlSalva || !!chave.trim();
  const outraCasa = temChave && !!url.trim() && origem(url) !== origem(urlSalva);

  const tentar = async (acao: () => Promise<boolean>) => {
    setOcupado(true);
    setNota('');
    try {
      return await acao();
    } catch (e) {
      setTeste({ ok: false, mensagem: (e as Error).message });
      return false;
    } finally {
      setOcupado(false);
    }
  };
  const testar = () =>
    tentar(async () => {
      const r = await testarCasa(url.trim(), chave.trim());
      setTeste(r);
      return r.ok;
    });
  const gravar = () =>
    tentar(async () => {
      await salvar({ HOME_ASSISTANT_URL: url.trim(), ...(chave.trim() ? { HOME_ASSISTANT_TOKEN: chave.trim() } : {}) });
      setChave('');
      setNota('Salvo.');
      return true;
    });
  const fechar = async () => !sujo || ((await testar()) && (await gravar()));
  const ultimo = useRef(fechar);
  ultimo.current = fechar;
  useEffect(() => confirmar?.(() => ultimo.current()), [confirmar]);

  const agentes = teste?.agentes ?? [];
  const automatico = !agente || agente === 'auto';
  return (
    <div className="cfg-casa">
      <label htmlFor={`${id}u`}>Endereço do Home Assistant</label>
      <input id={`${id}u`} type="url" inputMode="url" spellCheck={false} autoComplete="off" placeholder="http://homeassistant.local:8123"
        value={url} onChange={(e) => (setUrl(e.target.value), setTeste(null), setNota(''))} />
      <label htmlFor={`${id}c`}>Chave</label>
      <input id={`${id}c`} type="password" autoComplete="new-password" placeholder={outraCasa ? 'Cole a chave deste endereço' : temChave ? 'Configurada; cole outra para trocar' : 'Cole a chave aqui'}
        value={chave} onChange={(e) => (setChave(e.target.value), setTeste(null), setNota(''))} />
      {outraCasa && !chave && <p className="cfg-dica">O endereço mudou. A chave antiga não vai para lá: crie uma nesse Home Assistant.</p>}
      <details>
        <summary>Onde acho a chave?</summary>
        <p>No Home Assistant, clique no seu nome, abra a aba Segurança e vá até o fim, em “Tokens de acesso de longa duração”. Crie um, copie e cole aqui. A chave fica só neste PC e nunca é mostrada de volta.</p>
      </details>
      <div className="cfg-botoes">
        <button type="button" disabled={ocupado || !url.trim()} onClick={() => void testar()}>{ocupado ? 'Aguarde…' : 'Testar conexão'}</button>
        {!confirmar && sujo && <button type="button" className="cfg-ir" disabled={ocupado} onClick={() => void gravar()}>Salvar</button>}
        {!confirmar && temChave && !sujo && (
          <BotaoApagar rotulo="Apagar chave" apagar={() => tentar(async () => (await salvar({ HOME_ASSISTANT_TOKEN: null }), setNota('Chave apagada.'), true))} />
        )}
      </div>
      <p className={`cfg-nota ${teste && !teste.ok ? 'cfg-erro' : ''}`} role="status">
        {teste?.mensagem || nota}{teste?.aviso && ` ${teste.aviso}`}
      </p>
      {!confirmar && (
        <>
          <label htmlFor={`${id}a`}>Assistente a usar</label>
          <select id={`${id}a`} value={automatico ? '' : agente} disabled={ocupado}
            onChange={(e) => void tentar(async () => (await salvar({ HOME_ASSISTANT_AGENT: e.target.value }), setNota('Salvo.'), true))}>
            <option value="">Automático: o escolhido no Home Assistant</option>
            {agentes.map((a) => <option key={a.id} value={a.id}>{a.nome}</option>)}
            {!automatico && !agentes.some((a) => a.id === agente) && <option value={agente}>{agente}</option>}
          </select>
          <p className="cfg-dica">O teste só lê a versão e a lista de assistentes. Ele não liga nem desliga nada.</p>
        </>
      )}
    </div>
  );
}

