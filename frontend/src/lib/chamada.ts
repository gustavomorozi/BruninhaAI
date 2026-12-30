/** Espera um botão de fora chamar. O servidor segura o pedido até alguém apertar, então a resposta sai na hora.
 * Quem chama com microfone próprio (fora) entrega a fala depois: `falou` avisa que ela chegou.
 * A primeira resposta só diz onde a conta está: apertos de antes de a tela abrir não valem. */
export function esperaChamadas(
  pede: (visto: number, som: number, signal: AbortSignal) => Promise<Response>,
  chamou: (fora: boolean) => void,
  falou: () => void = () => undefined,
  erroMs = 5000,
): () => void {
  const fim = new AbortController();
  void (async () => {
    let visto = -1;
    let som = -1;
    while (!fim.signal.aborted) {
      try {
        const r = await pede(visto, som, fim.signal);
        if (!r.ok) throw new Error(String(r.status));
        const d = await r.json();
        const n = Number(d.n);
        const s = Number(d.som ?? 0);
        if (!Number.isInteger(n)) throw new Error('resposta estranha');
        if (visto >= 0 && n > visto) chamou(!!d.fora);
        if (som >= 0 && s > som) falou();
        som = s;
        visto = n; // menor que antes: o servidor reiniciou, só acerta a conta
      } catch {
        if (fim.signal.aborted) return;
        await new Promise((ok) => setTimeout(ok, erroMs));
      }
    }
  })();
  return () => fim.abort();
}

/** Por quantos segundos ela ainda espera a continuação, para o controle ouvir de novo; 0 = conversa encerrada. */
export function segundosDeContinuacao(fase: string, ate: number, agora: number): number {
  const s = (ate - agora) / 1000;
  return fase === 'listening' && s >= 1.5 ? Math.round(s) : 0;
}
