import { getMarca } from '../lib/marca';
export interface SetupStep {
  label: string;
  url?: string;
  urlLabel?: string;
}

export interface ConnectorMeta {
  connector_id: string;
  display_name: string;
  auth_type: 'oauth' | 'local' | 'bridge' | 'filesystem' | 'token';
  category: 'communication' | 'documents' | 'pim' | 'other';
  icon: string;
  color: string;
  description: string;
  unitLabel?: string;  // "emails", "messages", "meeting notes", "pages", "notes", etc.
  steps?: SetupStep[];
  troubleshooting?: string[];
  inputFields?: Array<{
    name: string;
    placeholder: string;
    type?: 'text' | 'password' | 'number' | 'select';
    required?: boolean;
    defaultValue?: string;
    options?: Array<{ value: string; label: string }>;
  }>;
}

export interface OAuthSetupInfo {
  provider: string;
  setup_url: string;
  setup_hint: string;
  has_credentials: boolean;
}

export interface ConnectorInfo {
  connector_id: string;
  display_name: string;
  auth_type: "oauth" | "local" | "bridge" | "filesystem" | "token";
  connected: boolean;
  auth_url?: string;
  mcp_tools?: string[];
  chunks?: number;
  oauth_setup?: OAuthSetupInfo | null;
}

export interface SyncStatus {
  state: "idle" | "syncing" | "stopping" | "paused" | "error";
  items_synced: number;
  items_total: number;
  /** Items processed in the current (or most recent) run only. `null`
   *  when no sync has been triggered through this server session yet. */
  new_items_synced?: number | null;
  /** ISO 8601 timestamp of the oldest indexed item, used to label how far
   *  back the corpus reaches ("past 3 months", "past 5 years"). `null`
   *  before anything is indexed. */
  oldest_item_date?: string | null;
  last_sync: string | null;
  error: string | null;
}

export interface ConnectRequest {
  path?: string;
  token?: string;
  code?: string;
  email?: string;
  password?: string;
  /** Non-secret connector configuration such as a weather location or RSS feeds. */
  config?: Record<string, unknown>;
  host?: string;
  port?: number;
  security?: 'tls' | 'starttls';
}

/** Response from POST /v1/connectors/{id}/connect.
 *  For OAuth connectors, pasting a Client ID / Secret pair only registers the
 *  app credentials; the backend returns `status: "oauth_required"` plus an
 *  `oauth_start` path the UI must open to run the browser consent flow that
 *  actually mints an access token (see issue #512). */
export interface ConnectResponse {
  connector_id: string;
  connected: boolean;
  status: "connected" | "pending" | "oauth_required" | "disconnected";
  oauth_start?: string;
  sync_status?: string | null;
}

export type WizardStep = "pick" | "connect" | "ingest" | "ready";

// Backward-compatible alias
export type SourceCard = ConnectorMeta;

export type ConnectorCategory = ConnectorMeta['category'];

export const SOURCE_CATALOG: ConnectorMeta[] = [
  // ── Upload / Paste ─────────────────────────────────────────────────
  {
    connector_id: 'upload',
    display_name: 'Enviar / Colar',
    auth_type: 'filesystem',
    category: 'other',
    icon: 'FileUp',
    color: 'text-blue-400',
    description: 'Cole texto ou envie documentos',
    unitLabel: 'documentos',
    steps: [
      { label: 'Cole texto ou envie arquivos (.txt, .md, .pdf, .docx, .csv) para adicioná-los à sua base de conhecimento.' },
    ],
    inputFields: [],
  },
  // ── Communication ──────────────────────────────────────────────────
  {
    // Unified Gmail card. Defaults to the IMAP (app-password) flow because
    // it needs no Google Cloud setup; the OAuth path is offered as an
    // "Advanced" disclosure rendered in DataSourcesPage.
    connector_id: 'gmail_imap',
    display_name: 'Gmail',
    auth_type: 'oauth',
    category: 'communication',
    icon: 'Mail',
    color: 'text-red-400',
    description: 'Mensagens e conversas de e-mail',
    unitLabel: 'e-mails',
    steps: [
      {
        get label() { return `Confirme que a verificação em duas etapas está ativada e gere uma Senha de app de 16 caracteres (E-mail / Outro / "${getMarca().product_name}"). Cole-a abaixo \u2014 os espaços não atrapalham, e use a senha de app, não a senha normal do Gmail.`; },
        url: 'https://myaccount.google.com/apppasswords',
        urlLabel: 'Como obter uma senha de app \u2192',
      },
    ],
    troubleshooting: [
      "Não encontra Senhas de app? Ative primeiro a verificação em duas etapas.",
      "Usa Google Workspace? O administrador pode precisar liberar Senhas de app para a sua organização.",
    ],
    inputFields: [
      { name: 'email', placeholder: 'voce@gmail.com', type: 'text' },
      { name: 'password', placeholder: 'Senha de app (xxxx xxxx xxxx xxxx)', type: 'password' },
    ],
  },
  {
    connector_id: 'imap',
    display_name: 'E-mail (IMAP)',
    auth_type: 'oauth',
    category: 'communication',
    icon: 'Mail',
    color: 'text-amber-400',
    description: 'Qualquer caixa de e-mail IMAP',
    unitLabel: 'e-mails',
    steps: [
      {
        label: 'Gere uma senha de app no seu provedor de e-mail (o IMAP precisa estar ativado) e informe seu endereço de e-mail e a senha de app. Provedores conhecidos são detectados automaticamente; para outros, use as configurações opcionais do servidor.',
      },
    ],
    troubleshooting: [
      'A maioria dos provedores exige uma senha de app em vez da senha normal.',
      'Use TLS para TLS implícito (geralmente porta 993) ou STARTTLS (geralmente porta 143).',
      'Por segurança, endereços de servidor privados, de loopback, link-local e outros não públicos são recusados.',
    ],
    inputFields: [
      { name: 'email', placeholder: 'voce@exemplo.com', type: 'text' },
      { name: 'password', placeholder: 'Senha de app', type: 'password' },
      {
        name: 'host',
        placeholder: 'Servidor IMAP (opcional; detectado automaticamente)',
        type: 'text',
        required: false,
      },
      {
        name: 'port',
        placeholder: 'Porta (opcional; 993 ou 143)',
        type: 'number',
        required: false,
      },
      {
        name: 'security',
        placeholder: 'Segurança da conexão',
        type: 'select',
        defaultValue: 'tls',
        options: [
          { value: 'tls', label: 'TLS (geralmente porta 993)' },
          { value: 'starttls', label: 'STARTTLS (geralmente porta 143)' },
        ],
      },
    ],
  },
  {
    connector_id: 'slack',
    display_name: 'Slack',
    auth_type: 'oauth',
    category: 'communication',
    icon: 'Hash',
    color: 'text-purple-400',
    description: 'Lê mensagens de todos os canais, canais privados, mensagens diretas e grupos a que você tem acesso',
    unitLabel: 'mensagens',
    steps: [
      {
        get label() { return `Acesse api.slack.com/apps e clique em "Create New App" → escolha "From scratch". Dê o nome "${getMarca().product_name}" e escolha o seu workspace`; },
        url: 'https://api.slack.com/apps',
        urlLabel: 'Abrir apps do Slack',
      },
      {
        label: 'Na barra lateral esquerda, clique em "OAuth & Permissions". Role até "User Token Scopes" (NÃO "Bot Token Scopes"). Clique em "Add an OAuth Scope" e adicione CADA um destes escopos, um por um:',
      },
      {
        label: 'channels:history • channels:read • groups:history • groups:read • im:history • im:read • mpim:history • mpim:read • users:read',
      },
      {
        label: 'Na barra lateral esquerda, clique em "Install App" → "Install to Workspace" → "Allow". Depois de instalar, copie o "User OAuth Token" que aparece (começa com xoxp-, NÃO xoxb-)',
      },
      {
        label: 'Cole o token de usuário abaixo. A sincronização indexa todos os canais, canais privados, mensagens diretas e grupos a que você tem acesso — não precisa convidar nada para os canais',
      },
      {
        get label() { return `(Opcional) Defina o ícone do app: na barra lateral esquerda clique em "Basic Information" → role até "Display Information" → envie o logotipo do ${getMarca().product_name}`; },
        url: '/pwa-512x512.png',
        urlLabel: 'Baixar ícone',
      },
    ],
    inputFields: [
      { name: 'token', placeholder: 'xoxp-...', type: 'password' },
    ],
  },
  {
    connector_id: 'notion',
    display_name: 'Notion',
    auth_type: 'oauth',
    category: 'documents',
    icon: 'FileText',
    color: 'text-gray-300',
    description: 'Páginas e bancos de dados',
    unitLabel: 'páginas',
    steps: [
      {
        get label() { return `Acesse notion.so/profile/integrations → clique em "+ New integration". Dê o nome "${getMarca().product_name}", escolha o seu workspace e clique em Submit`; },
        url: 'https://www.notion.so/profile/integrations',
        urlLabel: 'Abrir integrações do Notion',
      },
      {
        label: 'Copie o "Internal Integration Secret" (começa com ntn_) e cole abaixo',
      },
      {
        get label() { return `Para compartilhar TODAS as suas páginas de uma vez: abra qualquer página de nível superior → clique em "..." (canto superior direito) → "Connections" → "Add connections" → busque "${getMarca().product_name}" → clique nele. Isso compartilha a página e todas as subpáginas. Repita para cada página de nível superior, ou compartilhe o workspace inteiro fazendo isso em cada página raiz`; },
      },
      {
        label: 'Dica: se você tem uma única página de nível superior que contém tudo, compartilhar só essa página compartilha todas as subpáginas automaticamente',
      },
    ],
    inputFields: [
      { name: 'token', placeholder: 'ntn_...', type: 'password' },
    ],
  },
  {
    connector_id: 'granola',
    display_name: 'Granola',
    auth_type: 'oauth',
    category: 'documents',
    icon: 'Mic',
    color: 'text-amber-400',
    description: 'Anotações de reuniões com IA',
    unitLabel: 'anotações de reuniões',
    steps: [
      { label: 'Abra o app Granola no computador. Clique no ícone de engrenagem (Configurações) no canto inferior esquerdo e depois em "API"' },
      { label: 'Clique em "Generate API Key" (ou copie a chave que você já tem). Cole a chave abaixo' },
    ],
    inputFields: [
      { name: 'token', placeholder: 'grn_...', type: 'password' },
    ],
  },
  {
    connector_id: 'imessage',
    display_name: 'iMessage',
    auth_type: 'local',
    category: 'communication',
    icon: 'MessageSquare',
    color: 'text-green-400',
    description: 'Histórico do Mensagens do macOS',
    unitLabel: 'mensagens',
    steps: [
      {
        label: 'Abra o menu Apple () → Ajustes do Sistema → Privacidade e Segurança (na barra lateral esquerda) → role para baixo e clique em "Acesso Total ao Disco"',
      },
      {
        get label() { return 'Clique no botão "+" no fim da lista. Vá em Aplicativos → Utilitários → selecione "Terminal.app" (ou iTerm2/Warp, se usar). Se estiver usando o app de computador, adicione também o "' + getMarca().product_name + '.app" de Aplicativos'; },
      },
      {
        get label() { return `Ligue o interruptor ao lado de cada app adicionado. Feche e reabra o terminal (ou reinicie o ${getMarca().product_name}). Os dados do iMessage serão detectados automaticamente — não precisa de credenciais`; },
      },
    ],
  },
  // ── Documents ──────────────────────────────────────────────────────
  {
    connector_id: 'obsidian',
    display_name: 'Obsidian',
    auth_type: 'filesystem',
    category: 'documents',
    icon: 'FolderOpen',
    color: 'text-purple-300',
    description: 'Cofre Markdown',
    unitLabel: 'notas',
    steps: [
      {
        label: 'Descubra o caminho do cofre: abra o Obsidian → clique no nome do cofre no canto inferior esquerdo → "Manage Vaults" → veja o caminho mostrado sob o nome do cofre. No macOS costuma ser ~/Documents/MyVault or ~/Library/Mobile Documents/iCloud~md~obsidian/Documents/MyVault',
      },
      {
        label: 'Ou abra o Finder → vá até a pasta do cofre (ela contém uma pasta oculta .obsidian). Clique com o botão direito na pasta → "Copiar como Caminho" para obter o caminho completo',
      },
      {
        get label() { return `Cole o caminho completo abaixo. O ${getMarca().product_name} indexará todos os arquivos .md do cofre`; },
      },
    ],
    inputFields: [
      { name: 'path', placeholder: '/Users/voce/Documents/MeuCofre', type: 'text' },
    ],
  },
  {
    connector_id: 'gdrive',
    display_name: 'Google Drive',
    auth_type: 'oauth',
    category: 'documents',
    icon: 'FolderOpen',
    color: 'text-blue-400',
    description: 'Docs, Planilhas e arquivos',
    unitLabel: 'arquivos',
    steps: [
      {
        get label() { return `Acesse o Google Cloud Console → crie um projeto novo (ou escolha um existente). Pode ter qualquer nome (ex.: "${getMarca().product_name}")`; },
        url: 'https://console.cloud.google.com/projectcreate',
        urlLabel: 'Criar projeto',
      },
      {
        label: 'Ative a API do Google Drive: clique no link abaixo, confira se o seu projeto está selecionado no topo e clique em "Enable"',
        url: 'https://console.cloud.google.com/apis/library/drive.googleapis.com',
        urlLabel: 'Ativar a API do Drive',
      },
      {
        get label() { return `Crie as credenciais OAuth: vá em Credentials (link abaixo) → clique em "+ Create Credentials" → escolha "OAuth client ID" → Application type: "Web application". Em "Authorized redirect URIs" adicione o callback deste servidor (ex.: http://localhost:1313/v1/connectors/gdrive/oauth/callback — use o host/porta em que o seu servidor ${getMarca().product_name} está rodando) → clique em "Create".`; },
        url: 'https://console.cloud.google.com/apis/credentials',
        urlLabel: 'Abrir credenciais',
      },
      {
        label: 'Uma janela mostrará o Client ID e o Client Secret. Copie os dois, cole abaixo e clique em Conectar — abre uma janela de login do Google para concluir a autorização. (Se perder a janela, clique no ícone de download ao lado do seu cliente OAuth para ver os dados de novo.)',
      },
    ],
    inputFields: [
      { name: 'email', placeholder: 'Client ID (ex.: 123456-abc.apps.googleusercontent.com)', type: 'text' },
      { name: 'password', placeholder: 'Client Secret', type: 'password' },
    ],
  },
  // ── PIM (Calendar, Contacts) ───────────────────────────────────────
  {
    connector_id: 'gcalendar',
    display_name: 'Google Calendar',
    auth_type: 'oauth',
    category: 'pim',
    icon: 'Calendar',
    color: 'text-blue-400',
    description: 'Eventos e reuniões',
    unitLabel: 'eventos',
    steps: [
      {
        label: 'Acesse o Google Cloud Console → use o mesmo projeto do Google Drive (ou crie um novo)',
        url: 'https://console.cloud.google.com/projectcreate',
        urlLabel: 'Abrir console',
      },
      {
        label: 'Ative a API do Google Agenda: clique no link abaixo, selecione o seu projeto e clique em "Enable"',
        url: 'https://console.cloud.google.com/apis/library/calendar-json.googleapis.com',
        urlLabel: 'Ativar a API do Agenda',
      },
      {
        label: 'Vá em Credentials → "+ Create Credentials" → "OAuth client ID" → Application type: "Desktop app" → "Create". Copie o Client ID e o Client Secret',
        url: 'https://console.cloud.google.com/apis/credentials',
        urlLabel: 'Abrir credenciais',
      },
      {
        label: 'Cole o Client ID e o Client Secret abaixo (você pode reaproveitar o mesmo cliente OAuth do Google Drive se ativou as duas APIs no mesmo projeto)',
      },
    ],
    inputFields: [
      { name: 'email', placeholder: 'Client ID', type: 'text' },
      { name: 'password', placeholder: 'Client Secret', type: 'password' },
    ],
  },
  {
    connector_id: 'gcontacts',
    display_name: 'Google Contacts',
    auth_type: 'oauth',
    category: 'pim',
    icon: 'Users',
    color: 'text-blue-400',
    description: 'Pessoas e dados de contato',
    unitLabel: 'contatos',
    steps: [
      {
        label: 'Acesse o Google Cloud Console → use o mesmo projeto do Google Drive (ou crie um novo)',
        url: 'https://console.cloud.google.com/projectcreate',
        urlLabel: 'Abrir console',
      },
      {
        label: 'Ative a People API: clique no link abaixo, selecione o seu projeto e clique em "Enable"',
        url: 'https://console.cloud.google.com/apis/library/people.googleapis.com',
        urlLabel: 'Ativar a People API',
      },
      {
        label: 'Vá em Credentials → "+ Create Credentials" → "OAuth client ID" → Application type: "Desktop app" → "Create". Copie o Client ID e o Client Secret',
        url: 'https://console.cloud.google.com/apis/credentials',
        urlLabel: 'Abrir credenciais',
      },
      {
        label: 'Cole o Client ID e o Client Secret abaixo',
      },
    ],
    inputFields: [
      { name: 'email', placeholder: 'Client ID', type: 'text' },
      { name: 'password', placeholder: 'Client Secret', type: 'password' },
    ],
  },
  {
    connector_id: 'apple_notes',
    display_name: 'Apple Notes',
    auth_type: 'local',
    category: 'documents',
    icon: 'FileText',
    color: 'text-yellow-400',
    description: 'App Notas do macOS',
    unitLabel: 'notas',
    steps: [
      {
        label: 'Abra o menu Apple () → Ajustes do Sistema → Privacidade e Segurança (na barra lateral esquerda) → role para baixo e clique em "Acesso Total ao Disco"',
      },
      {
        get label() { return 'Clique no botão "+" no fim da lista. Vá em Aplicativos → Utilitários → selecione "Terminal.app" (ou iTerm2/Warp, se usar). Se estiver usando o app de computador, adicione também o "' + getMarca().product_name + '.app" de Aplicativos'; },
      },
      {
        get label() { return `Ligue o interruptor ao lado de cada app adicionado. Feche e reabra o terminal (ou reinicie o ${getMarca().product_name}). O Apple Notes será detectado automaticamente — não precisa de credenciais`; },
      },
    ],
  },
  {
    connector_id: 'apple_contacts',
    display_name: 'Apple Contacts',
    auth_type: 'local',
    category: 'pim',
    icon: 'Users',
    color: 'text-orange-400',
    description: 'App Contatos do macOS',
    unitLabel: 'contatos',
    steps: [
      {
        label: 'Abra o menu Apple () → Ajustes do Sistema → Privacidade e Segurança (na barra lateral esquerda) → role para baixo e clique em "Acesso Total ao Disco"',
      },
      {
        get label() { return 'Clique no botão "+" no fim da lista. Vá em Aplicativos → Utilitários → selecione "Terminal.app" (ou iTerm2/Warp, se usar). Se estiver usando o app de computador, adicione também o "' + getMarca().product_name + '.app" de Aplicativos'; },
      },
      {
        get label() { return `Ligue o interruptor ao lado de cada app adicionado. Feche e reabra o terminal (ou reinicie o ${getMarca().product_name}). O Apple Contacts será detectado automaticamente — não precisa de credenciais`; },
      },
    ],
  },
  {
    connector_id: 'outlook',
    display_name: 'Outlook',
    auth_type: 'oauth',
    category: 'communication',
    icon: 'Mail',
    color: 'text-blue-400',
    description: 'E-mail e agenda da Microsoft',
    unitLabel: 'e-mails',
    steps: [
      {
        get label() { return `Acesse o Azure Portal → App Registrations → clique em "+ New registration". Dê o nome "${getMarca().product_name}", selecione "Accounts in this organizational directory only" e clique em Register`; },
        url: 'https://portal.azure.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade',
        urlLabel: 'Abrir registros de apps do Azure',
      },
      {
        label: 'Na barra lateral esquerda, clique em "API Permissions" → "Add a permission" → "Microsoft Graph" → "Delegated permissions" → busque e marque "Mail.Read" → clique em "Add permissions"',
      },
      {
        label: 'Na barra lateral esquerda, clique em "Certificates & secrets" → "New client secret" → defina uma descrição e a validade → clique em "Add" → copie imediatamente o "Value" (você não poderá vê-lo de novo)',
      },
      {
        label: 'Vá em "Overview" na barra lateral esquerda e copie o "Application (client) ID". Cole abaixo o Client ID e o Client Secret',
      },
    ],
    inputFields: [
      { name: 'email', placeholder: 'Application (client) ID', type: 'text' },
      { name: 'password', placeholder: 'Valor do Client Secret', type: 'password' },
    ],
  },
  {
    connector_id: 'dropbox',
    display_name: 'Dropbox',
    auth_type: 'oauth',
    category: 'documents',
    icon: 'FolderOpen',
    color: 'text-blue-300',
    description: 'Armazenamento de arquivos na nuvem',
    unitLabel: 'arquivos',
    steps: [
      {
        get label() { return `Acesse o Dropbox App Console e clique em "Create app". Escolha "Scoped access" → "Full Dropbox" → dê um nome (ex.: "${getMarca().product_name}") → clique em "Create app"`; },
        url: 'https://www.dropbox.com/developers/apps/create',
        urlLabel: 'Abrir o console de apps do Dropbox',
      },
      {
        label: 'Clique na aba "Permissions" no topo. Marque "files.metadata.read" e "files.content.read" → clique em "Submit" no fim da página para salvar',
      },
      {
        label: 'Volte para a aba "Settings". Em "OAuth 2", ache "Generated access token" e clique em "Generate". Copie o token e cole abaixo',
      },
    ],
    inputFields: [
      { name: 'token', placeholder: 'Token de acesso (sl.u...)', type: 'password' },
    ],
  },
  {
    connector_id: 'whatsapp',
    display_name: 'WhatsApp',
    auth_type: 'oauth',
    category: 'communication',
    icon: 'MessageSquare',
    color: 'text-green-400',
    description: 'Mensagens do WhatsApp (Meta Cloud API)',
    unitLabel: 'mensagens',
    steps: [
      {
        label: 'Acesse o Meta for Developers → clique em "Create App" → escolha o tipo "Business" → preencha os dados do app e clique em "Create App"',
        url: 'https://developers.facebook.com/apps/',
        urlLabel: 'Abrir o portal de desenvolvedores da Meta',
      },
      {
        label: 'No painel do app, ache "WhatsApp" e clique em "Set up". Siga as instruções para adicionar um número de teste do WhatsApp. Vá em "API Setup" e copie o token de acesso temporário',
      },
      {
        label: 'Copie o "Phone Number ID" (mostrado na página API Setup) e o token de acesso. Cole os dois abaixo separados por dois-pontos — ex.: 123456789:EAABx...',
      },
    ],
    inputFields: [
      { name: 'token', placeholder: 'ID do número de telefone:Token de acesso', type: 'password' },
    ],
  },
];
