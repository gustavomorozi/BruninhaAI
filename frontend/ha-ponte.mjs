/**
 * Mostra o Home Assistant dentro da tela. Ele recusa ser emoldurado por outras páginas; em vez
 * de desligar essa proteção na casa toda, esta ponte escuta só neste PC e deixa só a tela da
 * assistente emoldurá-lo. O login é feito na página do próprio Home Assistant; nada é lido
 * nem guardado aqui.
 */
import http from 'node:http';
import https from 'node:https';
import net from 'node:net';
import tls from 'node:tls';
import process from 'node:process';

/** Só http(s); qualquer outra coisa é "sem Home Assistant". */
export function endereco(valor) {
  try {
    const u = new URL(String(valor || '').trim());
    return u.protocol === 'http:' || u.protocol === 'https:' ? u : null;
  } catch {
    return null;
  }
}

/** `target` e `hud` são funções: o endereço pode mudar nas configurações com a ponte no ar. */
export function haPonte({ target, hud, port }) {
  const meus = () => {
    const p = port || server.address()?.port;
    return new Set([`localhost:${p}`, `127.0.0.1:${p}`]);
  };
  // Outro site não chega à casa por esta porta (DNS rebinding, chamada de outra origem).
  const liberado = (req) => {
    const mine = meus();
    const from = req.headers.origin;
    return (
      mine.has(req.headers.host) &&
      (!from || mine.has(from.replace(/^http:\/\//, ''))) &&
      req.headers['sec-fetch-site'] !== 'cross-site'
    );
  };
  const cabecalhos = (req, to) => {
    const h = { ...req.headers, host: to.host };
    if (h.origin) h.origin = to.origin;
    if (h.referer) h.referer = `${to.origin}/`;
    // Cookie vale para todas as portas de localhost: só o do ingress do HA segue adiante.
    const cookie = String(h.cookie || '').split(/;\s*/).filter((c) => c.startsWith('ingress_session=')).join('; ');
    if (cookie) h.cookie = cookie;
    else delete h.cookie;
    return h;
  };
  const resposta = (r, to) => {
    const h = { ...r.headers };
    delete h['x-frame-options'];
    // As regras do próprio HA continuam; só muda quem pode emoldurar.
    const dele = [h['content-security-policy'] || []]
      .flat()
      .map((p) => p.split(';').filter((d) => d.trim() && !/^\s*frame-ancestors\b/i.test(d)).join(';'))
      .filter(Boolean);
    h['content-security-policy'] = [...dele, `frame-ancestors 'self' ${hud().join(' ')}`];
    // redirecionamento para o endereço do HA fica dentro da ponte
    if (h.location?.startsWith(`${to.origin}/`)) h.location = h.location.slice(to.origin.length);
    return h;
  };
  const porta = (to) => Number(to.port) || (to.protocol === 'https:' ? 443 : 80);
  const maquina = (to) => to.hostname.replace(/^\[|\]$/g, '');

  const server = http.createServer(async (req, res) => {
    if (!liberado(req)) return res.writeHead(403).end();
    const to = await target();
    if (!to) return res.writeHead(404).end();
    const up = (to.protocol === 'https:' ? https : http).request(
      { host: maquina(to), port: porta(to), method: req.method, path: req.url, headers: cabecalhos(req, to) },
      (r) => {
        res.writeHead(r.statusCode, resposta(r, to));
        r.pipe(res);
      },
    );
    up.on('error', () =>
      res.headersSent
        ? res.destroy()
        : res.writeHead(502, { 'content-type': 'text/plain; charset=utf-8' }).end('Home Assistant fora do ar'),
    );
    res.on('close', () => up.destroy());
    req.pipe(up);
  });
  server.on('upgrade', async (req, sock, head) => {
    sock.on('error', () => sock.destroy());
    const to = liberado(req) && (await target());
    if (!to) return sock.destroy();
    const host = maquina(to);
    const up = (to.protocol === 'https:' ? tls : net).connect(
      { port: porta(to), host, ...(net.isIP(host) ? {} : { servername: host }) },
      () => {
        const lines = Object.entries(cabecalhos(req, to)).map(([k, v]) => `${k}: ${v}`);
        up.write(`GET ${req.url} HTTP/1.1\r\n${lines.join('\r\n')}\r\n\r\n`);
        up.write(head);
        up.pipe(sock).pipe(up);
      },
    );
    const end = () => (up.destroy(), sock.destroy());
    up.on('error', end).on('close', end);
    sock.on('close', end);
  });
  return server;
}

/**
 * O endereço salvo na tela de configurações. O ambiente é o de quando a tela subiu, então só
 * vale se o servidor não responder: assim, trocar de casa não exige fechar nada.
 */
export async function salvoNoServidor(api) {
  try {
    const r = await fetch(`${api}/v1/assistant/settings`, { signal: AbortSignal.timeout(3000) });
    const { opcoes } = await r.json();
    return endereco(opcoes.find((o) => o.chave === 'HOME_ASSISTANT_URL')?.valor);
  } catch {
    return endereco(process.env.HOME_ASSISTANT_URL);
  }
}

/**
 * Plugin do Vite: a ponte nasce e morre com o servidor da tela. A tela pergunta em /ha-ponte
 * e recebe {porta} (ou null, sem Home Assistant configurado, e não mostra os botões).
 */
export const haPontePlugin = (api, port = Number(process.env.HA_PONTE_PORT) || 5180) => ({
  name: 'ha-ponte',
  configureServer(vite) {
    let visto = { ate: 0, alvo: null };
    const target = async () => {
      if (Date.now() > visto.ate) visto = { ate: Date.now() + 10000, alvo: await salvoNoServidor(api) };
      return visto.alvo;
    };
    const hud = () => {
      const p = vite.httpServer?.address()?.port ?? 5173;
      return [`http://localhost:${p}`, `http://127.0.0.1:${p}`];
    };
    let ponte; // promessa da porta: só abre quando há um Home Assistant configurado
    const abrir = () =>
      (ponte ??= new Promise((pronto) => {
        const s = haPonte({ target, hud, port });
        s.once('error', (e) => {
          console.warn('[ha-ponte]', e.code);
          ponte = undefined;
          pronto(null);
        });
        s.listen(port, '127.0.0.1', () => pronto(port));
        vite.httpServer?.on('close', () => s.close());
      }));
    vite.middlewares.use('/ha-ponte', async (_req, res) => {
      visto.ate = 0; // a tela acabou de abrir: relê o endereço
      const porta = (await target()) ? await abrir() : null;
      res.setHeader('Content-Type', 'application/json');
      res.setHeader('Cache-Control', 'no-store');
      res.end(JSON.stringify({ porta }));
    });
  },
});
