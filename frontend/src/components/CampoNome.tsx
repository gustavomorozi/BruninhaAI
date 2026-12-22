import { useState } from 'react';
import { apiFetch, authHeaders } from '../lib/api';
import { salvarMarca, useMarca, validarNome } from '../lib/marca';
import { hub, onPhone } from '../lib/phone';

export const enviar = (corpo: string) => {
  const init = { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: corpo };
  return onPhone()
    ? fetch(`${hub()}/v1/assistant/brand`, { ...init, headers: authHeaders(init.headers) })
    : apiFetch('/v1/assistant/brand', init);
};

/** Escolha do nome da assistente: validação, prévia e Salvar; a troca vale na hora. */
export function CampoNome() {
  const { name } = useMarca();
  const [texto, setTexto] = useState(name);
  const [aviso, setAviso] = useState('');
  const [salvando, setSalvando] = useState(false);
  const valido = validarNome(texto);

  const salvar = async () => {
    if (!valido) return;
    setSalvando(true);
    setAviso('');
    try {
      const m = await salvarMarca(valido, enviar);
      setTexto(m.name);
      setAviso(`Pronto, agora é ${m.name}.`);
    } catch (e) {
      setAviso(`Não consegui salvar: ${(e as Error).message}`);
    } finally {
      setSalvando(false);
    }
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
      <div style={{ display: 'flex', gap: 8 }}>
        <input
          type="text"
          aria-label="Nome da assistente"
          value={texto}
          maxLength={40}
          onChange={(e) => {
            setTexto(e.target.value);
            setAviso('');
          }}
          onKeyDown={(e) => {
            if (e.key === 'Enter') void salvar();
          }}
          style={{ flex: 1, minWidth: 0, height: 40, padding: '0 10px', borderRadius: 10, border: '1px solid rgba(128,128,128,.45)', background: 'transparent', color: 'inherit', font: 'inherit' }}
        />
        <button
          type="button"
          disabled={!valido || valido === name || salvando}
          onClick={() => void salvar()}
          style={{ minHeight: 40, padding: '0 14px', borderRadius: 10, border: '1px solid rgba(128,128,128,.45)', background: 'transparent', color: 'inherit', font: 'inherit', cursor: 'pointer', opacity: !valido || valido === name ? 0.6 : 1 }}
        >
          Salvar
        </button>
      </div>
      <span role="status" style={{ fontSize: 12, opacity: 0.85 }}>
        {aviso || (valido ? `Diga: ${valido}, que horas são?` : 'Use de 2 a 24 letras, números ou espaços.')}
      </span>
    </div>
  );
}
