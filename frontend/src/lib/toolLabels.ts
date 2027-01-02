// Nomes das ferramentas em português. O servidor manda o rótulo nos eventos (campo `label`);
// o histórico de ações só traz o nome, então a lista abaixo (espelho de TOOL_LABELS_PT) cobre o resto.
const LABELS: Record<string, string> = {
  home_assistant: 'Comando da casa',
  open_website: 'Abrir site',
  web_search: 'Pesquisar na web',
  open_app: 'Abrir app',
  close_app: 'Fechar app',
  system_status: 'Status do sistema',
  clean_temp_files: 'Limpar temporários',
  startup_apps: 'Apps de inicialização',
  set_startup_app: 'Ajustar app de inicialização',
  desktop_elements: 'Ver a tela',
  desktop_click: 'Clicar',
  desktop_type: 'Digitar',
  desktop_key: 'Pressionar tecla',
  media_control: 'Controle de mídia',
  memory: 'Memória',
  remember: 'Lembrar',
  forget: 'Esquecer',
  recall: 'Consultar memória',
  set_reminder: 'Criar lembrete',
  list_reminders: 'Listar lembretes',
  cancel_reminder: 'Cancelar lembrete',
  calendar_events: 'Ver agenda',
  add_calendar_event: 'Adicionar à agenda',
  morning_brief: 'Resumo do dia',
  read_screen: 'Ler a tela',
  set_brightness: 'Ajustar brilho',
  find_files: 'Buscar arquivos',
  move_file: 'Mover arquivo',
  read_clipboard: 'Ler área de transferência',
  lock_pc: 'Bloquear o PC',
  power: 'Energia',
  check_email: 'Verificar e-mail',
  draft_email: 'Rascunhar e-mail',
  get_weather: 'Ver o tempo',
  app_usage: 'Uso de apps',
  look: 'Olhar a imagem',
  browser_open: 'Abrir no navegador',
  browser_read: 'Ler a página',
  browser_click: 'Clicar na página',
  browser_type: 'Digitar na página',
  browser_key: 'Tecla no navegador',
  browser_devtools: 'Ferramentas do navegador',
};

/** Guarda o rótulo que veio do servidor, para o histórico mostrar o mesmo. */
export function learnToolLabel(name: string, label?: string): void {
  if (label) LABELS[name] = label;
}

/** Rótulo em português; o nome formatado é só a reserva. */
export function toolLabel(name: string, label?: string): string {
  if (label) return label;
  if (Object.prototype.hasOwnProperty.call(LABELS, name)) return LABELS[name];
  const s = name.replace(/_/g, ' ');
  return s.charAt(0).toUpperCase() + s.slice(1);
}

/** Tudo o que ela sabe fazer, para quem quiser listar. */
export const rotulos = (): string[] => [...new Set(Object.values(LABELS))];
