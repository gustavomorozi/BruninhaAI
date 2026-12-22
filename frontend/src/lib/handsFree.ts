import { NOME } from './marca';

export type AutoStartMicInput = {
  autoListen: boolean;
  tourOpen: boolean;
  onPhone: boolean;
  alreadyAttempted: boolean;
  micActive: boolean;
};

/**
 * Decide whether the HUD should automatically open the microphone on mount or
 * when returning from the onboarding tour. Uses `alreadyAttempted` so a manual
 * mute/stop by the user is respected for the rest of the session.
 */
export function shouldAutoStartMic({
  autoListen,
  tourOpen,
  onPhone,
  alreadyAttempted,
  micActive,
}: AutoStartMicInput): boolean {
  if (!autoListen) return false;
  if (tourOpen || onPhone || alreadyAttempted || micActive) return false;
  return true;
}

/**
 * Standby hint shown in the empty transcript area so new users know how to
 * talk either by hotkey/orb or with Hands-free enabled.
 */
export function transcriptStandbyHint(autoListen: boolean, wakeWord: boolean): string {
  if (autoListen) {
    return wakeWord
      ? `Mãos livres ligado — diga “${NOME}” e depois fale. Você também pode apertar Espaço ou digitar abaixo.`
      : 'Mãos livres ligado — fale quando quiser, sem apertar Espaço. Você também pode digitar abaixo.';
  }
  return 'Aperte Espaço, toque no núcleo ou ligue o modo Mãos livres para falar. Você também pode digitar abaixo.';
}
