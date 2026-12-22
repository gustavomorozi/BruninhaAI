import { describe, expect, it } from 'vitest';

// A mesma tabela que o programa da bandeja usa (tests/bruninha/test_chamado.py).
import tabela from '../../../tests/bruninha/chamado_casos.json?raw';
import { chamou, pedido } from './marca';

const CASOS = JSON.parse(tabela) as Array<[string, string, string | null]>;

describe('só responde quando é com ela', () => {
  it.each(CASOS)('%s: "%s"', (name, frase, esperado) => {
    const marca = { product_name: 'x', name, wake_aliases: [] };
    expect(chamou(frase, marca)).toBe(esperado !== null);
    // só chamaram: a tela usa "Oi" como pedido
    expect(pedido(frase, marca)).toBe(esperado === '' ? 'Oi' : esperado);
  });
});
