import { describe, expect, it } from 'vitest';

import { tituloDaJanela } from './titulo';

describe('título da janela', () => {
  it('mostra o estado e fica só no produto em repouso ou aguardando o nome', () => {
    expect(tituloDaJanela('LiaAI', 'idle', true)).toBe('LiaAI');
    expect(tituloDaJanela('LiaAI', 'listening', false)).toBe('LiaAI');
    expect(tituloDaJanela('LiaAI', 'listening', true)).toBe('LiaAI · ouvindo');
    expect(tituloDaJanela('LiaAI', 'thinking', false)).toBe('LiaAI · pensando');
    expect(tituloDaJanela('LiaAI', 'speaking', false)).toBe('LiaAI · falando');
  });
});
