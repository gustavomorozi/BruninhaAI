import { renderToStaticMarkup } from 'react-dom/server';
import { expect, it } from 'vitest';
import { Pronuncia } from './Pronuncia';

it('abre sem servidor, explicando para que serve', () => {
  const html = renderToStaticMarkup(<Pronuncia buscar={() => new Promise(() => {})} ouvir={() => {}} />);
  expect(html).toContain('Só a voz muda');
  expect(html).toContain('Carregando');
});
