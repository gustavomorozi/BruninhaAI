import { describe, expect, it } from 'vitest';

import { respondePergunta, terminaEmPergunta } from './voz';

describe('terminaEmPergunta', () => {
  it('reconhece a pergunta no fim da resposta', () => {
    expect(terminaEmPergunta('Quer que eu apague também?')).toBe(true);
    expect(terminaEmPergunta('Você perguntou: "tudo bem?" ')).toBe(true);
    expect(terminaEmPergunta('Pronto. Alguma dúvida? Estou aqui.')).toBe(false);
  });
});

describe('respondePergunta', () => {
  it.each(['sim', 'pode ser a da sala', 'não, deixa como está'])('aceita na janela: %s', (frase) => {
    expect(respondePergunta(frase, 12_000, 5_000)).toBe(true);
  });
  it('fora da janela exige o nome', () => {
    expect(respondePergunta('sim', 12_000, 12_000)).toBe(false);
  });
  it.each(['mãe, cadê a chave', 'gente, o jantar está pronto', 'a seguir, o jogo de hoje', 'a Bruninha falou que não dá'])(
    'é com outra pessoa ou TV: %s',
    (frase) => expect(respondePergunta(frase, 12_000, 5_000)).toBe(false),
  );
});
