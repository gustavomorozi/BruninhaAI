import { describe, expect, it } from 'vitest';

import { CORES, contraste, corDoValor, cssDoTema, legivel, sobre } from './tema';

const amostras = [...CORES.map((c) => c.hex), '#000000', '#ffffff', '#101040', '#ffffcc', '#808080'];

describe('tema', () => {
  it('usa azul por padrão e para valores inválidos', () => {
    expect(corDoValor(null)).toBe(CORES[0].hex);
    expect(corDoValor('rosa-choque')).toBe(CORES[0].hex);
    expect(corDoValor('verde')).toBe('#2fd574');
    expect(corDoValor('#AA00FF')).toBe('#aa00ff');
  });

  it('ajusta qualquer cor para AA como texto nos dois modos', () => {
    for (const cor of amostras)
      for (const fundo of ['#1a1a24', '#f4f4f5']) expect(contraste(legivel(cor, fundo), fundo)).toBeGreaterThanOrEqual(4.5);
  });

  it('escolhe texto legível sobre o botão preenchido', () => {
    for (const cor of amostras) expect(contraste(cor, sobre(cor))).toBeGreaterThanOrEqual(4.5);
  });

  it('não mexe nas cores de alerta e erro', () => {
    expect(cssDoTema('#2f9bff')).not.toMatch(/--color-(error|warning|success)/);
  });
});
