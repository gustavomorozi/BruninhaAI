import { describe, expect, it } from 'vitest';
import { depoisDaPergunta, isBargeIn, isPastEcho, tooShortToJudge } from './echo';

const SAID = [
  'I started a change to add a restart button in the desktop app and the browser.',
  'Self test passed: all 20 checks good in 39 seconds. Say show the report to see every check.',
];

describe('isPastEcho', () => {
  it("ignores Ultron's own words coming back through the mic", () => {
    expect(isPastEcho('self test passed all 20 checks good', SAID)).toBe(true);
    expect(isPastEcho('say show the report to see every check', SAID)).toBe(true);
    expect(isPastEcho('a restart button in the desktop app and the browser', SAID)).toBe(true);
  });
  it('lets the user through, even reusing its words', () => {
    expect(isPastEcho('Ultron, can you add a restart button in desktop app as well as browser?', SAID)).toBe(false);
    expect(isPastEcho('make sure the restart button change is minimal', SAID)).toBe(false);
    expect(isPastEcho('show the report', SAID)).toBe(false); // short command
    expect(isPastEcho('self test passed all checks', [])).toBe(false); // nothing said
  });
});

describe('isBargeIn', () => {
  const NOW = 'I started a change to add a restart button in the desktop app and the browser.';
  it('stops for you', () => {
    expect(isBargeIn('wait open chrome instead please', NOW)).toBe(true);
  });
  it('keeps talking for its own voice, misheard or not, and for noise', () => {
    expect(isBargeIn('started change restart button', NOW)).toBe(false);
    expect(isBargeIn('restart button desktop browser lyrtron', NOW)).toBe(false);
    expect(isBargeIn('hmm so', NOW)).toBe(false);
  });
});

describe('tooShortToJudge', () => {
  it('lets one- and two-word replies through without a voice check', () => {
    for (const s of ['Yes.', 'yes please', 'Stop!', 'हाँ', 'cancel it']) expect(tooShortToJudge(s)).toBe(true);
  });
  it('still checks the voice of real sentences', () => {
    for (const s of ['I said yes.', 'close the calculator', 'send it to Ravi']) expect(tooShortToJudge(s)).toBe(false);
  });
});

describe('resposta colada na pergunta dela', () => {
  const q = 'Certo. E qual é a palavra-chave?';
  it.each([
    ['e a palavra chave 10 20', '10 20'],
    ['qual é a palavra-chave, abacaxi', 'abacaxi'],
    ['e a palavra chave', ''], // só ela
    ['10 20', '10 20'],
    ['quero ouvir uma música', 'quero ouvir uma música'],
  ])('%s', (ouvido, resto) => expect(depoisDaPergunta(ouvido, q)).toBe(resto));
  it('resposta curta que repete uma palavra fica inteira', () => {
    expect(depoisDaPergunta('sala de estar', 'Qual sala?')).toBe('sala de estar');
    expect(depoisDaPergunta('vou jantar fora', 'Tem algo planejado para hoje?')).toBe('vou jantar fora');
    expect(depoisDaPergunta('algo planejado para hoje vou jantar fora', 'Tem algo planejado para hoje?')).toBe('vou jantar fora');
  });
  it('sem pergunta não corta', () => expect(depoisDaPergunta('luz ligada agora', 'Luz ligada.')).toBe('luz ligada agora'));
});
