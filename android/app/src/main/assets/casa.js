// Entra em toda página do endereço da casa, antes dos scripts dela (ui/TelaCasa.kt).
(() => {
  const AVISO = 'Portões, portas e trancas não são acionados por este aplicativo.';

  // -- entrar sem digitar senha: a mesma ponte que o aplicativo oficial oferece ao Home Assistant
  const ponte = window === window.top && window.bruninha;
  if (ponte) {
    ponte.onmessage = (e) => {
      const r = JSON.parse(e.data);
      window.externalAuthSetToken?.(r.ok, r.dados);
    };
    window.externalApp = {
      getExternalAuth: (pedido) => ponte.postMessage(pedido),
      revokeExternalAuth: () => ponte.postMessage('{"sair":true}'),
      externalBus: (texto) => {
        const m = JSON.parse(texto);
        if (m.id === undefined) return;
        const ok = m.type === 'config/get';
        setTimeout(() => window.externalBus?.({
          id: m.id, type: 'result', success: ok, result: ok ? {} : null,
          error: ok ? undefined : { code: 'not_supported', message: 'Não disponível neste aplicativo.' },
        }));
      },
    };
  }

  // -- portões e trancas
  const TRANCA = /porta(o|oes|s)?\b|portinh|potao|garage|cadead|padlock|deadbolt|latch|fechadur|tranc|tranqu|destrav|porteira|cancela\b|\b(gates?|doors?|(un)?lock(s|ed)?|puertas?|portons?)\b/;
  const LEVES = new Set(['light', 'media_player', 'climate', 'fan', 'vacuum', 'humidifier', 'water_heater', 'tts', 'camera']);
  const liso = (t) => String(t).normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replace(/[_./-]/g, ' ');
  const casa = () => {
    try { return window.top.document.querySelector('home-assistant')?.hass; } catch { return undefined; }
  };
  const textos = (v) => (typeof v === 'string' ? [v] : v && typeof v === 'object' ? Object.values(v).flatMap(textos) : []);
  const lista = (v) => [v ?? []].flat();

  const entidadeTranca = (id) => {
    const tipo = id.split('.')[0];
    if (tipo === 'lock') return true;
    if (LEVES.has(tipo)) return false;
    const a = casa()?.states?.[id]?.attributes ?? {};
    return ['garage', 'gate', 'door'].includes(a.device_class) || TRANCA.test(liso(`${id} ${a.friendly_name ?? ''}`));
  };

  const servico = (dominio, nome, dados, alvo) => {
    if (dominio === 'lock') return true;
    if (LEVES.has(dominio)) return false;
    if (TRANCA.test(liso(`${dominio} ${nome}`))) return true;
    const onde = { ...dados, ...alvo };
    // Grupo que não dá para abrir em entidades: na dúvida, barra.
    if (lista(onde.floor_id).length || lista(onde.label_id).length) return true;
    const h = casa();
    const aparelhos = lista(onde.device_id);
    const areas = lista(onde.area_id);
    if (aparelhos.length || areas.length) {
      if (!h?.entities) return true;
      const dentro = Object.entries(h.entities).filter(([, e]) =>
        aparelhos.includes(e.device_id) || areas.includes(e.area_id ?? h.devices?.[e.device_id]?.area_id));
      if (dentro.some(([id]) => (dominio === 'homeassistant' || id.startsWith(`${dominio}.`)) && entidadeTranca(id))) return true;
    }
    return textos([dados, alvo]).flatMap((t) => t.split(/[\s,]+/)).some((t) => /^[a-z_]+\.[a-z0-9_]+$/.test(t) && entidadeTranca(t));
  };

  const passos = (v) => {
    if (!v || typeof v !== 'object') return false;
    const s = v.action ?? v.service;
    if (typeof s === 'string' && s.includes('.')) {
      const [d, n] = s.split('.');
      if (servico(d, n, { ...v.data, entity_id: v.entity_id }, v.target)) return true;
    }
    return Object.values(v).some(passos);
  };

  const barra = (m) => {
    switch (m?.type) {
      case 'call_service': return servico(m.domain, m.service, m.service_data, m.target);
      case 'execute_script': return passos(m.sequence) || textos(m.sequence).some((t) => /^\w+\.\w+$/.test(t) && entidadeTranca(t));
      case 'fire_event':
      case 'conversation/process':
      case 'assist_pipeline/run': return TRANCA.test(liso(textos(m).join(' ')));
      default: return false;
    }
  };

  const mandar = WebSocket.prototype.send;
  WebSocket.prototype.send = function (dados) {
    if (typeof dados !== 'string') return mandar.call(this, dados);
    let m;
    try { m = JSON.parse(dados); } catch { return mandar.call(this, dados); }
    const barradas = lista(m).filter(barra);
    if (!barradas.length) return mandar.call(this, dados);
    for (const b of barradas) {
      const data = JSON.stringify({ id: b.id, type: 'result', success: false, error: { code: 'bloqueado', message: AVISO } });
      setTimeout(() => this.dispatchEvent(new MessageEvent('message', { data })));
    }
    const resto = lista(m).filter((x) => !barradas.includes(x));
    if (resto.length) mandar.call(this, JSON.stringify(resto));
  };

  const barraPedido = (url, corpo) => {
    const p = new URL(url, location.href).pathname.match(/^\/api\/(services|events|intent|conversation|webhook)\/(.*)$/);
    if (!p) return false;
    let dados = {};
    try { dados = JSON.parse(corpo || '{}'); } catch { /* fica o texto do endereço */ }
    const [d, n] = p[2].split('/');
    return p[1] === 'services' ? servico(d, n, dados) : TRANCA.test(liso(`${p[2]} ${textos(dados).join(' ')}`));
  };
  const buscar = window.fetch;
  window.fetch = async function (pedido, opcoes) {
    const r = new Request(pedido, opcoes);
    if (r.method === 'POST' && barraPedido(r.url, await r.clone().text())) {
      return new Response(JSON.stringify({ message: AVISO }), { status: 403, headers: { 'Content-Type': 'application/json' } });
    }
    return buscar.call(this, pedido, opcoes);
  };
})();
