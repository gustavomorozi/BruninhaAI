// Ícone da janela: o orbe de linhas do projeto, na cor do tema. O Chrome em modo --app
// usa o favicon na barra de tarefas, então trocar o <link> troca o ícone na hora.
import { drawSphere, makeMesh, type Mesh } from './neuralSphere';

let malha: Mesh | null = null;

/** PNG (data URL) do orbe em `cor`; `quadrado` preenche o fundo todo (ícones de instalação). */
export function desenharIcone(tamanho: number, cor: string, quadrado = false): string {
  const tela = document.createElement('canvas');
  tela.width = tela.height = tamanho;
  const g = tela.getContext('2d');
  if (!g) return '';
  g.scale(tamanho / 64, tamanho / 64); // desenha sempre numa grade de 64
  g.fillStyle = '#07070b';
  if (quadrado) g.fillRect(0, 0, 64, 64);
  else {
    g.beginPath();
    g.arc(32, 32, 32, 0, Math.PI * 2);
    g.fill();
  }
  malha ??= makeMesh(90, 30, 3, 0); // poucos fios: lê-se mesmo pequeno
  malha.kick = 0;
  // duas passadas somadas: os fios finos continuam visíveis em 32 px
  for (let i = 0; i < 2; i++) drawSphere(g, malha, 32, quadrado ? 20 : 23, 0, 0, cor);
  g.strokeStyle = cor;
  g.lineWidth = 3;
  g.beginPath();
  g.arc(32, 32, quadrado ? 27 : 30, 0, Math.PI * 2);
  g.stroke();
  return tela.toDataURL('image/png');
}

export function trocarIcone(cor: string): void {
  const links = [32, 64, 256].map((n) => {
    const link = document.createElement('link');
    link.rel = 'icon';
    link.type = 'image/png';
    link.setAttribute('sizes', `${n}x${n}`);
    link.href = desenharIcone(n, cor);
    return link;
  });
  if (links.some((l) => !l.getAttribute('href'))) return; // sem canvas: fica o ícone padrão
  document.querySelectorAll('link[rel="icon"]').forEach((l) => l.remove());
  document.head.append(...links);
}
