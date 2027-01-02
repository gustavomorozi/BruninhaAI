import { describe, expect, it } from 'vitest';
import { Nitidez } from './leve';

describe('Nitidez', () => {
  const roda = (n: Nitidez, calma: boolean, ms: number, q = 200) => { let e = 0; for (let i = 0; i < q; i++) e = n.escala(2, false, calma, ms); return e; };
  it('desce só quando atrasa e quando descer adianta', () => {
    const n = new Nitidez(true);
    expect(roda(n, false, 33)).toBe(1.5);
    let e = 1.5; for (let i = 0; i < 400; i++) e = n.escala(2, false, false, e * 50); // custa por pixel
    expect(e).toBe(1); expect(roda(n, true, 66)).toBe(2);
  });
  it('se o atraso não é da nitidez, volta a ficar nítida', () => { expect(roda(new Nitidez(true), false, 80)).toBe(1.5); });
  it('parada vai na resolução cheia; tela comum nunca passa da própria', () => {
    expect(new Nitidez(true).escala(2, true, false, 0)).toBe(2); expect(new Nitidez(false).escala(1, false, false, 16)).toBe(1);
  });
  it('passado o aperto, volta a ficar nítida sozinha', () => { const n = new Nitidez(true); for (let i = 0, e = 1.5; i < 400; i++) e = n.escala(2, false, false, e * 50); expect(roda(n, false, 33, 20)).toBe(1); expect(roda(n, false, 33, 1200)).toBeGreaterThan(1.2); });
  it('uma travada isolada não conta', () => { const n = new Nitidez(true); roda(n, false, 33, 50); n.escala(2, false, false, 900); expect(roda(n, false, 33, 20)).toBe(1.5); });
});
