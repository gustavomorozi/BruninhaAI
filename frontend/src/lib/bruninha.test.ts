// Ativação, privacidade do microfone e eco. Sem rede, sem microfone: tudo simulado.
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import pagina from '../pages/UltronPage.tsx?raw';
import { isPastEcho } from './echo';
import { avisoAceito, AVISO_MICROFONE, precisaAviso, shouldAutoStartMic } from './handsFree';
import { chamou, lerMarca, MARCA_PADRAO, pedido, regexAtivacao } from './marca';

const conexoes: unknown[] = [];
beforeEach(() => {
  const proibido = (...a: unknown[]) => {
    conexoes.push(a[0]);
    throw new Error('teste tentou abrir uma conexão');
  };
  for (const nome of ['fetch', 'WebSocket', 'XMLHttpRequest', 'EventSource']) vi.stubGlobal(nome, proibido);
});
afterEach(() => {
  vi.unstubAllGlobals();
  expect(conexoes).toEqual([]);
});

const marca = (name: string, wake_aliases: string[] = []) => ({ product_name: 'x', name, wake_aliases });

describe('palavra de ativação', () => {
  it.each([
    ['Bruninha', ['Bruninha, acende a luz', 'ei bruninha', 'BRUNINHA'], ['a Bruna chegou', 'o Bruno ligou', 'brunin', 'bruninhazinha']],
    ['Zé Maria', ['Zé Maria, que horas são', 'ze maria', 'zemaria'], ['Maria, vem cá', 'José Maria', 'o Zé saiu']],
    ['Jarvis', ['ok Jarvis'], ['jarvisson', 'Bruninha, oi', 'ultron']],
  ])('%s', (nome, sim, nao) => {
    expect(sim.filter((f) => !chamou(f, marca(nome)))).toEqual([]);
    expect(nao.filter((f) => chamou(f, marca(nome)))).toEqual([]);
  });

  it('caracteres de regex no nome ou no apelido são texto, não padrão', () => {
    for (const nome of ['.*', 'Jo(ana', 'a|b', 'Ana+', '[x']) {
      expect(() => regexAtivacao(marca(nome, [nome]))).not.toThrow();
      expect(chamou('qualquer coisa que se diga', marca(nome, [nome]))).toBe(false);
    }
  });

  it('nome vazio vindo da rota cai no padrão', () => {
    expect(lerMarca({ name: '   ', wake_aliases: [' ', 7] })).toEqual({ ...MARCA_PADRAO, wake_aliases: [] });
    expect(chamou('qualquer coisa', lerMarca(null))).toBe(false);
  });

  it('antes de a rota responder, as variantes do nome padrão já ativam', () => {
    for (const f of ['Bruninha, oi', 'broninha, acende a luz', 'Pruninha']) expect(chamou(f, lerMarca(null))).toBe(true);
  });

  it('entrega só o pedido, e null sem o nome', () => {
    expect(pedido('Bruninha, Bruninha, acende a luz', MARCA_PADRAO)).toBe('acende a luz');
    expect(pedido('a Bruna mandou acender a luz', MARCA_PADRAO)).toBeNull();
  });
});

describe('privacidade do microfone', () => {
  it('sem o aceite, o reconhecimento do navegador precisa do aviso', () => {
    vi.stubGlobal('localStorage', { getItem: () => null });
    expect(avisoAceito()).toBe(false);
    vi.stubGlobal('localStorage', { getItem: (k: string) => (k === AVISO_MICROFONE ? '1' : null) });
    expect(avisoAceito()).toBe(true);
    vi.stubGlobal('localStorage', { getItem: () => { throw new Error('bloqueado'); } });
    expect(avisoAceito()).toBe(false);
    expect(precisaAviso('browser', false)).toBe(true);
    expect(precisaAviso('whisper', false)).toBe(false);
    expect(precisaAviso('browser', true)).toBe(false);
  });

  // A tela não renderiza sem DOM: estas conferem a ordem no código da página.
  it('o único reconhecimento do navegador é barrado antes de ser criado', () => {
    expect(pagina.match(/new SR\(\)/g)).toHaveLength(1);
    const trava = pagina.indexOf('if (!SR || !avisoAceito()) return false;');
    expect(trava).toBeGreaterThan(-1);
    expect(trava).toBeLessThan(pagina.indexOf('new SR()'));
  });

  it('mãos livres vem desligado e desligado não abre o microfone', () => {
    expect(pagina).toMatch(/const DEFAULTS: Settings = \{[^}]*\bautoListen: false,/);
    expect(shouldAutoStartMic({ autoListen: false, tourOpen: false, onPhone: false, alreadyAttempted: false, micActive: false })).toBe(false);
  });

  it('o diário só leva o texto de quem falava com ela', () => {
    expect(pagina).toMatch(/const perto = falta > -90000 \|\| chamou\(said\)/);
    expect(pagina).toContain("texto: perto && !segredo ? said : ''");
  });

  it('frase sem o nome é descartada antes do chat, do histórico e da conferência de voz', () => {
    const trecho = (de: string, ate: string) => {
      const i = pagina.indexOf(de);
      expect(i).toBeGreaterThan(-1);
      return pagina.slice(i, pagina.indexOf(ate, i));
    };
    // ouvido contínuo do navegador
    const commit = trecho('const commit = () => {', 'isOwnerVoice(');
    expect(commit).toMatch(/!chamou\(said\)\) \{\s+mostraOuviu\(said\);\s+return void segundaChance\([^;]*comEla \|\| diario\('ignorada'/);
    // a segunda chance: só ordem, nunca portão, só no modelo deste PC, e só segue se o som tiver o nome
    const chance = trecho('const segundaChance = async', 'const commit = () => {');
    expect(chance).toMatch(/!\(pareceOrdem\(said\) \|\| conhecida\) \|\| PORTAO\.test\(said\)/);
    // freio próprio: o barulho da sala, que gasta o outro, não cala a segunda chance
    expect(chance).toContain('const freio = freioChanceRef.current');
    expect(chance).toMatch(/transcribeAudio\([^;]*, true\)/);
    expect(chance.indexOf("if (nomeSolto(pedido(text || ''))")).toBeLessThan(chance.indexOf('heardRef.current('));
    expect(chance).not.toMatch(/setLog|say\(|respond\(|localStorage|fetch\(/);
    expect(commit).not.toMatch(/setLog|say\(|respond\(|localStorage|fetch\(/);
    // esperando o pedido, o nome repetido não vira outro "Oi" por cima dele
    const socorro = trecho("nota('ignorada', 'o navegador não ouviu, nem o modelo local')", "nota('aceita', 'pelo modelo local')");
    expect(socorro).toMatch(/wakeWord && chamou\(said\) && nomeSolto\(pedido\(said\)\)\) return nota\('ignorada'/);
    // o que aparece na tela some sozinho, não é guardado e nunca é portão nem senha
    const mostra = trecho('const mostraOuviu = useCallback(', '}, []);');
    expect(mostra).toMatch(/secreto\(t\) \|\| PORTAO\.test\(t\)/);
    expect(mostra).toMatch(/setOuviu\(null\), 6000/);
    expect(mostra).not.toMatch(/setLog|say\(|localStorage|fetch\(/);
    // caminho comum aos dois ouvidos
    const comum = trecho('const handleHeard = useCallback(', 'await respond(said)');
    const antes = comum.slice(0, comum.indexOf('!chamou(said)) {'));
    expect(antes).not.toBe(comum.slice(0, -1));
    expect(antes.replace(/const ignore = [\s\S]*?resume\(\);\s*\};/, '')).not.toMatch(/setLog|say\(|respond\(|ignore\(|localStorage|fetch\(/);
    // Whisper
    const whisper = trecho('const { text } = await transcribeAudio(', 'isOwnerBlob(blob)');
    expect(whisper).toMatch(/!chamou\(said\)[^\n]*\{\s+mostraOuviu\(said\);\s+return resume\(\);/);
    expect(whisper).not.toMatch(/setLog|say\(|respond\(|handleHeard\(/);
  });
});

describe('eco', () => {
  it.each([
    ['Ligando o ar condicionado em frio', 'desliga o ar condicionado'],
    ['Acendi a luz do quarto.', 'apaga a luz do quarto'],
  ])('depois de "%s", o pedido "%s" não é eco', (resposta, dito) => {
    expect(isPastEcho(dito, [resposta])).toBe(false);
  });

  it('a repetição longa da própria fala é eco', () => {
    const fala = 'A previsão para amanhã é de sol com poucas nuvens e máxima de vinte e cinco graus.';
    expect(isPastEcho(fala, [fala])).toBe(true);
  });
});
