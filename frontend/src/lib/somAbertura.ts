// O som da abertura: dois fluxos que vêm de cada lado, sobem e se encontram; no clarão, a batida e o
// acorde. Sintetizado na hora, como o aviso do nome: nada para baixar e nada que pareça fala.

export interface SomAbertura {
  /** Os dois lados se encontraram: batida e acorde. */
  junta(): void;
  /** Some depressa (a pessoa pulou a abertura ou saiu da tela). */
  para(): void;
}

/** Notas que sobem enquanto os fios se ligam (lá menor com sétima e nona). */
const GOTAS = [440, 523.25, 659.26, 783.99, 880, 987.77, 1318.5, 1567.98];
const ACORDE = [110, 220, 329.63, 493.88, 659.26, 987.77];

/** Começa a subida. *sobe* = segundos até o encontro; se demorar mais, ela se mantém até `junta`. */
export function tocarAbertura(ctx: BaseAudioContext, sobe = 3.2, volume = 0.3): SomAbertura {
  const t0 = ctx.currentTime + 0.02;
  const geral = ctx.createGain();
  geral.gain.value = volume;
  const limite = ctx.createDynamicsCompressor();
  geral.connect(limite).connect(ctx.destination);

  const subida = ctx.createGain();
  subida.gain.setValueAtTime(0.0001, t0);
  subida.gain.exponentialRampToValueAtTime(0.12, t0 + sobe * 0.3);
  subida.gain.exponentialRampToValueAtTime(0.75, t0 + sobe);
  subida.connect(geral);

  const sopro = ctx.createBuffer(1, ctx.sampleRate * 2, ctx.sampleRate);
  const d = sopro.getChannelData(0);
  for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
  const ruido = (loop: boolean) => {
    const f = ctx.createBufferSource();
    f.buffer = sopro;
    f.loop = loop;
    return f;
  };

  const ligados: AudioScheduledSourceNode[] = [];
  for (const lado of [-1, 1]) {
    const pan = ctx.createStereoPanner();
    pan.pan.setValueAtTime(lado * 0.9, t0);
    pan.pan.linearRampToValueAtTime(0, t0 + sobe);
    pan.connect(subida);
    // o sopro do jato de luz
    const filtro = ctx.createBiquadFilter();
    filtro.type = 'bandpass';
    filtro.Q.value = 1.6;
    filtro.frequency.setValueAtTime(lado < 0 ? 220 : 420, t0);
    filtro.frequency.exponentialRampToValueAtTime(2600, t0 + sobe);
    const forca = ctx.createGain();
    forca.gain.value = 0.5;
    const r = ruido(true);
    r.connect(filtro).connect(forca).connect(pan);
    // a nota de cada lado: uma sobe, a outra desce, até ficarem iguais
    const corpo = ctx.createBiquadFilter();
    corpo.type = 'lowpass';
    corpo.frequency.setValueAtTime(240, t0);
    corpo.frequency.exponentialRampToValueAtTime(1500, t0 + sobe);
    const nota = ctx.createOscillator();
    nota.type = 'sawtooth';
    nota.detune.value = lado * 5;
    nota.frequency.setValueAtTime(lado < 0 ? 82.41 : 329.63, t0);
    nota.frequency.exponentialRampToValueAtTime(220, t0 + sobe);
    const nivel = ctx.createGain();
    nivel.gain.value = 0.16;
    nota.connect(corpo).connect(nivel).connect(pan);
    r.start(t0);
    nota.start(t0);
    ligados.push(r, nota);
  }
  // estalinhos dos fios se ligando, cada vez mais juntos e mais ao centro
  for (let i = 0; i < 26; i++) {
    const p = Math.sqrt((i + 1) / 27), t = t0 + sobe * p;
    sino(t, GOTAS[Math.min(GOTAS.length - 1, Math.floor(p * 6 + Math.random() * 2))], 0.05 + 0.07 * p, 0.16, (i % 2 ? 1 : -1) * 0.9 * (1 - p), subida);
  }

  function sino(t: number, hz: number, forca: number, dura: number, lado: number, saida: AudioNode) {
    const o = ctx.createOscillator(), g = ctx.createGain(), pan = ctx.createStereoPanner();
    o.frequency.value = hz;
    pan.pan.value = lado;
    g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(forca, t + 0.01);
    g.gain.exponentialRampToValueAtTime(0.0001, t + dura);
    o.connect(g).connect(pan).connect(saida);
    o.start(t);
    o.stop(t + dura + 0.02);
  }

  let acabou = false;
  const cala = (t: number, em: number) => {
    subida.gain.cancelScheduledValues(t);
    subida.gain.setTargetAtTime(0, t, em / 4);
    for (const f of ligados) f.stop(t + em * 2);
  };
  return {
    junta() {
      if (acabou) return;
      acabou = true;
      const t = ctx.currentTime + 0.01;
      cala(t, 0.12);
      // batida: um grave que cai
      const grave = ctx.createOscillator(), g = ctx.createGain();
      grave.frequency.setValueAtTime(130, t);
      grave.frequency.exponentialRampToValueAtTime(44, t + 0.35);
      g.gain.setValueAtTime(0.0001, t);
      g.gain.exponentialRampToValueAtTime(1, t + 0.008);
      g.gain.exponentialRampToValueAtTime(0.0001, t + 1.1);
      grave.connect(g).connect(geral);
      grave.start(t);
      grave.stop(t + 1.2);
      // o ar que se abre
      const ar = ruido(false), filtro = ctx.createBiquadFilter(), ga = ctx.createGain();
      filtro.type = 'lowpass';
      filtro.frequency.setValueAtTime(5200, t);
      filtro.frequency.exponentialRampToValueAtTime(260, t + 0.9);
      ga.gain.setValueAtTime(0.4, t);
      ga.gain.exponentialRampToValueAtTime(0.0001, t + 1);
      ar.connect(filtro).connect(ga).connect(geral);
      ar.start(t);
      ar.stop(t + 1.1);
      ACORDE.forEach((hz, i) => sino(t + i * 0.035, hz, 0.24 / (1 + i * 0.35), 2.6 - i * 0.15, (i % 2 ? 0.5 : -0.5) * (i / 5), geral));
    },
    para() {
      if (acabou) return;
      acabou = true;
      cala(ctx.currentTime, 0.15);
    },
  };
}
