import { beforeAll, describe, expect, it, vi } from 'vitest';
import { renderToStaticMarkup } from 'react-dom/server';

let MessageBubble: typeof import('./MessageBubble').MessageBubble;
beforeAll(async () => {
  vi.stubGlobal('localStorage', { getItem: () => null, setItem: () => {}, removeItem: () => {} });
  ({ MessageBubble } = await import('./MessageBubble'));
}, 60_000);

const html = (content: string) =>
  renderToStaticMarkup(<MessageBubble message={{ id: '1', role: 'assistant', content, timestamp: 0 } as never} />);

describe('imagens nas respostas da IA', () => {
  it.each([
    '![foto](https://ruim.example/x.png?d=segredo)',
    '![foto][1]\n\n[1]: https://ruim.example/x.png?d=segredo',
    '[![foto](https://ruim.example/x.png?d=segredo)](https://outro.example)',
  ])('viram link, com o site à vista: %s', (texto) => {
    const saida = html(texto);
    expect(saida).not.toContain('<img');
    expect(saida).toContain('[imagem: foto (ruim.example)]');
    expect(saida).toContain('rel="noopener noreferrer nofollow"');
  });

  it.each([
    '![x](/v1/ultron/events?listening=true)', '![x](//ruim.example/a.png)', '![x](data:image/png;base64,AAAA)',
    '![x](javascript:alert(1))', '<img src="https://ruim.example/a.png">',
  ])('endereço relativo, perigoso ou HTML não carrega nada: %s', (texto) => {
    expect(html(texto)).not.toMatch(/<img|<[^>]*\s(?:src|href)=/);
  });

  it('o resto do Markdown continua igual', () => {
    const saida = html('**oi** [site](https://exemplo.com)');
    expect(saida).toContain('<strong>oi</strong>');
    expect(saida).toContain('href="https://exemplo.com"');
  });
});
