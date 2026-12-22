import { describe, expect, it } from 'vitest';

import { chamou, falarNome, getMarca, pedido, salvarMarca, validarNome } from './marca';

const marca = (name: string) => ({ product_name: `${name}AI`, name, wake_aliases: [] });

describe('nome escolhido', () => {
  it('ativa com Bruninha, Lia e Zé Maria', () => {
    for (const [nome, ouvido] of [['Bruninha', 'bruninha'], ['Lia', 'Lia'], ['Zé Maria', 'ze maria']])
      expect(pedido(`${ouvido}, que horas são?`, marca(nome))).toBe('que horas são?');
    expect(chamou('ali na sala', marca('Lia'))).toBe(false);
    expect(chamou('Maria, oi', marca('Zé Maria'))).toBe(false);
    expect(chamou('ultron, oi', marca('Lia'))).toBe(false);
  });

  it('recusa nomes inválidos', () => {
    expect(validarNome('  Zé   Maria ')).toBe('Zé Maria');
    for (const ruim of ['', 'a', 'x'.repeat(25), 'Lia!', '<b>', 'a_b']) expect(validarNome(ruim)).toBeNull();
  });

  it('troca Ultron e Jarvis na fala, menos ao contar a origem', () => {
    expect(falarNome('Sou o Ultron, ou OpenJarvis.', 'Lia')).toBe('Sou o Lia, ou Lia.');
    expect(falarNome('Sou baseado no OpenUltron.', 'Lia')).toBe('Sou baseado no OpenUltron.');
  });

  it('salva e passa a valer na hora; erro não muda nada', async () => {
    const pedidos: string[] = [];
    const ok = async (corpo: string) => {
      pedidos.push(corpo);
      return new Response(corpo);
    };
    await salvarMarca('Lia', ok);
    expect(JSON.parse(pedidos[0])).toEqual({ name: 'Lia', product_name: 'LiaAI' });
    expect(getMarca().name).toBe('Lia');
    expect(chamou('Lia, acende a luz')).toBe(true);
    expect(chamou('Bruninha, acende a luz')).toBe(false);
    await expect(salvarMarca('Bia', async () => new Response('{"detail":"não"}', { status: 400 }))).rejects.toThrow('não');
    expect(getMarca().name).toBe('Lia');
  });
});
