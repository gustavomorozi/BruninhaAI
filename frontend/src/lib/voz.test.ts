import { describe, expect, it } from 'vitest';

import { aceitaSemNome, podeUsarNavegador, temPendencia, tentativaValida } from './voz';

describe('escuta', () => {
  it('não usa o reconhecimento do navegador no modo servidor de voz ou sem aceite', () => {
    expect(podeUsarNavegador('whisper', true)).toBe(false);
    expect(podeUsarNavegador('browser', false)).toBe(false);
    expect(podeUsarNavegador('browser', true)).toBe(true);
  });

  it('só aceita frase curta sem o nome, e só dentro da janela', () => {
    expect(temPendencia({ type: 'confirm', seconds: 15 })).toBe(15);
    expect(temPendencia({ type: 'effort' })).toBe(0);
    expect(temPendencia({ type: 'confirm' })).toBe(0);
    expect(aceitaSemNome('sim, reinicia', 1000, 500)).toBe(true);
    expect(aceitaSemNome('sim, reinicia', 1000, 1500)).toBe(false);
    expect(aceitaSemNome('um dois três quatro cinco seis sete', 1000, 500)).toBe(false);
    expect(aceitaSemNome('   ', 1000, 500)).toBe(false);
    expect(aceitaSemNome('sim', 0, 500)).toBe(false);
  });

  it('descarta o microfone de uma tentativa antiga ou bloqueada', () => {
    expect(tentativaValida(2, 2, false)).toBe(true);
    expect(tentativaValida(1, 2, false)).toBe(false);
    expect(tentativaValida(2, 2, true)).toBe(false);
  });
});
