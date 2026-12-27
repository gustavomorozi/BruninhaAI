import { expect, it } from 'vitest';

import pagina from '../pages/UltronPage.tsx?raw';

it('em repouso, toda animação de entrada termina: congelada, o aviso do microfone abria invisível', () => {
  const livres = pagina.match(/\.jv\[data-parada\] :is\(([^)]+)\)\{animation-play-state:running\}/)![1].split(',');
  const entradas = [...pagina.matchAll(/^(\.jv-[^{@]+)\{[^}]*animation:jv-(?![^;}]*infinite)[^;}]+/gm)].map((m) => m[1].trim());
  expect(entradas).toContain('.jv-scrim');
  expect(entradas.filter((s) => !livres.includes(s))).toEqual([]);
});
