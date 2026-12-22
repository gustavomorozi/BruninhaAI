/** A voz do navegador para quando a principal falha: sempre no idioma da pessoa. */
export function vozReserva<V extends { name: string; lang: string }>(vozes: V[], escolhida: string, idioma: string): V | undefined {
  const dela = escolhida && vozes.find((v) => v.name === escolhida);
  if (dela) return dela;
  const alvo = idioma.replace('_', '-').toLowerCase();
  const iguais = vozes.filter((v) => v.lang.replace('_', '-').toLowerCase() === alvo);
  const lista = iguais.length ? iguais : vozes.filter((v) => v.lang.slice(0, 2).toLowerCase() === alvo.slice(0, 2));
  return lista.find((v) => /natural/i.test(v.name)) ?? lista.find((v) => /francisca|maria|google/i.test(v.name)) ?? lista[0];
}
