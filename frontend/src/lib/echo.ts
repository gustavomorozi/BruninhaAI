/** Lower case without accents ("não" = "nao"); other scripts keep their marks. */
export const plain = (s: string) => s.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
export const WORD = /[\p{L}\p{M}\p{N}']+/gu;

/**
 * Heard text that is Ultron's own recent words coming back through a mic.
 * An echo repeats its words in order, so a heard word counts only inside a run
 * of 3+ consecutive words that Ultron also said in a row (first 4 letters is
 * enough: recognizers mishear a little). Echo = 6+ words, 85% of them in such
 * runs. You reusing a few of its words in your own sentence is not an echo.
 * Same rule as the server's is_own_echo.
 */
export function isPastEcho(heard: string, said: string[]): boolean {
  const words = (s: string) => plain(s).match(WORD) ?? [];
  const h = words(heard);
  const p = words(said.join(' '));
  if (h.length < 6) return false;
  const same = (a: string, b: string) => a === b || (a.length >= 4 && b.startsWith(a.slice(0, 4)));
  const cut = new Array(h.length).fill(false);
  for (let i = 0; i < h.length; i++) {
    for (let j = 0; j < p.length; j++) {
      let k = 0;
      while (i + k < h.length && j + k < p.length && same(h[i + k], p[j + k])) k++;
      if (k >= 3) for (let n = i; n < i + k; n++) cut[n] = true;
    }
  }
  return cut.filter(Boolean).length >= 0.85 * h.length;
}

/**
 * You talking over Ultron (so it should stop): 3+ real words, under 30% of them
 * words it is saying now. Fewer words, or its own voice misheard, keep it talking;
 * "stop"/"wait" are handled separately. Same rule as the desktop app's is_barge_in.
 */
export function isBargeIn(heard: string, speaking: string): boolean {
  const said = plain(speaking).match(WORD) ?? [];
  const long = (plain(heard).match(WORD) ?? []).filter((w) => w.length > 3);
  const mine = long.filter((w) => said.some((r) => r === w || r.startsWith(w.slice(0, 4))));
  return long.length >= 3 && mine.length < 0.3 * long.length;
}

/**
 * A reply of 1-2 words ("yes", "stop", "cancel it") is too short to tell whose voice
 * it is: its clip is mostly room noise or Ultron's own last words, which made voice ID
 * reject the owner's "yes" while "I said yes" passed. Counted by the recognized
 * words, not the audio, so background noise can't make it look longer.
 */
export function tooShortToJudge(heard: string): boolean {
  return (heard.match(/[\p{L}\p{N}']+/gu) ?? []).length <= 2;
}

/**
 * Quem responde logo depois da pergunta dela sai colado nela: "e a palavra-chave 10 de maio".
 * Devolve só o que veio depois do fim da pergunta ('' se foi só a pergunta), ou o texto
 * inteiro quando ele não começa por ela.
 */
export function depoisDaPergunta(ouvido: string, fala: string): string {
  if (!/\?\s*$/.test(fala)) return ouvido;
  const palavras = (s: string) => [...s.matchAll(WORD)].map((m) => ({ w: plain(m[0]), fim: m.index + m[0].length }));
  const h = palavras(ouvido);
  const p = palavras(fala).slice(-8);
  const igual = (a: string, b: string) => a === b || (a.length >= 4 && b.startsWith(a.slice(0, 4)));
  let j = 0;
  let bateu = 0;
  for (let i = 0; i < h.length && i < p.length + 1 && j < p.length; i++) {
    const k = p.findIndex((x, n) => n >= j && igual(h[i].w, x.w));
    if (k < 0) continue; // uma palavra mal ouvida no meio
    bateu++;
    j = k + 1;
    if (j === p.length && bateu >= Math.min(2, p.length)) return ouvido.slice(h[i].fim).replace(/^[\s\p{P}]+/u, '');
  }
  return ouvido;
}
