import { describe, expect, it } from 'vitest';

import { pedeRepetir, respondePergunta, terminaEmPergunta } from './voz';

describe('terminaEmPergunta', () => {
  it('reconhece a pergunta no fim da resposta', () => {
    expect(terminaEmPergunta('Quer que eu apague também?')).toBe(true);
    expect(terminaEmPergunta('Você perguntou: "tudo bem?" ')).toBe(true);
    expect(terminaEmPergunta('Pronto. Alguma dúvida? Estou aqui.')).toBe(false);
  });
  it.each(['Bora sim, so chamar. Quer jogar o que hoje', 'Certo. Qual dos dois', 'Prefere na sala ou no quarto'])('sem o sinal: %s', (r) =>
    expect(terminaEmPergunta(r)).toBe(true),
  );
  it.each(['Posso ajudar com isso.', 'Liguei a luz', 'Quem descobriu foi Cabral.', 'Se quiser, é só chamar', 'Quer mais? Não. Fim'])('não é pergunta: %s', (r) =>
    expect(terminaEmPergunta(r)).toBe(false),
  );
});

describe('pedeRepetir', () => {
  it.each(['Não entendi.', 'Desculpe, não entendi.', 'Hum. Não entendi direito.', 'Não ouvi', 'Não entendi, repita por favor.', 'Não entendi. Repita por favor.', 'Desculpe, não entendi. Pode repetir'])('sim: %s', (r) => expect(pedeRepetir(r)).toBe(true));
  it.each(['Não entendi por que caiu, mas já voltou.', 'Pronto.', 'Entendi.'])('não: %s', (r) => expect(pedeRepetir(r)).toBe(false));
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
