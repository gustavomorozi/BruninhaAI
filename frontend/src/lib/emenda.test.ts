import { describe, expect, it } from 'vitest';
import { EMENDA_MS, ehEmenda, JaPedidas, ordemPelaMetade, pareceOrdem, semRestoDoNome } from './emenda';

describe('emenda: o resto do pedido, dito depois da pausa', () => {
  it('aceita a continuação logo em seguida', () => {
    for (const t of ['e desligar o ar condicionado', 'também desliga o ar', 'e depois liga a luz', 'aí apaga a fita'])
      expect(ehEmenda(t, 3000, 1000)).toBe(true);
  });
  it('sem ligação, sem ordem, tarde demais ou sem fala antes: continua exigindo o nome', () => {
    expect(ehEmenda('desliga o ar', 3000, 1000)).toBe(false);
    expect(ehEmenda('e aí ele falou que ligação ruim', 3000, 1000)).toBe(false);
    expect(ehEmenda('e desliga o ar', 1001 + EMENDA_MS, 1000)).toBe(false);
    expect(ehEmenda('e desliga o ar', 3000, 0)).toBe(false);
  });
});

describe('ordem que chegou sem o nome', () => {
  it('reconhece o começo de uma ordem', () => {
    for (const t of ['Desligar TV', 'liga o ar', 'por favor, apaga a luz', 'e desliga o projetor']) expect(pareceOrdem(t)).toBe(true);
  });
  it('deixa a conversa da sala de fora', () => {
    for (const t of ['eu acho que ela ligou', 'ontem eu fui lá desligar a TV', 'tinha uma ligação', '']) expect(pareceOrdem(t)).toBe(false);
  });
});

it('ordem pela metade espera o resto; a inteira segue na hora', () => {
  for (const t of ['ligar', 'Ligar.', 'desliga o', 'acende a luz do', 'liga o ar e']) expect(ordemPelaMetade(t)).toBe(true);
  for (const t of ['ligar luz', 'desligar TV', 'pausa', 'aumenta', 'Oi', 'que horas são', '', null]) expect(ordemPelaMetade(t)).toBe(false);
});

it('frase já pedida com o nome é lembrada, sem ligar para acento e pontuação', () => {
  const j = new JaPedidas();
  j.lembra('Cheguei, tô em casa!');
  j.lembra('oi');
  expect(j.tem('cheguei to em casa')).toBe(true);
  for (const t of ['cheguei', 'cheguei to em casa agora', 'oi', '']) expect(j.tem(t)).toBe(false);
  for (let i = 0; i < 300; i++) j.lembra(`frase ${i}`);
  expect(j.tem('cheguei to em casa')).toBe(false);
});

it('o nome que virou pedaço dele ainda vale conferir no som', () => {
  expect(semRestoDoNome('linha moto rosa', 'Bruninha')).toBe('moto rosa');
  expect(semRestoDoNome('Ninha, modo azul', 'Bruninha')).toBe('modo azul');
  for (const f of ['minha mãe chegou', 'cozinha limpa', 'caralho azul', 'linha', 'linha um dois três quatro cinco seis sete']) expect(semRestoDoNome(f, 'Bruninha')).toBeNull();
  expect(semRestoDoNome('dia bonito', 'Lia')).toBeNull();
});
