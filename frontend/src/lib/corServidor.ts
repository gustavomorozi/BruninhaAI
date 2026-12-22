// A bolinha flutuante e a bandeja seguem a cor da tela: ela vai no campo opcional "color"
// do /v1/assistant/brand. Servidor sem esse campo (ou que recuse) não afeta a tela.
import { carregarMarca, getMarca } from './marca';
import { CORES, aoMudarTema, corAtual, definirTema, temEscolha } from './tema';

type Buscar = () => Promise<Response>;
type Enviar = (corpo: string) => Promise<unknown>;

/** Carrega a marca e passa a mandar a cor ao servidor. Só envia depois de ler os nomes dele,
 * para nunca gravar por cima um nome de cache. */
export async function ligarMarcaECor(buscar: Buscar, enviar: Enviar, esperaMs = 500): Promise<void> {
  let servidor: { color?: unknown } | null = null;
  await carregarMarca(async () => {
    const r = await buscar();
    if (r.ok) servidor = await r.clone().json().catch(() => null);
    return r;
  });
  const lido = servidor as { color?: unknown } | null;
  if (!lido) return;
  const mandar = () => {
    const { name, product_name } = getMarca();
    void enviar(JSON.stringify({ name, product_name, color: corAtual() })).catch(() => undefined);
  };
  const cor = typeof lido.color === 'string' && /^#[0-9a-f]{6}$/i.test(lido.color) ? lido.color.toLowerCase() : null;
  // sem escolha neste navegador, vale a cor que o servidor já tem
  if (cor && !temEscolha()) definirTema(cor);
  else if (corAtual() !== (cor ?? CORES[0].hex)) mandar();
  let espera: ReturnType<typeof setTimeout> | undefined;
  aoMudarTema(() => {
    clearTimeout(espera); // o seletor de cor dispara a cada movimento
    espera = setTimeout(mandar, esperaMs);
  });
}
