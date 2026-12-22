import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { exportarAjustes, importarAjustes, lerPrefs, limparPrefs, permitido, salvarPrefs, textoDoErro } from './ajustes';

const guarda = new Map<string, string>();
beforeEach(() => {
  guarda.clear();
  vi.stubGlobal('localStorage', {
    getItem: (k: string) => guarda.get(k) ?? null,
    setItem: (k: string, v: string) => void guarda.set(k, v),
    removeItem: (k: string) => void guarda.delete(k),
  });
});
afterEach(() => vi.unstubAllGlobals());

const responder = (corpo: unknown, status = 200) => {
  const f = vi.fn(async (_url: string, _init?: RequestInit) => new Response(JSON.stringify(corpo), { status }));
  vi.stubGlobal('fetch', f);
  return f;
};

describe('central de configurações', () => {
  it('guarda as preferências sem perder o resto da tela de voz', () => {
    guarda.set('ultron.settings', JSON.stringify({ orb: 'neural', rate: 9 }));
    expect(lerPrefs().rate).toBe(1.05); // valor inválido cai no padrão
    expect(salvarPrefs({ ears: 'whisper' }).ears).toBe('whisper');
    expect(JSON.parse(guarda.get('ultron.settings')!)).toEqual({ orb: 'neural', rate: 9, ultron: 2, ears: 'whisper' });
    expect(limparPrefs({ ears: 'x', callMe: 'a'.repeat(41), sobra: 1 })).toEqual({});
    expect(limparPrefs(null)).toEqual({});
  });

  it('mostra o erro do servidor em português', () => {
    expect(textoDoErro({ detail: { erros: { A: 'Use de 5 a 600.' } } }, 400)).toBe('Use de 5 a 600.');
    expect(textoDoErro({ detail: 'Falta confirmar.' }, 400)).toBe('Falta confirmar.');
    expect(textoDoErro(null, 404)).toContain('versão antiga');
  });

  it('permissão só com um sim do servidor', async () => {
    responder({ grupos: [], opcoes: [{ chave: 'ASSISTANT_VISION', valor: '1' }] });
    expect(await permitido('ASSISTANT_VISION')).toBe(true);
    expect(await permitido('ASSISTANT_PILOT')).toBe(false);
    responder({}, 500);
    expect(await permitido('ASSISTANT_VISION')).toBe(false);
  });

  it('exporta sem o nome da pessoa e importa sem ligar o microfone', async () => {
    salvarPrefs({ callMe: 'Fulano', autoListen: true, ears: 'whisper' });
    responder({ tipo: 'configuracoes-assistente', versao: 1, valores: { ASSISTANT_COLOR: '#ff5fb0' } });
    const copia = await exportarAjustes();
    expect(JSON.stringify(copia)).not.toContain('Fulano');
    guarda.clear();
    const f = responder({ grupos: [], opcoes: [], salvas: [], mudar: [], fora: [], reiniciar: false });
    const previa = await importarAjustes(JSON.stringify(copia));
    expect(previa.mudar.map((m) => m.rotulo)).toEqual(['Quem entende a sua fala']);
    expect(guarda.size).toBe(0); // sem confirmar, nada muda
    await importarAjustes(JSON.stringify(copia), true);
    expect(lerPrefs()).toMatchObject({ ears: 'whisper', autoListen: false });
    expect(JSON.parse(String(f.mock.calls[0][1]?.body))).toEqual({ versao: 1, valores: copia.valores, confirmar: false });
    // e nunca afrouxa: a fala não volta ao navegador nem o nome deixa de ser pedido
    const solto = JSON.stringify({ versao: 1, valores: {}, tela: { ears: 'browser', wakeWord: false, autoListen: true, respostaS: 30 } });
    expect((await importarAjustes(solto, true)).fora).toHaveLength(4);
    expect(lerPrefs()).toMatchObject({ ears: 'whisper', wakeWord: true, autoListen: false, respostaS: 12 });
    await expect(importarAjustes('nada')).rejects.toThrow('não é de configurações');
  });
});
