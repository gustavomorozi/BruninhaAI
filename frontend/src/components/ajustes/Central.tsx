// Central de configurações: os grupos e as opções vêm do servidor; o que é da tela, do navegador.
import { useCallback, useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { AppWindow, Brain, Home, Mic, Monitor, Palette, ShieldCheck, SlidersHorizontal, type LucideIcon } from 'lucide-react';
import { CampoNome } from '../CampoNome';
import { guardarLugar } from '../../lib/arrastarViva';
import { FalaDoNome, Pronuncia } from '../Pronuncia';
import { SeletorCor } from '../SeletorCor';
import { type SpeechHealth, apiFetch, fetchSpeechHealth } from '../../lib/api';
import {
  type Estado, type Importacao, type Opcao, type Prefs, apagarDados, exportarAjustes, importarAjustes, lerAjustes, lerPrefs, salvarAjustes, salvarPrefs,
} from '../../lib/ajustes';
import { aplicarMarca, getMarca, useMarca } from '../../lib/marca';
import { PALAVRA_PARAR } from '../../lib/parada';
import { BotaoApagar, CampoOpcao, Chave, FormCasa, Linha, type Salvar } from './pecas';
import { CSS_AJUSTES } from './css';

const ICONES: Record<string, LucideIcon> = {
  assistente: Brain, voz: Mic, casa: Home, aparencia: Palette, tela: Monitor, computador: AppWindow, privacidade: ShieldCheck, avancado: SlidersHorizontal,
};
// Sem o servidor ainda dá para mexer no que é só da tela, inclusive no endereço dele.
const SEM_SERVIDOR = [
  { id: 'aparencia', titulo: 'Aparência', ajuda: 'O orbe, as cores e o tema.' },
  { id: 'avancado', titulo: 'Avançado', ajuda: 'Conexão e detalhes técnicos.' },
];
// Têm controle próprio na tela, em vez do campo comum.
const PROPRIAS = ['ASSISTANT_NAME', 'ASSISTANT_COLOR', 'HOME_ASSISTANT_URL', 'HOME_ASSISTANT_TOKEN', 'HOME_ASSISTANT_AGENT', 'HOME_ASSISTANT_STT'];

type Fala = SpeechHealth | null;

/** Quem entende a fala agora: o navegador, este PC ou o Home Assistant. */
function ouvido(prefs: Prefs, opcoes: Opcao[]): 'browser' | 'whisper' | 'ha' {
  if (prefs.ears === 'browser') return 'browser';
  return temCasa(opcoes) && opcoes.find((o) => o.chave === 'HOME_ASSISTANT_STT')?.valor === '1' ? 'ha' : 'whisper';
}
const temCasa = (opcoes: Opcao[]) =>
  opcoes.some((o) => o.chave === 'HOME_ASSISTANT_URL' && o.valor) && opcoes.some((o) => o.chave === 'HOME_ASSISTANT_TOKEN' && o.configurado);

function grupoInicial(): string {
  try {
    return window.location.hash.slice(1) || 'casa';
  } catch {
    return 'casa';
  }
}

export function Central({ extras = {} }: { extras?: Record<string, ReactNode> }) {
  const marca = useMarca();
  const [estado, setEstado] = useState<Estado | null>(null);
  const [falha, setFalha] = useState('');
  const [reiniciar, setReiniciar] = useState(false);
  const [aberto, setAberto] = useState(grupoInicial);
  const [prefs, setPrefs] = useState<Prefs>(lerPrefs);
  const [fala, setFala] = useState<Fala>(null);

  const carregar = useCallback(() => {
    setFalha('');
    lerAjustes().then(setEstado).catch((e: Error) => setFalha(e.message));
  }, []);
  useEffect(carregar, [carregar, marca.name]); // o nome novo pode mudar o nome do programa
  // Trocar o ouvido ou a casa muda o motor em uso: pergunta de novo.
  useEffect(() => {
    fetchSpeechHealth().then(setFala).catch(() => setFala({ available: false }));
  }, [estado]);

  const salvar = useCallback(async (novos: Record<string, string | null>) => {
    const r = await salvarAjustes(novos);
    setEstado(r);
    if (r.reiniciar) setReiniciar(true);
    const produto = r.opcoes.find((o) => o.chave === 'ASSISTANT_PRODUCT_NAME')?.valor;
    if (produto && ('ASSISTANT_PRODUCT_NAME' in novos || 'ASSISTANT_NAME' in novos)) aplicarMarca({ product_name: produto });
  }, []);
  const mudarPref = (p: Partial<Prefs>) => setPrefs(salvarPrefs(p));

  const grupos = estado?.grupos ?? SEM_SERVIDOR;
  const atual = grupos.some((g) => g.id === aberto) ? aberto : grupos[0].id;
  const abrir = (id: string) => {
    setAberto(id);
    window.history.replaceState(window.history.state, '', `#${id}`);
  };

  const doGrupo = (id: string, detalhe: boolean) =>
    (estado?.opcoes ?? [])
      .filter((o) => o.grupo === id && o.detalhe === detalhe && !PROPRIAS.includes(o.chave) && !dependeDe(o, estado!.opcoes))
      .map((o) => <CampoOpcao key={o.chave} opcao={o} salvar={salvar} />);

  const antes: Record<string, ReactNode> = {
    assistente: (
      <>
        <Linha rotulo="Nome" ajuda="Como ela se apresenta e a palavra que a chama." larga>
          <CampoNome key={marca.name} />
          <FalaDoNome buscar={apiFetch} ouvir={(t) => ouvirAqui(t, prefs)} />
        </Linha>
        <Linha rotulo="Cor" ajuda="Muda o orbe, o ícone e os destaques na hora." larga><SeletorCor /></Linha>
      </>
    ),
    voz: <Voz prefs={prefs} mudar={mudarPref} fala={fala} opcoes={estado?.opcoes ?? []} salvar={salvar} />,
    casa: estado && (
      <>
        <FormCasa opcoes={estado.opcoes} salvar={salvar} />
        {temCasa(estado.opcoes) && <NaTelaDaCasa prefs={prefs} mudar={mudarPref} />}
      </>
    ),
    privacidade: estado && <OQueSai prefs={prefs} fala={fala} opcoes={estado.opcoes} />,
  };
  const depois: Record<string, ReactNode> = {
    assistente: (
      <>
        <Linha rotulo="Respostas" ajuda="O tamanho das respostas faladas.">
          <select aria-label="Respostas" value={prefs.replyStyle} onChange={(e) => mudarPref({ replyStyle: e.target.value as Prefs['replyStyle'] })}>
            <option value="short">Curtas</option>
            <option value="detailed">Detalhadas</option>
          </select>
        </Linha>
        <Linha rotulo="Como ela chama você" ajuda="Pode ficar vazio.">
          <input aria-label="Como ela chama você" maxLength={40} value={prefs.callMe} onChange={(e) => mudarPref({ callMe: e.target.value })} />
        </Linha>
        <Linha rotulo="Refazer os primeiros passos" ajuda="Nome, cor, microfone e Home Assistant. Nada é apagado.">
          <button type="button" onClick={() => (localStorage.removeItem('assistente.boasvindas'), window.location.assign('/ultron'))}>Abrir</button>
        </Linha>
      </>
    ),
    computador: <Levar aoImportar={(e, r) => (setEstado(e), setPrefs(lerPrefs()), r && setReiniciar(true))} />,
    privacidade: <Apagar />,
  };

  return (
    <div className="cfg">
      <style>{CSS_AJUSTES}</style>
      <nav aria-label="Grupos de configurações">
        {grupos.map((g) => {
          const Icone = ICONES[g.id] ?? SlidersHorizontal;
          return (
            <button key={g.id} type="button" aria-current={g.id === atual ? 'page' : undefined} onClick={() => abrir(g.id)}>
              <Icone size={18} aria-hidden /> {g.titulo}
            </button>
          );
        })}
      </nav>
      <div className="cfg-corpo">
        {falha && (
          <p className="cfg-faixa cfg-erro" role="alert">
            {falha} <button type="button" onClick={carregar}>Tentar de novo</button>
          </p>
        )}
        {reiniciar && (
          <p className="cfg-faixa" role="status">
            Para valer tudo: clique com o botão direito no ícone da {marca.name}, perto do relógio, saia e abra de novo.
          </p>
        )}
        {/* Todos ficam montados: trocar de grupo não perde o que está sendo digitado. */}
        {grupos.map((g) => (
          <section key={g.id} hidden={g.id !== atual} aria-label={g.titulo}>
            <h2>{g.titulo}</h2>
            <p className="cfg-dica">{g.ajuda}</p>
            {antes[g.id]}
            {doGrupo(g.id, false)}
            {depois[g.id]}
            {doGrupo(g.id, true).length > 0 && (
              <details className="cfg-mais">
                <summary>Mais opções</summary>
                {doGrupo(g.id, true)}
              </details>
            )}
            {extras[g.id]}
          </section>
        ))}
      </div>
    </div>
  );
}

/** Uma opção que só faz sentido com outra ligada some enquanto ela está desligada. */
function dependeDe(o: Opcao, todas: Opcao[]): boolean {
  const pai: Record<string, [string, string]> = {
    ASSISTANT_SCREEN_OFF_S: ['ASSISTANT_SCREEN_WAKE', '1'],
    ASSISTANT_ORB_POSITION: ['ASSISTANT_ORB', '1'],
    ASSISTANT_ORB_SIZE: ['ASSISTANT_ORB', '1'],
    ASSISTANT_ORB_MONITOR: ['ASSISTANT_ORB', '1'],
    ULTRON_API_BASE: ['ULTRON_PROVIDER', 'custom'],
    ULTRON_API_KEY: ['ULTRON_PROVIDER', 'custom'],
  };
  const p = pai[o.chave];
  return !!p && todas.find((x) => x.chave === p[0])?.valor !== p[1];
}

/** O interruptor único dos dois microfones: o da tela e o do ícone perto do relógio. */
function Escuta() {
  const [ouvindo, setOuvindo] = useState<boolean | null>(null);
  const [erro, setErro] = useState('');
  useEffect(() => {
    // sem "listening", esta leitura não consome os avisos que ela ainda vai falar
    apiFetch('/v1/ultron/events?client=hud')
      .then((r) => r.json())
      .then((d) => setOuvindo(typeof d?.mic_off === 'boolean' ? !d.mic_off : null))
      .catch(() => setOuvindo(null));
  }, []);
  const mudar = async (ligar: boolean) => {
    setErro('');
    try {
      const r = await apiFetch('/v1/ultron/escuta', {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ desligada: !ligar }),
      });
      if (!r.ok) throw new Error();
      setOuvindo(ligar);
    } catch {
      setErro('Não consegui mudar. O microfone continua como estava.');
    }
  };
  if (ouvindo === null) return null;
  return (
    <Linha rotulo="Escutar" ajuda="Desligado, ela fecha os dois microfones e continua assim ao reiniciar. Só volta por aqui ou pelo botão da tela.">
      <Chave rotulo="Escutar" ligada={ouvindo} mudar={(v) => void mudar(v)} />
      {erro && <span className="cfg-nota cfg-erro" role="alert">{erro}</span>}
    </Linha>
  );
}

const sttLocal = (f: Fala) => f?.location === 'local' || f?.backend === 'faster-whisper';
const PELA_CASA: Record<string, string> = {
  local: 'Lá, quem entende é um programa local.',
  nuvem: 'Lá, quem entende é um serviço de nuvem: o áudio sai da sua casa.',
};
const pelaCasa = (f: Fala) =>
  `O áudio vai ao seu Home Assistant. ${(f?.backend === 'home_assistant' && PELA_CASA[f.location ?? '']) || 'Se o reconhecimento escolhido nele for de nuvem, o áudio sai da sua casa.'}`;

/** "Ouvir" nesta tela, com a voz escolhida; sem o servidor, a do navegador. */
async function ouvirAqui(texto: string, prefs: Prefs) {
  const pedido = { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ text: texto, cru: true, speed: prefs.rate }) };
  const r = prefs.engine === 'browser' ? null : await apiFetch(prefs.engine === 'kokoro' ? '/v1/speech/synthesize' : '/v1/ultron/speak', pedido).catch(() => null);
  if (r?.ok) {
    const url = URL.createObjectURL(await r.blob());
    const som = new Audio(url);
    await new Promise<void>((fim, falha) => {
      som.onended = () => fim();
      som.onerror = () => falha(new Error('som'));
      som.play().catch(falha);
    }).finally(() => URL.revokeObjectURL(url));
    return;
  }
  await new Promise<void>((fim) => {
    const u = new SpeechSynthesisUtterance(texto);
    u.lang = 'pt-BR';
    u.rate = prefs.rate;
    u.onend = u.onerror = () => fim();
    speechSynthesis.speak(u);
  });
}

function Voz({ prefs, mudar, fala, opcoes, salvar }: {
  prefs: Prefs; mudar: (p: Partial<Prefs>) => void; fala: Fala; opcoes: Opcao[]; salvar: Salvar;
}) {
  const { name } = useMarca();
  const [erro, setErro] = useState('');
  const casa = temCasa(opcoes);
  const atual = ouvido(prefs, opcoes);
  const escolher = async (id: string) => {
    setErro('');
    try {
      // Primeiro o servidor: se ele não gravar, o áudio não muda de caminho.
      if (casa && id !== 'browser') await salvar({ HOME_ASSISTANT_STT: id === 'ha' ? '1' : '0' });
      mudar({ ears: id === 'browser' ? 'browser' : 'whisper' });
    } catch (e) {
      setErro((e as Error).message);
    }
  };
  const nestePc = !fala
    ? 'Verificando…'
    : fala.backend === 'home_assistant'
      ? 'O áudio não vai ao Home Assistant. Demora alguns segundos a mais.'
    : !fala.available
      ? 'O reconhecimento deste PC ainda não está instalado.'
      : sttLocal(fala)
        ? 'O áudio não sai deste computador. Demora alguns segundos a mais.'
        : `O servidor está usando ${fala.backend ?? 'um serviço configurado'}: se for de nuvem, o áudio sai do PC.`;
  const ouvidos: [string, string, string, boolean][] = [
    ['browser', 'Navegador', 'Mais rápido, com legenda ao vivo. O áudio do microfone vai para o Google (Chrome) ou a Microsoft (Edge) enquanto ele estiver ligado.', true],
    ['whisper', 'Neste PC', nestePc, !!fala?.available],
    ['ha', 'Home Assistant', casa ? `${pelaCasa(fala)} Se ele falhar, ela usa este PC.` : 'Ligue o Home Assistant em Casa para poder escolher.', casa],
  ];
  return (
    <>
      <Escuta />
      <fieldset className="cfg-cartoes">
        <legend>Quem entende a sua fala</legend>
        {ouvidos.map(([id, nome, texto, pode]) => (
          <label key={id} className={atual === id ? 'cfg-marcado' : ''}>
            <input type="radio" name="cfg-ouvidos" value={id} checked={atual === id} disabled={!pode} onChange={() => void escolher(id)} />
            <span><b>{nome}</b>{texto}</span>
          </label>
        ))}
        {erro && <p className="cfg-nota cfg-erro" role="alert">{erro}</p>}
      </fieldset>
      <Linha rotulo="Voz dela" ajuda={prefs.engine === 'kokoro' ? 'A fala é feita neste PC.' : 'O texto da resposta pode ir à Microsoft para virar voz.'}>
        <select aria-label="Voz dela" value={prefs.engine} onChange={(e) => mudar({ engine: e.target.value as Prefs['engine'] })}>
          <option value="ultron">{name} (padrão)</option>
          <option value="browser">Do navegador (rápida)</option>
          <option value="kokoro">Neste PC (mais lenta)</option>
        </select>
      </Linha>
      <Linha rotulo="Velocidade da fala" ajuda={`${prefs.rate.toFixed(2).replace('.', ',')}×`}>
        <input type="range" aria-label="Velocidade da fala" min="0.7" max="1.5" step="0.05" value={prefs.rate} onChange={(e) => mudar({ rate: Number(e.target.value) })} />
      </Linha>
      <Linha rotulo="Pronúncia" larga>
        <Pronuncia buscar={apiFetch} ouvir={(t) => ouvirAqui(t, prefs)} />
      </Linha>
      <Linha rotulo="Mãos livres" ajuda="O microfone liga sozinho quando a tela da assistente abre, e fica ouvindo.">
        <Chave rotulo="Mãos livres" ligada={prefs.autoListen} mudar={(v) => mudar({ autoListen: v })} />
      </Linha>
      <Linha rotulo="Responder só quando ouvir o nome" ajuda={`Ela ignora o que não tiver “${name}”.`}>
        <Chave rotulo="Responder só quando ouvir o nome" ligada={prefs.wakeWord} mudar={(v) => mudar({ wakeWord: v })} />
      </Linha>
      <Linha rotulo="Som ao ouvir o nome" ajuda={`Um toque curto quando ela entende o pedido. Se você disser só “${name}”, toca e espera.`}>
        <Chave rotulo="Som ao ouvir o nome" ligada={prefs.somNome} mudar={(v) => mudar({ somNome: v })} />
      </Linha>
      <Linha rotulo="Responder às perguntas dela" ajuda="Quando ela pergunta algo, por quanto tempo você pode responder sem dizer o nome.">
        <select aria-label="Responder às perguntas dela" value={prefs.respostaS} onChange={(e) => mudar({ respostaS: Number(e.target.value) })}>
          {[...new Set([0, 6, 12, 20, 30, prefs.respostaS])].sort((a, b) => a - b).map((s) => (
            <option key={s} value={s}>{s ? `${s} segundos` : 'Sempre dizer o nome'}</option>
          ))}
        </select>
      </Linha>
      <Linha rotulo="Interromper falando" ajuda={`Diga “${name}, para” ou fale por cima e ela se cala. Melhor com fones.`}>
        <Chave rotulo="Interromper falando" ligada={prefs.bargeIn} mudar={(v) => mudar({ bargeIn: v })} />
      </Linha>
      <Linha rotulo="Palavra para parar de falar" ajuda="Diga enquanto ela fala e ela se cala na hora, sem precisar do nome. Para usar mais de uma, separe por vírgula.">
        <input aria-label="Palavra para parar de falar" value={prefs.palavraParar} maxLength={80} placeholder={PALAVRA_PARAR} onChange={(e) => mudar({ palavraParar: e.target.value })} />
      </Linha>
    </>
  );
}

/** O Home Assistant dentro da tela dela, e ela pequena por cima. */
function NaTelaDaCasa({ prefs, mudar }: { prefs: Prefs; mudar: (p: Partial<Prefs>) => void }) {
  const { name } = useMarca();
  return (
    <>
      <Linha rotulo={`${name} por cima do Home Assistant`} ajuda="O botão HA, na tela de voz, abre a casa. Ela fica pequena em um canto; toque nela para voltar e arraste para mudar de lugar.">
        <Chave rotulo={`${name} por cima do Home Assistant`} ligada={prefs.viva} mudar={(v) => mudar({ viva: v })} />
      </Linha>
      {prefs.viva && (
        <Linha rotulo="Canto e tamanho">
          <div className="cfg-form">
            <select aria-label="Canto" value={prefs.vivaLado} onChange={(e) => {
              guardarLugar(null); // escolher o canto desfaz o arrasto
              mudar({ vivaLado: e.target.value as Prefs['vivaLado'] });
            }}>
              <option value="direita">À direita</option>
              <option value="esquerda">À esquerda</option>
            </select>
            <select aria-label="Tamanho" value={prefs.vivaTamanho} onChange={(e) => mudar({ vivaTamanho: e.target.value as Prefs['vivaTamanho'] })}>
              <option value="p">Pequena</option>
              <option value="m">Média</option>
              <option value="g">Grande</option>
            </select>
          </div>
        </Linha>
      )}
    </>
  );
}

/** O resumo do que sai do PC, com as escolhas de agora. */
function OQueSai({ prefs, fala, opcoes }: { prefs: Prefs; fala: Fala; opcoes: Opcao[] }) {
  const op = (c: string) => opcoes.find((o) => o.chave === c);
  const provedor = op('ULTRON_PROVIDER');
  const servico = provedor?.valor ? provedor.escolhas.find(([v]) => v === provedor.valor)?.[1] : '';
  const linhas: [string, string][] = [
    ['Sua voz', prefs.ears === 'browser' ? 'O áudio do microfone, enquanto ligado, vai ao Google (Chrome) ou à Microsoft (Edge).'
      : ouvido(prefs, opcoes) === 'ha' ? pelaCasa(fala)
      : sttLocal(fala) ? 'O áudio fica neste PC.' : 'O áudio vai ao serviço de voz configurado no servidor.'],
    ['A voz dela', prefs.engine === 'kokoro' ? 'É feita neste PC.' : 'O texto da resposta pode ir à Microsoft para virar voz.'],
    ['Pedidos da casa', op('HOME_ASSISTANT_TOKEN')?.configurado ? 'As frases vão ao seu Home Assistant e ao assistente configurado nele.' : 'Nada: o Home Assistant não está ligado.'],
    ['Outras conversas', servico ? `Vão para ${servico}.` : 'Vão ao serviço de IA disponível; sem nenhum, ficam no modelo deste PC.'],
    ['Câmera e tela', op('VISION_ALLOW_CLOUD')?.valor === '1' ? 'As imagens podem ir à nuvem.' : 'As imagens ficam neste PC.'],
  ];
  return (
    <dl className="cfg-sai">
      {linhas.map(([a, b]) => <div key={a}><dt>{a}</dt><dd>{b}</dd></div>)}
    </dl>
  );
}

function Apagar() {
  const [nota, setNota] = useState('');
  const fazer = async (acao: () => Promise<unknown>, pronto: string) => {
    setNota('');
    try {
      await acao();
      setNota(pronto);
    } catch (e) {
      setNota(`Não consegui apagar: ${(e as Error).message}`);
    }
  };
  return (
    <>
      <Linha rotulo="Histórico" ajuda="As conversas com ela e o registro do que ela fez neste PC.">
        <BotaoApagar rotulo="Apagar histórico" apagar={() => fazer(() => apagarDados('historico'), 'Histórico apagado.')} />
      </Linha>
      <Linha rotulo="Memória" ajuda="Tudo o que você pediu para ela lembrar. Os lembretes marcados continuam.">
        <BotaoApagar rotulo="Apagar memória" apagar={() => fazer(() => apagarDados('memoria'), 'Memória apagada.')} />
      </Linha>
      <Linha rotulo="Minha voz" ajuda="A gravação que ela usa para reconhecer você.">
        <BotaoApagar
          rotulo="Apagar minha voz"
          apagar={() => fazer(async () => {
            const r = await apiFetch('/v1/ultron/voice', { method: 'DELETE' });
            if (!r.ok) throw new Error(`erro ${r.status}`);
          }, 'Voz apagada.')}
        />
      </Linha>
      <p className="cfg-nota" role="status">{nota}</p>
    </>
  );
}

function Levar({ aoImportar }: { aoImportar: (e: Estado, reiniciar: boolean) => void }) {
  const [nota, setNota] = useState('');
  const [previa, setPrevia] = useState<{ texto: string; r: Importacao } | null>(null);
  const [fora, setFora] = useState<Importacao['fora']>([]);
  const exportar = async () => {
    try {
      const url = URL.createObjectURL(new Blob([JSON.stringify(await exportarAjustes(), null, 2)], { type: 'application/json' }));
      const a = document.createElement('a');
      a.href = url;
      a.download = `${getMarca().product_name.toLowerCase().replace(/\s+/g, '-')}-configuracoes.json`;
      a.click();
      URL.revokeObjectURL(url);
      setNota('Arquivo salvo. Ele não leva chaves nem senhas.');
    } catch (e) {
      setNota((e as Error).message);
    }
  };
  const importar = async (arquivo?: File) => {
    if (!arquivo) return;
    setFora([]);
    setPrevia(null);
    setNota('');
    try {
      if (arquivo.size > 100_000) throw new Error('Este arquivo é grande demais para ser de configurações.');
      const texto = await arquivo.text();
      const r = await importarAjustes(texto);
      setFora(r.fora);
      if (r.mudar.length) setPrevia({ texto, r });
      else setNota('Nada a mudar: as opções aceitas do arquivo já são as atuais.');
    } catch (e) {
      setNota((e as Error).message);
    }
  };
  const aplicar = async () => {
    if (!previa) return;
    setPrevia(null);
    try {
      const r = await importarAjustes(previa.texto, true);
      aoImportar(r, r.reiniciar);
      setFora(r.fora);
      setNota(`Pronto: ${r.mudar.length} mudanças aplicadas.`);
    } catch (e) {
      setNota((e as Error).message);
    }
  };
  return (
    <Linha rotulo="Levar para outro computador" ajuda="Salva suas escolhas em um arquivo, sem chaves nem senhas." larga>
      <div className="cfg-botoes">
        <button type="button" onClick={() => void exportar()}>Exportar</button>
        <label className="cfg-arquivo">
          Importar
          <input type="file" accept=".json,application/json" onChange={(e) => (void importar(e.target.files?.[0]), (e.target.value = ''))} />
        </label>
      </div>
      {previa && (
        <div className="cfg-aviso" role="alertdialog" aria-label="Confirmar importação">
          <p>O arquivo vai mudar:</p>
          <ul className="cfg-dica">{previa.r.mudar.map((m) => <li key={m.rotulo}><b>{m.rotulo}</b>: de “{m.de}” para “{m.para}”</li>)}</ul>
          <button type="button" autoFocus onClick={() => (setPrevia(null), setFora([]), setNota('Nada mudou.'))}>Cancelar</button>
          <button type="button" className="cfg-ir" onClick={() => void aplicar()}>Aplicar</button>
        </div>
      )}
      <span className="cfg-nota" role="status">{nota}</span>
      {fora.length > 0 && (
        <div className="cfg-dica">
          Ignorado do arquivo:
          <ul className="cfg-dica">{fora.map((f) => <li key={f.rotulo}><b>{f.rotulo}</b>: {f.motivo}</li>)}</ul>
        </div>
      )}
    </Linha>
  );
}
