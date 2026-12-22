import { describe, expect, it } from 'vitest';

import { shouldAutoStartMic, shouldRetryMic, transcriptStandbyHint } from './handsFree';

describe('shouldRetryMic', () => {
  const caido = {
    autoListen: true,
    tourOpen: false,
    onPhone: false,
    mutedByUser: false,
    denied: false,
    needsNotice: false,
    trackLive: false,
    sinceLastTryMs: 12000,
  };

  it('tenta de novo quando não há trilha viva', () => {
    expect(shouldRetryMic(caido)).toBe(true);
  });

  it('espera 12 s entre tentativas', () => {
    expect(shouldRetryMic({ ...caido, sinceLastTryMs: 11999 })).toBe(false);
  });

  it.each(['tourOpen', 'onPhone', 'mutedByUser', 'denied', 'needsNotice', 'trackLive'] as const)(
    'não tenta com %s',
    (campo) => {
      expect(shouldRetryMic({ ...caido, [campo]: true })).toBe(false);
    },
  );

  it('não tenta com mãos livres desligado', () => {
    expect(shouldRetryMic({ ...caido, autoListen: false })).toBe(false);
  });
});

describe('shouldAutoStartMic', () => {
  const ready = {
    autoListen: true,
    tourOpen: false,
    onPhone: false,
    alreadyAttempted: false,
    micActive: false,
  };

  it('starts the mic when hands-free is enabled and nothing blocks it', () => {
    expect(shouldAutoStartMic(ready)).toBe(true);
  });

  it('stays off when hands-free is disabled', () => {
    expect(shouldAutoStartMic({ ...ready, autoListen: false })).toBe(false);
  });

  it('waits until the onboarding tour is closed', () => {
    expect(shouldAutoStartMic({ ...ready, tourOpen: true })).toBe(false);
  });

  it('does not auto-start on mobile phone view', () => {
    expect(shouldAutoStartMic({ ...ready, onPhone: true })).toBe(false);
  });

  it('does not re-start after the user already stopped it this session', () => {
    expect(shouldAutoStartMic({ ...ready, alreadyAttempted: true })).toBe(false);
  });

  it('skips when the microphone is already active', () => {
    expect(shouldAutoStartMic({ ...ready, micActive: true })).toBe(false);
  });
});

describe('transcriptStandbyHint', () => {
  it('explains Space and Hands-free when hands-free is off', () => {
    const hint = transcriptStandbyHint(false, false);
    expect(hint).toContain('Espaço');
    expect(hint).toContain('Mãos livres');
  });

  it('tells the user they can speak anytime when hands-free is on without wake word', () => {
    const hint = transcriptStandbyHint(true, false);
    expect(hint).toContain('Mãos livres ligado');
    expect(hint).toContain('sem apertar Espaço');
  });

  it('reminds the user to say Bruninha when wake word is also enabled', () => {
    const hint = transcriptStandbyHint(true, true);
    expect(hint).toContain('Mãos livres ligado');
    expect(hint).toContain('Bruninha');
  });
});
