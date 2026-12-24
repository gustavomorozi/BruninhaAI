/**
 * Duas janelas da assistente ouvindo ao mesmo tempo derrubam a escuta uma da outra sem parar, porque
 * o navegador só mantém um reconhecimento por vez. Só uma ouve; a outra espera a primeira fechar.
 */
export function criaVez(locks: Pick<LockManager, 'request'> | undefined): () => Promise<void> {
  let vez: Promise<void> | undefined;
  return () =>
    (vez ??= new Promise<void>((ok) => {
      if (!locks) return ok();
      // a promessa que nunca termina segura a vez até a janela fechar
      locks.request('bruninha.escuta', () => (ok(), new Promise<void>(() => undefined))).catch(() => ok());
    }));
}

export const minhaVez = criaVez(typeof navigator === 'undefined' ? undefined : navigator.locks);

/** Esperou isto pela vez: há mesmo outra janela ouvindo (recarregar a página solta a vez na hora). */
export const OUTRA_JANELA_MS = 4000;
