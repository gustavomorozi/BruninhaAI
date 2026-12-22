import { useState, useMemo, useEffect } from 'react';
import { useNavigate } from 'react-router';
import {
  Sparkles,
  Terminal,
  Globe,
  Monitor,
  ChevronDown,
  ChevronRight,
  Copy,
  Check,
  Cpu,
  CheckCircle2,
  MessageSquare,
  ArrowRight,
} from 'lucide-react';
import { isTauri, checkHealth } from '../lib/api';
import { useMarca } from '../lib/marca';

type DeployContext = 'hosted' | 'desktop' | 'selfhosted';

function detectContext(): DeployContext {
  if (isTauri()) return 'desktop';
  const host = window.location.hostname;
  if (host === 'localhost' || host === '127.0.0.1' || host === '0.0.0.0') {
    return 'selfhosted';
  }
  return 'hosted';
}

function CodeBlock({ code }: { code: string }) {
  const [copied, setCopied] = useState(false);

  const handleCopy = () => {
    navigator.clipboard.writeText(code);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  return (
    <div
      className="relative group rounded-lg px-4 py-3 text-sm font-mono overflow-x-auto"
      style={{ background: 'var(--color-bg-tertiary)', color: 'var(--color-text)' }}
    >
      <pre className="whitespace-pre-wrap break-all">{code}</pre>
      <button
        onClick={handleCopy}
        className="absolute top-2 right-2 p-1.5 rounded-md opacity-0 group-hover:opacity-100 transition-opacity cursor-pointer"
        style={{ background: 'var(--color-bg-secondary)', color: 'var(--color-text-tertiary)' }}
        title="Copiar"
      >
        {copied ? <Check size={14} /> : <Copy size={14} />}
      </button>
    </div>
  );
}

function Section({
  icon: Icon,
  title,
  children,
  defaultOpen = false,
}: {
  icon: typeof Terminal;
  title: string;
  children: React.ReactNode;
  defaultOpen?: boolean;
}) {
  const [open, setOpen] = useState(defaultOpen);
  const Chevron = open ? ChevronDown : ChevronRight;

  return (
    <div
      className="rounded-xl overflow-hidden"
      style={{ border: '1px solid var(--color-border)' }}
    >
      <button
        onClick={() => setOpen(!open)}
        className="flex items-center gap-3 w-full px-5 py-4 text-left cursor-pointer transition-colors"
        style={{ background: open ? 'var(--color-bg-secondary)' : 'var(--color-surface)' }}
        onMouseEnter={(e) => {
          if (!open) e.currentTarget.style.background = 'var(--color-bg-secondary)';
        }}
        onMouseLeave={(e) => {
          if (!open) e.currentTarget.style.background = 'var(--color-surface)';
        }}
      >
        <div
          className="w-8 h-8 rounded-lg flex items-center justify-center shrink-0"
          style={{ background: 'var(--color-accent-subtle)', color: 'var(--color-accent)' }}
        >
          <Icon size={16} />
        </div>
        <span className="text-sm font-medium flex-1" style={{ color: 'var(--color-text)' }}>
          {title}
        </span>
        <Chevron size={16} style={{ color: 'var(--color-text-tertiary)' }} />
      </button>
      {open && (
        <div className="px-5 pb-5 pt-3 flex flex-col gap-3" style={{ background: 'var(--color-surface)' }}>
          {children}
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------
// Hosted view: visitor on a deployed website
// ---------------------------------------------------------------------------
function HostedView() {
  const { product_name: PRODUTO } = useMarca();
  const navigate = useNavigate();
  const [healthy, setHealthy] = useState<boolean | null>(null);

  useEffect(() => {
    checkHealth().then(setHealthy);
  }, []);

  return (
    <div className="text-center mb-14">
      <div
        className="w-16 h-16 rounded-2xl flex items-center justify-center mx-auto mb-5"
        style={{ background: 'var(--color-accent-subtle)', color: 'var(--color-accent)' }}
      >
        <Sparkles size={32} />
      </div>
      <h1 className="text-3xl font-bold mb-2" style={{ color: 'var(--color-text)' }}>
        {PRODUTO}
      </h1>
      <p
        className="text-sm mb-6 leading-relaxed max-w-md mx-auto"
        style={{ color: 'var(--color-text-secondary)' }}
      >
        IA privada que roda no seu hardware. Chat, ferramentas, agentes e
        análise de consumo de energia &mdash; sem precisar de nuvem.
      </p>

      {healthy === true && (
        <div className="flex flex-col items-center gap-4">
          <div className="flex items-center gap-2 text-sm" style={{ color: 'var(--color-accent)' }}>
            <CheckCircle2 size={16} />
            <span>O servidor está em execução</span>
          </div>
          <button
            onClick={() => navigate('/')}
            className="inline-flex items-center gap-2.5 px-6 py-3 rounded-xl text-sm font-medium transition-opacity cursor-pointer"
            style={{ background: 'var(--color-accent)', color: 'var(--color-on-accent)' }}
            onMouseEnter={(e) => (e.currentTarget.style.opacity = '0.9')}
            onMouseLeave={(e) => (e.currentTarget.style.opacity = '1')}
          >
            <MessageSquare size={18} />
            Começar a conversar
            <ArrowRight size={16} />
          </button>
        </div>
      )}

      {healthy === false && (
        <div
          className="mt-4 inline-flex items-center gap-2 px-4 py-2 rounded-lg text-sm"
          style={{ background: 'color-mix(in srgb, var(--color-error) 10%, transparent)', color: 'var(--color-error)' }}
        >
          O servidor não está respondendo. O backend pode estar iniciando.
        </div>
      )}

      {healthy === null && (
        <div className="text-sm" style={{ color: 'var(--color-text-tertiary)' }}>
          Verificando o servidor...
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------
// Desktop view: running in the Tauri app
// ---------------------------------------------------------------------------
function DesktopView() {
  const { product_name: PRODUTO } = useMarca();
  const navigate = useNavigate();

  return (
    <>
      <div className="text-center mb-14">
        <div
          className="w-16 h-16 rounded-2xl flex items-center justify-center mx-auto mb-5"
          style={{ background: 'var(--color-accent-subtle)', color: 'var(--color-accent)' }}
        >
          <Sparkles size={32} />
        </div>
        <h1 className="text-3xl font-bold mb-2" style={{ color: 'var(--color-text)' }}>
          {PRODUTO} Desktop
        </h1>
        <p
          className="text-sm mb-4 leading-relaxed max-w-md mx-auto"
          style={{ color: 'var(--color-text-secondary)' }}
        >
          Sua IA local está pronta. Tudo roda no seu dispositivo &mdash; nenhum
          dado sai da sua máquina.
        </p>
        <span
          className="inline-block text-[11px] font-mono px-2.5 py-1 rounded-full"
          style={{ background: 'var(--color-bg-tertiary)', color: 'var(--color-text-tertiary)' }}
        >
          v2.8
        </span>
      </div>

      <div
        className="rounded-xl p-6 mb-8 text-center"
        style={{ background: 'var(--color-surface)', border: '1px solid var(--color-border)' }}
      >
        <div className="flex items-center justify-center gap-2 mb-2" style={{ color: 'var(--color-accent)' }}>
          <CheckCircle2 size={18} />
          <span className="text-sm font-medium">Todos os sistemas em execução</span>
        </div>
        <p className="text-xs mb-5" style={{ color: 'var(--color-text-tertiary)' }}>
          O motor de inferência Ollama, o servidor de API e o modelo de IA estão ativos.
        </p>
        <button
          onClick={() => navigate('/')}
          className="inline-flex items-center gap-2.5 px-6 py-3 rounded-xl text-sm font-medium transition-opacity cursor-pointer"
          style={{ background: 'var(--color-accent)', color: 'var(--color-on-accent)' }}
          onMouseEnter={(e) => (e.currentTarget.style.opacity = '0.9')}
          onMouseLeave={(e) => (e.currentTarget.style.opacity = '1')}
        >
          <MessageSquare size={18} />
          Começar a conversar
          <ArrowRight size={16} />
        </button>
      </div>

      <div className="flex flex-col gap-3 mb-8">
        <Section icon={Cpu} title="Atalhos de teclado" defaultOpen>
          <div className="grid grid-cols-2 gap-2 text-xs" style={{ color: 'var(--color-text-secondary)' }}>
            <div><kbd className="font-mono px-1.5 py-0.5 rounded" style={{ background: 'var(--color-bg-tertiary)' }}>Cmd+K</kbd> Seletor de modelo</div>
            <div><kbd className="font-mono px-1.5 py-0.5 rounded" style={{ background: 'var(--color-bg-tertiary)' }}>Cmd+I</kbd> Painel do sistema</div>
            <div><kbd className="font-mono px-1.5 py-0.5 rounded" style={{ background: 'var(--color-bg-tertiary)' }}>Cmd+N</kbd> Novo chat</div>
          </div>
        </Section>
      </div>
    </>
  );
}

// ---------------------------------------------------------------------------
// Self-hosted view: running on localhost (manual setup)
// ---------------------------------------------------------------------------
function SelfHostedView() {
  const { product_name: PRODUTO } = useMarca();

  return (
    <>
      {/* Hero */}
      <div className="text-center mb-14">
        <div
          className="w-16 h-16 rounded-2xl flex items-center justify-center mx-auto mb-5"
          style={{ background: 'var(--color-accent-subtle)', color: 'var(--color-accent)' }}
        >
          <Sparkles size={32} />
        </div>
        <h1 className="text-3xl font-bold mb-2" style={{ color: 'var(--color-text)' }}>
          {PRODUTO}
        </h1>
        <p
          className="text-sm mb-4 leading-relaxed max-w-md mx-auto"
          style={{ color: 'var(--color-text-secondary)' }}
        >
          IA privada que roda no seu hardware. Chat, ferramentas, agentes e
          análise de consumo de energia &mdash; sem precisar de nuvem.
        </p>
        <span
          className="inline-block text-[11px] font-mono px-2.5 py-1 rounded-full"
          style={{ background: 'var(--color-bg-tertiary)', color: 'var(--color-text-tertiary)' }}
        >
          v2.8
        </span>
      </div>

      {/* CLI + Browser sections */}
      <div className="flex flex-col gap-3 mb-10">
        <Section icon={Terminal} title="Linha de comando (macOS / Linux)" defaultOpen>
          <p className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
            Na pasta do projeto (requer Python 3.10+):
          </p>
          <CodeBlock code={"uv sync"} />
          <p className="text-xs mt-1" style={{ color: 'var(--color-text-secondary)' }}>
            Depois, comece:
          </p>
          <CodeBlock code={"ultron init\nultron doctor\nultron chat"} />
        </Section>

        <Section icon={Globe} title="App no navegador (auto-hospedado)">
          <p className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
            Inicie o servidor de API para ter a interface completa no navegador:
          </p>
          <CodeBlock code={"uv sync --extra desktop\nultron serve --port 8000"} />
          <p className="text-xs" style={{ color: 'var(--color-text-tertiary)' }}>
            O chat, o painel, a análise de energia e a comparação de custos rodam
            localmente na sua máquina.
          </p>
        </Section>

        <Section icon={Globe} title="Docker (implantação em nuvem / VPS)">
          <p className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
            Implante com Docker Compose para uma instância hospedada sem configuração:
          </p>
          <CodeBlock code={"docker compose -f deploy/docker/docker-compose.yml up -d"} />
          <p className="text-xs" style={{ color: 'var(--color-text-tertiary)' }}>
            Isso inicia o servidor de API e o Ollama. A interface web já vem incluída e
            é servida automaticamente na porta 8000.
          </p>
        </Section>
      </div>

      {/* System Requirements */}
      <div
        className="rounded-xl px-6 py-5"
        style={{ background: 'var(--color-bg-secondary)', border: '1px solid var(--color-border)' }}
      >
        <div className="flex items-center gap-2 mb-3">
          <Cpu size={14} style={{ color: 'var(--color-text-tertiary)' }} />
          <h3 className="text-xs font-semibold uppercase tracking-wide" style={{ color: 'var(--color-text-tertiary)' }}>
            Requisitos do sistema
          </h3>
        </div>
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs" style={{ color: 'var(--color-text-secondary)' }}>
          <div>
            <div className="font-medium mb-0.5" style={{ color: 'var(--color-text)' }}>App para desktop</div>
            Sem pré-requisitos &mdash; tudo já vem incluído
          </div>
          <div>
            <div className="font-medium mb-0.5" style={{ color: 'var(--color-text)' }}>CLI / auto-hospedado</div>
            Python 3.10+ e um motor de inferência (Ollama recomendado)
          </div>
          <div>
            <div className="font-medium mb-0.5" style={{ color: 'var(--color-text)' }}>Memória</div>
            Recomendado: 8 GB+ de RAM
          </div>
        </div>
      </div>
    </>
  );
}

// ---------------------------------------------------------------------------
// Main page — delegates to the context-appropriate view
// ---------------------------------------------------------------------------

export function GetStartedPage() {
  const context = useMemo(detectContext, []);

  return (
    <div className="flex-1 overflow-y-auto">
      <div className="max-w-2xl mx-auto px-6 py-16">
        {context === 'hosted' && <HostedView />}
        {context === 'desktop' && <DesktopView />}
        {context === 'selfhosted' && <SelfHostedView />}
      </div>
    </div>
  );
}
