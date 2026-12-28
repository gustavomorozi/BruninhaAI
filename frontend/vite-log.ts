/** Com o servidor fora, a tela pergunta várias vezes por segundo e cada falha vira linhas
 *  no log: em horas são dezenas de MB. As falhas de ligação saem uma vez por minuto. */
export function semRepetir<F extends (msg: string, ...resto: never[]) => void>(
  escrever: F,
  agora: () => number = Date.now,
  pausaMs = 60_000,
): F {
  let ultima = -Infinity;
  return ((msg: string, ...resto: never[]) => {
    if (/proxy (socket )?error/.test(msg)) {
      if (agora() - ultima < pausaMs) return;
      ultima = agora();
    }
    escrever(msg, ...resto);
  }) as F;
}
