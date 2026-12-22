// Título da janela: o programa da bandeja lê o estado daqui para desenhar o orbe sobre outras telas.
export type Fase = 'idle' | 'listening' | 'thinking' | 'speaking';

/** `chamado`: o nome foi reconhecido (ou vale a continuação) e a assistente está ouvindo o pedido. */
export function tituloDaJanela(produto: string, fase: Fase, chamado: boolean): string {
  const estado =
    fase === 'thinking' ? 'pensando' : fase === 'speaking' ? 'falando' : fase === 'listening' && chamado ? 'ouvindo' : '';
  return estado ? `${produto} · ${estado}` : produto;
}
