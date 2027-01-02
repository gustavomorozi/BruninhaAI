# O que mudou em relação aos originais

Exigência da licença Apache-2.0, seção 4(b): os arquivos citados aqui foram modificados.

- **OpenUltron**: base no commit `86bf7b6`. O primeiro commit deste repositório,
  "Import OpenUltron", é a importação; `git diff <esse commit> -- <arquivo>` mostra cada mudança.
- **GLaSSIST**: base na versão 3.11.0, em `satellite/`.

## Retirado do OpenUltron

Fluxos do GitHub e arquivos de financiamento do projeto original, imagens e endereços de
doação, vídeos de demonstração, o executável do Ollama para macOS, a configuração do
site de documentação e o preparo do servidor de estatísticas.

## Alterado no OpenUltron

- **Central de configurações**: `src/ultron/server/ajustes.py` e `frontend/src/components/ajustes/`
  (novos); `SettingsPage.tsx` e `UltronPage.tsx` passam a usá-la. O Modo Piloto (`pilot_mode.py`) e o
  Modo Visão só ligam depois de liberados nela.
- **Nome configurável**: `src/ultron/server/brand.py` e `frontend/src/lib/marca.ts` (novos);
  títulos, textos, persona e palavra de ativação usam `ASSISTANT_PRODUCT_NAME`,
  `ASSISTANT_NAME` e `ASSISTANT_WAKE_ALIASES`.
- **Home Assistant**: `src/ultron/server/home_assistant_brain.py` (novo) manda conversa e
  comandos da casa à API de conversa do HA.
- **Trava de portões, portas e cadeados**: em `ultron_brain.py`, `desktop_control.py` e nas
  ferramentas que clicam e digitam.
- **Português do Brasil**: comandos instantâneos, confirmações, clima, falas e rótulos em
  `src/ultron/server/` (`ultron_brain.py`, `assistant_tools.py`, `app_tracker.py`,
  `browser_control.py`, `bugbounty.py`, `desktop_control.py`, `pc_control.py`,
  `pilot_mode.py`, `self_dev.py`, `sentinel_mode.py`), em `src/ultron/ultron_desktop.py`,
  `src/ultron/ultron_voice.py` e nas telas de `frontend/src/`.
- **Tela**: boas-vindas e modo leve; veja `docs/DESIGN.md`. O orbe é o original.
- **Instalação**: `install.ps1` e `uninstall.ps1` (novos); `deploy/windows/install.ps1`
  aceita `OPENJARVIS_SOURCE_DIR` para usar a pasta atual em vez de clonar.
- **Documentação**: README novo; `docs/ARQUITETURA.md` novo; avisos em `docs/index.md` e
  `deploy/windows/README.md`.

- **Servidor e eco**: `src/ultron/cli/daemon_cmd.py` não confunde mais outro programa com o
  servidor no Windows; em `assistant_tools.py`, uma ordem parecida com a última resposta não é eco.
- **Correções trazidas depois da importação** (até 01/01/2027): do
  [OpenUltron](https://github.com/codeWithNitish01/OpenUltron) e do
  [OpenJarvis](https://github.com/open-jarvis/OpenJarvis), ambos Apache-2.0. Cada uma é um commit,
  com o autor e o link do original: `git log --grep "^Adaptado do Open"`.

## Alterado no GLaSSIST

- `shared_config.py` (novo), `utils.py`, `client.py`: usam o `cloud-keys.env`; http ou https
  conforme `HOME_ASSISTANT_URL`.
- `main.py`, `animation_server.py`, `dummy_animation_server.py`, `frontend/index.html`:
  orbe, legenda da fala, histórico curto e three.js local; o orbe é o padrão.
- `satellite_protocol.py`, `wake_word_detector.py`, `call_capture.py`, `speaker_verify.py`,
  `detection_clips.py`: botão de pausa, verificação de voz e captura opcional de áudio.
- `flet_settings.py`, `main.py`: consulta de versões desligada por padrão.
- `locales/pt_BR.json`: tradução para português.
- `lock_guard.py` (novo), `client.py`, `conversation_manager.py`, `satellite_protocol.py`: trava
  de portões, portas e cadeados; no modo WebSocket a transcrição e a execução são separadas.
- `prompt_server.py`, `satellite_protocol.py`: escutam só em `127.0.0.1` por padrão.
- `animation_server.py`, `main.py`: o WebSocket local só aceita a janela do satélite e
  programas sem `Origin`, como a ponte; páginas abertas no navegador são recusadas.
- `client.py`: a conversa não continua depois de uma resposta que cite portão, porta ou cadeado.
- `wakeword_bridge/` (novo): ponte microWakeWord.

## Aplicativo Android

- Saiu daqui (pasta `android/`, com o histórico) para o repositório próprio
  [BruninhaAI-Android](https://github.com/gustavomorozi/BruninhaAI-Android). Este fica só com o programa do PC.
