import { getMarca } from './marca';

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
export function transcriptStandbyHint(
  autoListen: boolean,
  wakeWord: boolean,
  nome: string = getMarca().name,
): string {
  if (autoListen) {
    return wakeWord
      ? `Mãos livres ligado — diga “${nome}” e depois fale. Você também pode apertar Espaço ou digitar abaixo.`
      : 'Mãos livres ligado — fale quando quiser, sem apertar Espaço. Você também pode digitar abaixo.';
  }
  return 'Aperte Espaço, toque no núcleo ou ligue o modo Mãos livres para falar. Você também pode digitar abaixo.';
}

/** Guarda que o aviso de privacidade do microfone já foi aceito. */
export const AVISO_MICROFONE = 'bruninha.avisoMicrofone';

export function avisoAceito(): boolean {
  try {
    return localStorage.getItem(AVISO_MICROFONE) === '1';
  } catch {
    return false;
  }
}

/** O reconhecimento do navegador (ou do celular) manda o áudio para fora: só liga depois do aviso. */
export function precisaAviso(ouvidos: 'browser' | 'whisper', aceito: boolean): boolean {
  return ouvidos === 'browser' && !aceito;
}

/** De quanto em quanto tempo a tela confere o microfone, e o mínimo entre duas tentativas. */
export const CONFERIR_MIC_MS = 4000;
export const ENTRE_TENTATIVAS_MS = 12000;

export type RetryMicInput = {
  autoListen: boolean;
  tourOpen: boolean;
  onPhone: boolean;
  mutedByUser: boolean;
  denied: boolean;
  needsNotice: boolean;
  trackLive: boolean;
  sinceLastTryMs: number;
};

/**
 * Mãos livres sem trilha viva (início que falhou, microfone removido, PC que voltou da
 * suspensão): tentar abrir de novo? Quem desligou no botão ou negou a permissão fica em paz.
 */
export function shouldRetryMic(i: RetryMicInput): boolean {
  if (!i.autoListen || i.tourOpen || i.onPhone || i.mutedByUser || i.denied || i.needsNotice) return false;
  return !i.trackLive && i.sinceLastTryMs >= ENTRE_TENTATIVAS_MS;
}
