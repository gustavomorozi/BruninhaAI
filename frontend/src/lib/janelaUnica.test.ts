import { describe, expect, it } from 'vitest';
import { criaVez } from './janelaUnica';

/** Uma fila como a do navegador: cada pedido roda quando o anterior solta. */
function fila() {
  const espera: (() => void)[] = [];
  let ocupada = false;
  const request = ((_: string, f: () => Promise<void>) => {
    const roda = () => {
      ocupada = true;
      void f();
    };
    if (ocupada) espera.push(roda);
    else roda();
    return new Promise(() => undefined);
  }) as unknown as LockManager['request'];
  const fecha = () => {
    ocupada = false;
    espera.shift()?.();
  };
  return { request, fecha };
}
const pronta = (p: Promise<void>) =>
  Promise.race([p.then(() => true), new Promise<boolean>((ok) => setTimeout(() => ok(false), 20))]);

describe('uma janela ouvindo por vez', () => {
  it('a segunda espera a primeira fechar', async () => {
    const f = fila();
    const a = criaVez(f);
    const b = criaVez(f);
    expect(await pronta(a())).toBe(true);
    expect(await pronta(a())).toBe(true); // pedir de novo não espera
    expect(await pronta(b())).toBe(false);
    f.fecha();
    expect(await pronta(b())).toBe(true);
  });
  it('sem suporte ou com erro, ouve normalmente', async () => {
    const quebrada = { request: () => Promise.reject(new Error('x')) } as unknown as LockManager;
    expect(await pronta(criaVez(undefined)())).toBe(true);
    expect(await pronta(criaVez(quebrada)())).toBe(true);
  });
});
