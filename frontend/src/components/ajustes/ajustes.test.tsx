import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import type { Opcao } from '../../lib/ajustes';
import { CampoOpcao, FormCasa, pedeAviso } from './pecas';

const base: Opcao = {
  chave: 'X', rotulo: 'Opção', ajuda: 'Ajuda', tipo: 'liga', grupo: 'privacidade', padrao: '0', valor: '0', escolhas: [],
  minimo: null, maximo: null, unidade: '', reiniciar: false, aviso: 'Isto sai do PC.', detalhe: false, configurado: false, exemplo: '',
} as unknown as Opcao;
const salvar = vi.fn(async () => {});

describe('peças das configurações', () => {
  it('só pede confirmação ao sair do padrão seguro', () => {
    expect(pedeAviso(base, '1')).toBe(true);
    expect(pedeAviso(base, '0')).toBe(false);
    expect(pedeAviso({ ...base, aviso: '' }, '1')).toBe(false);
  });

  it('segredo aparece só como configurado', () => {
    const html = renderToStaticMarkup(<CampoOpcao opcao={{ ...base, tipo: 'segredo', configurado: true, valor: undefined } as unknown as Opcao} salvar={salvar} />);
    expect(html).toContain('type="password"');
    expect(html).toContain('placeholder="Configurada"');
    expect(html).toContain('value=""');
  });

  it('a casa mostra o agente gravado, sem chamar de automático o que foi fixado', () => {
    const op = (chave: string, valor: string) => ({ ...base, chave, valor, configurado: !!valor }) as Opcao;
    const html = (agente: string) =>
      renderToStaticMarkup(<FormCasa salvar={salvar} opcoes={[op('HOME_ASSISTANT_URL', 'http://ha.local:8123'), op('HOME_ASSISTANT_AGENT', agente)]} />);
    expect(html('')).toMatch(/<option value="" selected="">Automático/);
    expect(html('conversation.home_assistant')).toMatch(/selected="">conversation\.home_assistant/);
  });
});
