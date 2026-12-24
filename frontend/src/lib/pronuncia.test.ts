import { afterEach, describe, expect, it, vi } from 'vitest';

// A mesma tabela do servidor (tests/bruninha/test_pronuncia.py).
import tabela from '../../../tests/bruninha/pronuncia_casos.json?raw';
import tela from '../pages/UltronPage.tsx?raw';
import { isPastEcho } from './echo';
import { comoEco, completa, falada, lerPronuncias, type Pronuncia, pronunciaDe, salvarFalaDe, salvarPronuncias, usarPronuncias } from './pronuncia';

const { lista, casos } = JSON.parse(tabela) as { lista: Pronuncia[]; casos: [string, string][] };
afterEach(() => usarPronuncias([]));

describe('pronúncia', () => {
  it.each(casos)('"%s"', (texto, esperado) => {
    usarPronuncias(lista);
    expect(falada(texto)).toBe(esperado);
  });

  it('sem lista, nada muda', () => {
    expect(falada('O Wi-Fi caiu.')).toBe('O Wi-Fi caiu.');
    expect(comoEco('O Wi-Fi caiu.')).toBe('O Wi-Fi caiu.');
  });

  it('o eco conhece a escrita e a fala', () => {
    usarPronuncias(lista);
    const dito = [comoEco('Agora o Home Assistant está ligado de novo.')];
    expect(isPastEcho('agora o home assistant está ligado de novo', dito)).toBe(true);
    expect(isPastEcho('agora o roum assistent está ligado de novo', dito)).toBe(true);
  });

  it('linha pela metade não é salva', () => {
    expect(completa({ escrita: 'Wi-Fi', fala: '...', ativa: true })).toBe(false);
    expect(completa({ escrita: ' ', fala: 'uai', ativa: true })).toBe(false);
    expect(completa({ escrita: 'Wi-Fi', fala: 'uai fai', ativa: false })).toBe(true);
  });

  it('usa o que o servidor devolveu e mostra o motivo da recusa', async () => {
    const responde = (status: number, corpo: unknown) => vi.fn(async () => new Response(JSON.stringify(corpo), { status }));
    await lerPronuncias(responde(200, { lista }));
    expect(falada('Wi-Fi')).toBe('uai fai');
    await expect(salvarPronuncias(responde(400, { detail: 'Linha 1: falta como se fala.' }), [])).rejects.toThrow('Linha 1');
    expect(falada('Wi-Fi')).toBe('uai fai');
  });

  it('o campo do nome muda só a linha do nome, na mesma lista', async () => {
    let noServidor: Pronuncia[] = [{ escrita: 'Wi-Fi', fala: 'uai fai', ativa: true }];
    const buscar = async (_: string, o?: RequestInit) => {
      if (o?.body) noServidor = JSON.parse(String(o.body)).lista;
      return new Response(JSON.stringify({ lista: noServidor }));
    };
    await salvarFalaDe(buscar, 'Edith', ' Editi ');
    expect(noServidor.map((x) => x.fala)).toEqual(['Editi', 'uai fai']);
    expect(falada('Oi, eu sou a Edith.')).toBe('Oi, eu sou a Editi.');
    await salvarFalaDe(buscar, 'edith', 'Édite');
    expect(noServidor).toHaveLength(2);
    expect(pronunciaDe('EDITH')?.fala).toBe('Édite');
    await salvarFalaDe(buscar, 'Edith', '');
    expect(noServidor.map((x) => x.escrita)).toEqual(['Wi-Fi']);
  });

  it('a tela, o histórico e os pedidos ficam com a escrita certa', () => {
    // a troca só aparece na voz do navegador, no eco e na pergunta repetida pelo microfone
    expect(tela.match(/(?<![\w.])falada\(/g)).toHaveLength(2);
    expect(tela).toContain('if (!cru) text = falada(text);');
    expect(tela).toContain('depoisDaPergunta(ouvido, falada(fala))');
  });
});
