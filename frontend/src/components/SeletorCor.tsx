import { CORES, corAtual, definirTema, useTema } from '../lib/tema';

/** Amostras clicáveis com nome e uma cor personalizada; a troca vale na hora. */
export function SeletorCor() {
  const valor = useTema();
  const personalizada = valor.startsWith('#');
  const caixa = (ativa: boolean): React.CSSProperties => ({
    display: 'flex',
    alignItems: 'center',
    gap: 8,
    minHeight: 36,
    padding: '0 10px',
    borderRadius: 999,
    border: `1px solid ${ativa ? 'currentColor' : 'rgba(128,128,128,.35)'}`,
    background: 'transparent',
    color: 'inherit',
    font: '13px/1 system-ui, sans-serif',
    cursor: 'pointer',
  });
  const bola: React.CSSProperties = { width: 16, height: 16, borderRadius: '50%', flex: 'none' };

  return (
    <div role="group" aria-label="Cor" style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
      {CORES.map((c) => (
        <button key={c.id} type="button" aria-pressed={valor === c.id} style={caixa(valor === c.id)} onClick={() => definirTema(c.id)}>
          <span aria-hidden style={{ ...bola, background: c.hex }} />
          {c.nome}
        </button>
      ))}
      <label style={{ ...caixa(personalizada), flexDirection: 'row' }}>
        <input
          type="color"
          value={corAtual()}
          onChange={(e) => definirTema(e.target.value)}
          style={{ width: 22, height: 22, padding: 0, border: 0, background: 'none', cursor: 'pointer' }}
        />
        Personalizada
      </label>
    </div>
  );
}
