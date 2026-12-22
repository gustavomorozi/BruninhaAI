// Must stay the first import: fills in crypto.randomUUID before any module uses it.
import './lib/polyfills';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router';
import { ErrorBoundary } from './components/ErrorBoundary';
import App from './App';
import { UltronPage } from './pages/UltronPage';
import { apiFetch, authHeaders, initApiBase } from './lib/api';
import { hub, onPhone } from './lib/phone';
import { initAnalytics } from './lib/analytics';
import './index.css';
import { aoMudarMarca, getMarca } from './lib/marca';
import { ligarMarcaECor } from './lib/corServidor';
import { aplicarLeve } from './lib/leve';
import { aplicarTema } from './lib/tema';

function applyTheme() {
  try {
    const raw = localStorage.getItem('openjarvis-settings');
    const settings = raw ? JSON.parse(raw) : {};
    const theme = settings.theme || 'system';
    if (theme === 'dark') {
      document.documentElement.classList.add('dark');
      document.documentElement.classList.remove('light');
    } else if (theme === 'light') {
      document.documentElement.classList.add('light');
      document.documentElement.classList.remove('dark');
    }
  } catch { /* use system default */ }
}

applyTheme();
aplicarLeve();
aplicarTema();

// Fetch the API base URL from the Tauri backend before rendering.
// This ensures ULTRON_PORT is defined in one place (the Rust backend).
// In non-Tauri environments this is a no-op.
initApiBase().finally(() => {
  // Kick off analytics init in the background — it's never awaited so
  // a slow/failed identity fetch never delays UI render.
  void initAnalytics();

  const titular = () => {
    document.title = getMarca().product_name;
  };
  titular();
  aoMudarMarca(titular);
  void ligarMarcaECor(
    () => (onPhone() ? fetch(`${hub()}/v1/assistant/brand`, { headers: authHeaders() }) : apiFetch('/v1/assistant/brand')),
    async (corpo) => {
      if (onPhone()) return; // a bandeja e a bolinha são do PC
      await apiFetch('/v1/assistant/brand', { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: corpo });
    },
  );

  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <ErrorBoundary>
        <BrowserRouter>
          {/* The Android app is the Ultron HUD only: no desktop setup, dashboard or updater. */}
          {onPhone() ? <UltronPage /> : <App />}
        </BrowserRouter>
      </ErrorBoundary>
    </StrictMode>,
  );
});
