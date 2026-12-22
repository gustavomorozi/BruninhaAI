import { expect, it } from 'vitest';
import { nomeStt, nomeTts } from './modelos';

const M = { stt: 'base', wake: 'tiny', tts: 'pt-BR-FranciscaNeural' };

it('diz quem transforma a fala em texto', () => {
  expect(nomeStt('browser', M, 'Chrome/140 Safari')).toBe('Google · não divulgado');
  expect(nomeStt('browser', M, 'Chrome/140 Safari Edg/140')).toBe('Microsoft · não divulgado');
  expect(nomeStt('whisper', M, '')).toBe('Whisper base · neste PC');
  expect(nomeStt('whisper', { ...M, house_stt: 'stt.nuvem_de_voz' }, '')).toBe('nuvem de voz · Home Assistant');
  expect(nomeStt('whisper', null, '')).toBe('Neste PC');
});

it('mostra o nome da voz', () => {
  expect(nomeTts(M.tts)).toBe('pt-BR-FranciscaNeural');
  expect(nomeTts(undefined)).toBe('');
});
