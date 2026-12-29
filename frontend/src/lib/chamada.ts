/** Espera um botão de fora chamar. O servidor segura o pedido até alguém apertar, então a resposta sai na hora.
 * A primeira resposta só diz onde a conta está: apertos de antes de a tela abrir não valem. */
export function esperaChamadas(
  pede: (visto: number, signal: AbortSignal) => Promise<Response>,
  chamou: () => void,
  erroMs = 5000,
): () => void {
  const fim = new AbortController();
  void (async () => {
    let visto = -1;
    while (!fim.signal.aborted) {
      try {
        const r = await pede(visto, fim.signal);
        if (!r.ok) throw new Error(String(r.status));
        const n = Number((await r.json()).n);
        if (!Number.isInteger(n)) throw new Error('resposta estranha');
        if (visto >= 0 && n > visto) chamou();
        visto = n; // menor que antes: o servidor reiniciou, só acerta a conta
      } catch {
        if (fim.signal.aborted) return;
        await new Promise((ok) => setTimeout(ok, erroMs));
      }
    }
  })();
  return () => fim.abort();
}
