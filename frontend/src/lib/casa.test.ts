import { describe, expect, it } from 'vitest';

import { lerPonte, pedidoDeTela } from './casa';
import { semAviso } from './voz';

describe('pedidoDeTela', () => {
  it.each(['abre o Home Assistant', 'Bruninha, abra o homeassistant por favor', 'mostra o painel da casa', 'abrir o HA'])(
    'abre a casa: %s',
    (frase) => expect(pedidoDeTela(frase)).toBe('casa'),
  );
  it.each(['volta para a IA', 'Bruninha volta pra você', 'fecha o Home Assistant', 'voltar para a assistente'])(
    'volta: %s',
    (frase) => expect(pedidoDeTela(frase)).toBe('ia'),
  );
  it.each(['abre o portão', 'o que é o Home Assistant?', 'abre o home assistant e apaga a luz', 'volta a tocar a música'])(
    'segue para o modelo: %s',
    (frase) => expect(pedidoDeTela(frase)).toBeNull(),
  );
});

describe('semAviso', () => {
  it('tira o "<nome> online" dito pelo programa da bandeja', () => {
    expect(semAviso('Bruninha online.')).toBe('');
    expect(semAviso('bruninha está on-line')).toBe('');
    expect(semAviso('BruninhaAI online Bruninha, acende a luz')).toContain('acende a luz');
  });
  it('não mexe em outras frases', () => {
    expect(semAviso('Bruninha, o PC está online?')).toBe('Bruninha, o PC está online?');
  });
});

describe('lerPonte', () => {
  const com = (corpo: string) => () => Promise.resolve(new Response(corpo));
  it('monta o endereço com o mesmo nome da tela', async () => {
    expect(await lerPonte('localhost', com('{"porta":5180}'))).toBe('http://localhost:5180/');
  });
  it('sem HA ou sem ponte, nada', async () => {
    expect(await lerPonte('localhost', com('{"porta":null}'))).toBeNull();
    expect(await lerPonte('localhost', com('<!doctype html>'))).toBeNull();
  });
});
