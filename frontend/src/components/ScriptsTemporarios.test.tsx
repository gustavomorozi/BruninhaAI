import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it } from 'vitest';
import { ScriptsTemporarios, pedeScripts, porGrupo } from './ScriptsTemporarios';

const script = { id: 'cinema', nome: 'Cinema', grupo: 'Sala', passos: ['liga a TV'], no_ha: false, desfaz: false, rodando: false };

describe('aba dos scripts temporários', () => {
  it('só abre com pedido claro', () => {
    for (const f of ['criar script temporário', 'Bruninha, cria um script temporário', 'ative o modo script', 'abre os scripts temporários', 'quero criar um clipes temporário'])
      expect(pedeScripts(f), f).toBe(true);
    for (const f of ['o que é um script temporário', 'cria um script em python', 'não quero criar script temporário', 'liga a luz', 'cria um clipe da festa'])
      expect(pedeScripts(f), f).toBe(false);
  });
  it('agrupa na ordem da lista, e grupo desconhecido não some', () => {
    const lista = [script, { ...script, grupo: 'Quarto' }, { ...script, grupo: 'Novo' }];
    expect(porGrupo(lista, ['Quarto', 'Sala', 'Clima']).map(([g]) => g)).toEqual(['Quarto', 'Sala', 'Novo']);
  });
  it('explica o que é, os comandos e as travas', () => {
    const html = renderToStaticMarkup(
      <ScriptsTemporarios aberta nome="Ana" vez={0} onFalar={() => undefined} onMontando={() => undefined} />,
    );
    for (const t of ['O que é um script temporário?', 'Criar script temporário', 'Ana, cinema', 'Fazer agora', 'Eu vou falar', 'Travas de segurança'])
      expect(html).toContain(t);
  });
});
