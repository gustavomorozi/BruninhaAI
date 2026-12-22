import { describe, expect, it } from 'vitest';

import { ligarMarcaECor } from './corServidor';
import { definirTema } from './tema';

const espera = () => new Promise((ok) => setTimeout(ok, 20));

describe('cor no servidor', () => {
  it('manda a cor nova com os nomes do servidor e ignora recusa', async () => {
    const corpos: string[] = [];
    await ligarMarcaECor(
      async () => new Response(JSON.stringify({ product_name: 'LiaAI', name: 'Lia', wake_aliases: [] })),
      async (corpo) => {
        corpos.push(corpo);
        throw new Error('rota sem cor');
      },
      0,
    );
    expect(corpos).toHaveLength(0); // azul padrão: nada a avisar
    definirTema('rosa');
    definirTema('verde');
    await espera();
    expect(corpos.map((c) => JSON.parse(c))).toEqual([{ name: 'Lia', product_name: 'LiaAI', color: '#2fd574' }]);
  });
});
