import { renderToStaticMarkup } from 'react-dom/server';
import { expect, it } from 'vitest';
import { FalaDoNome, Pronuncia } from './Pronuncia';

it('abre sem servidor, explicando para que serve', () => {
  const html = renderToStaticMarkup(<Pronuncia buscar={() => new Promise(() => {})} ouvir={() => {}} />);
  expect(html).toContain('Só a voz muda');
  expect(html).toContain('Carregando');
});

it('ao lado do nome, mostra o nome de agora', () => {
  const html = renderToStaticMarkup(<FalaDoNome buscar={() => new Promise(() => {})} ouvir={() => {}} />);
  expect(html).toContain('Como se fala “Bruninha”');
});
