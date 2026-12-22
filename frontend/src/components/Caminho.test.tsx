import { describe, expect, it } from 'vitest';
import { curto, tempo } from './Caminho';

describe('Caminho', () => {
  it('escreve o tempo como se lê', () => {
    expect(tempo(340)).toBe('340 ms');
    expect(tempo(1840)).toBe('1,8 s');
  });
  it('mostra o modelo sem o provedor na frente', () => {
    expect(curto('nvidia/nvidia/nemotron-3.5')).toBe('nemotron-3.5');
    expect(curto('Home Assistant')).toBe('Home Assistant');
  });
});
