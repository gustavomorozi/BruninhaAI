import { describe, expect, it } from 'vitest';

import { avisoDaEscuta, pedeParaDeOuvir, podeReligar } from './voz';

describe('pedeParaDeOuvir', () => {
  it.each(['para de ouvir', 'Bruninha, pare de me escutar por favor', 'desliga o microfone'])('aceita: %s', (f) => {
    expect(pedeParaDeOuvir(f)).toBe(true);
  });
  it.each(['para', 'para de tocar música', 'como faço para ele parar de ouvir o microfone?'])('não é: %s', (f) => {
    expect(pedeParaDeOuvir(f)).toBe(false);
  });
});

describe('religar a escuta', () => {
  it('só com o aceite do servidor', () => {
    expect([200, 404].map(podeReligar)).toEqual([true, true]);
    expect([403, 401, 500, null].map(podeReligar)).toEqual([false, false, false, false]);
  });
  it('avisa quando é recusado', () => {
    expect(avisoDaEscuta(false, 403)).toContain('trava do dono');
    expect(avisoDaEscuta(false, 200)).toBe('');
    expect(avisoDaEscuta(true, null)).toContain('só nesta tela');
  });
});
