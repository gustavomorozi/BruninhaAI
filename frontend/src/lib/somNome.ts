// Dois toques curtos e macios ("tu-lim"): a pessoa sabe, sem olhar a tela, que o nome foi ouvido.
const NOTAS = [
  { hz: 659.26, em: 0 }, // mi
  { hz: 987.77, em: 0.09 }, // si: sobe, como quem diz "oi?"
];

/** Toca o aviso. Sintetizado na hora: nada para baixar e nada que o reconhecimento transcreva. */
export function tocarSomDoNome(ctx: AudioContext, volume = 0.22): void {
  if (ctx.state === 'suspended') void ctx.resume();
  const saida = ctx.createGain();
  saida.gain.value = volume;
  saida.connect(ctx.destination);
  const t0 = ctx.currentTime + 0.01;
  for (const { hz, em } of NOTAS) {
    // a oitava acima, bem fraca, dá o brilho de sininho
    for (const [multiplo, forca] of [[1, 1], [2, 0.18]]) {
      const osc = ctx.createOscillator();
      const env = ctx.createGain();
      const t = t0 + em;
      osc.type = 'sine';
      osc.frequency.value = hz * multiplo;
      env.gain.setValueAtTime(0.0001, t);
      env.gain.exponentialRampToValueAtTime(forca, t + 0.012);
      env.gain.exponentialRampToValueAtTime(0.0001, t + 0.32);
      osc.connect(env);
      env.connect(saida);
      osc.start(t);
      osc.stop(t + 0.34);
    }
  }
}
