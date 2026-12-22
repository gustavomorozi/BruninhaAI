import { describe, expect, it } from 'vitest';
import { vozReserva } from './vozReserva';

const V = [
  { name: 'Google UK English Female', lang: 'en-GB' },
  { name: 'Microsoft Zira', lang: 'en-US' },
  { name: 'Microsoft Daniel', lang: 'pt-BR' },
  { name: 'Microsoft Maria', lang: 'pt-BR' },
];

describe('vozReserva', () => {
  it('fala no idioma da pessoa, nunca em inglês', () => {
    expect(vozReserva(V, '', 'pt-BR')?.name).toBe('Microsoft Maria');
    expect(vozReserva(V.slice(0, 2), '', 'pt-BR')).toBeUndefined();
  });
  it('respeita a voz escolhida e outro idioma', () => {
    expect(vozReserva(V, 'Microsoft Daniel', 'pt-BR')?.name).toBe('Microsoft Daniel');
    expect(vozReserva(V, '', 'en-US')?.name).toBe('Microsoft Zira');
  });
});
