import path from 'path';
import { createLogger, defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';
import { VitePWA } from 'vite-plugin-pwa';
import { guard } from './vite-guard';
import { semRepetir } from './vite-log';
// @ts-expect-error módulo sem tipos: o projeto não instala os tipos do Node
import { haPontePlugin } from './ha-ponte.mjs';

// VITE_SUPABASE_ANON_KEY is intentionally NOT required here: a missing key
// disables the savings leaderboard at runtime (see src/lib/supabase.ts) rather
// than failing the build, so the package/app stays publishable without it.
// ultron gui sets the proxy target without exposing an absolute API URL to the
// browser, so requests stay on Vite's origin even on a custom frontend port.
const apiTarget = process.env.OPENJARVIS_VITE_PROXY_TARGET
  || process.env.VITE_API_URL
  || 'http://localhost:8000';
const omniTarget = (process.env.OMNIROUTE_URL || 'http://127.0.0.1:20128')
  .replace(/\/v1\/?$/, '')
  .replace(/\/+$/, '');
const omniKey = (process.env.OMNIROUTE_API_KEY || '').trim();

const customLogger = createLogger();
customLogger.error = semRepetir(customLogger.error.bind(customLogger));

export default defineConfig({
  customLogger,
  define: {
    'import.meta.env.VITE_ULTRON_CLOUD_MODEL': JSON.stringify(
      process.env.ULTRON_CLOUD_MODEL || process.env.OMNIROUTE_MODEL || 'ultron-free',
    ),
  },
  resolve: {
    alias: {
      '@': path.resolve(import.meta.dirname, './src'),
    },
  },
  plugins: [
    guard(process.env.VITE_API_URL),
    haPontePlugin(apiTarget),
    react(),
    tailwindcss(),
    VitePWA({
      registerType: 'autoUpdate',
      manifest: {
        name: 'BruninhaAI',
        short_name: 'BruninhaAI',
        description: 'Assistente de IA no seu próprio computador',
        theme_color: '#0f243c',
        background_color: '#07070b',
        display: 'standalone',
        icons: [
          { src: 'pwa-192x192.png', sizes: '192x192', type: 'image/png' },
          { src: 'pwa-512x512.png', sizes: '512x512', type: 'image/png' },
        ],
      },
      workbox: {
        globPatterns: ['**/*.{js,css,html,ico,png,svg}'],
        navigateFallbackDenylist: [/^\/v1\//, /^\/health/, /^\/dashboard/, /^\/api\//],
      },
    }),
  ],
  build: {
    outDir: '../src/ultron/server/static',
    emptyOutDir: true,
    // Preserve the Vite 6 browser baseline for existing desktop webviews.
    target: ['es2020', 'edge88', 'firefox78', 'chrome87', 'safari14'],
    rolldownOptions: {
      output: {
        codeSplitting: {
          groups: [
            { name: 'react', test: /node_modules[\\/](react|react-dom)[\\/]/ },
            {
              name: 'markdown',
              test: /node_modules[\\/](react-markdown|rehype-highlight|remark-gfm)[\\/]/,
            },
            { name: 'charts', test: /node_modules[\\/]recharts[\\/]/ },
            { name: 'router', test: /node_modules[\\/]react-router[\\/]/ },
          ],
        },
      },
    },
  },
  server: {
    hmr: { overlay: false }, // aviso de programador não cobre a tela de quem usa
    port: 5173,
    proxy: {
      // ws: true is required for the /v1/agents/events WebSocket. Without it
      // Vite proxies the HTTP request but not the upgrade, so the socket never
      // opens — no error, no close event, just silence — and every live agent
      // view sits empty in dev while working in a production build.
      '/v1': {
        target: apiTarget,
        changeOrigin: true,
        ws: true,
      },
      '/health': apiTarget,
      '/api': apiTarget,
      // Voice mode talks to the local OmniRoute gateway directly: ~0.3s to
      // first token vs ~4.6s through the agent server's tool-laden prompt.
      // It adds the user's key, so vite-guard.ts lets only the UI's own request in.
      '/omni': {
        target: omniTarget,
        changeOrigin: true,
        rewrite: (p) => p.replace(/^\/omni/, ''),
        ...(omniKey ? { headers: { Authorization: `Bearer ${omniKey}` } } : {}),
      },
    },
  },
});
