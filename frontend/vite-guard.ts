// Travas do servidor do Vite, que é quem serve a tela no dia a dia (`ultron gui`).
//
// 1. /omni: o proxy acrescenta a chave do OmniRoute ao pedido. Só passa o único pedido que
//    a tela faz, vindo da própria tela; outro site, outra porta ou outro caminho recebe 403.
//    Os demais proxies (/v1, /health, /api) não levam chave e repassam Origin e
//    Sec-Fetch-Site ao servidor, que confere os dois (src/ultron/server/origin_guard.py).
// 2. CSP: uma resposta da IA não consegue carregar nada de fora, nem imagem.
import type { Plugin } from 'vite';

type Headers = Record<string, string | string[] | undefined>;
// Só o que se usa aqui: o projeto não instala os tipos do Node.
type Req = { method?: string; url?: string; headers: Headers };
type Res = { statusCode: number; setHeader(name: string, value: string): unknown; end(body: string): unknown };

const OMNI_PATH = '/omni/v1/chat/completions';
const LOOPBACK = /^(localhost|127\.0\.0\.1|\[::1\])(:\d+)?$/i;

export function omniAllowed(method: string | undefined, url: string | undefined, headers: Headers): boolean {
  const { host, origin } = headers;
  const site = headers['sec-fetch-site'];
  return (
    method === 'POST' &&
    url === OMNI_PATH &&
    typeof host === 'string' &&
    LOOPBACK.test(host) &&
    typeof origin === 'string' &&
    origin.toLowerCase() === `http://${host.toLowerCase()}` &&
    (site === undefined || site === 'same-origin') &&
    /^application\/json\b/i.test(String(headers['content-type'] ?? ''))
  );
}

const LOCAL_HTTP = 'http://localhost:* http://127.0.0.1:*';
const LOCAL_WS = 'ws://localhost:* ws://127.0.0.1:*';
const CDN = 'https://cdn.jsdelivr.net';
const COMMON = "object-src 'none'; base-uri 'self'; form-action 'self'";

/** A política de cada página. `api` é o servidor, quando VITE_API_URL aponta para outro lugar. */
export function cspFor(url: string | undefined, api = ''): string {
  const path = (url ?? '/').split('?')[0];
  // Duas páginas em iframe, sem nenhum texto da IA, buscam three.js e MediaPipe na CDN.
  if (path.startsWith('/sentinel/') || path.startsWith('/vision-tracker/')) {
    const models = path.startsWith('/vision-tracker/') ? ' https://storage.googleapis.com' : '';
    return (
      `default-src 'self'; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob: ${CDN}; ` +
      `style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; worker-src 'self' blob:; ` +
      `connect-src 'self' data: blob: ${LOCAL_HTTP} ${CDN}${models}; ` +
      `frame-ancestors 'self' ${LOCAL_HTTP}; ${COMMON}`
    );
  }
  let remote = '';
  try {
    const { origin, protocol, host } = new URL(api);
    remote = ` ${origin} ${protocol === 'https:' ? 'wss' : 'ws'}://${host}`;
  } catch {
    /* sem endereço próprio: só este PC */
  }
  return (
    // 'unsafe-inline': o Vite põe um script embutido na página para o React.
    `default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; ` +
    `img-src 'self' data: blob:; font-src 'self' data:; media-src 'self' data: blob:; ` +
    `worker-src 'self' blob:; connect-src 'self' ${LOCAL_HTTP} ${LOCAL_WS}${remote}; ` +
    `frame-src 'self' ${LOCAL_HTTP}; frame-ancestors 'self'; ${COMMON}`
  );
}

export function guard(api = ''): Plugin {
  const check = (message: unknown, res: Res, next: () => void) => {
    const req = message as Req;
    // startsWith, e não igualdade: o proxy do Vite também casa pelo começo do endereço.
    if (req.url?.startsWith('/omni') && !omniAllowed(req.method, req.url, req.headers)) {
      res.statusCode = 403;
      res.end('Origin not allowed');
      return;
    }
    res.setHeader('Content-Security-Policy', cspFor(req.url, api));
    res.setHeader('X-Content-Type-Options', 'nosniff');
    next();
  };
  // Sem devolver função: assim o Vite instala a trava antes dos proxies dele.
  return {
    name: 'bruninha-guard',
    configureServer: (server) => void server.middlewares.use(check),
    configurePreviewServer: (server) => void server.middlewares.use(check),
  };
}
