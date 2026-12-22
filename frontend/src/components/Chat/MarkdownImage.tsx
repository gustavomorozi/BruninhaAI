/**
 * Imagem escrita numa resposta da IA. Nunca é carregada sozinha: só o endereço dela já
 * bastaria para levar dados da conversa a outro site (`https://site/x.png?d=...`).
 * Mostra um link, com o site à vista; quem decide abrir é a pessoa.
 */
export function MarkdownImage({ src, alt }: { src?: unknown; alt?: string }) {
  let url: URL | null = null;
  try {
    url = new URL(String(src ?? ''));
  } catch {
    /* endereço relativo ou inválido: fica só a descrição */
  }
  if (!url || !/^https?:$/.test(url.protocol)) return <span>{alt ? `[imagem: ${alt}]` : '[imagem]'}</span>;
  return (
    <a href={url.href} title={url.href} target="_blank" rel="noopener noreferrer nofollow">
      {`[imagem${alt ? `: ${alt}` : ''} (${url.host})]`}
    </a>
  );
}
