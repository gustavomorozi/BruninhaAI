# Arquitetura do BruninhaAI

O BruninhaAI junta dois projetos: o painel, a voz e o controle do PC vêm do
[OpenUltron](https://github.com/codeWithNitish01/OpenUltron); o satélite de voz do
Home Assistant vem do [GLaSSIST](https://github.com/SmolinskiP/GLaSSIST).
As perguntas e os comandos da casa vão para o **Home Assistant** (HA).

```
 microfone ──► tela (navegador, 5173) ──► servidor (127.0.0.1:8000) ──► Home Assistant
                    ▲                          │  └─► modelo próprio (nuvem ou Ollama)
                    └── orbe, legenda, voz ◄───┘  └─► ferramentas do PC
 microfone ──► satélite (opcional) ──► Home Assistant (Assist / ESPHome)
                    ▲ ws 8765
       ponte da palavra de ativação (opcional)
```

## Peças

| Peça | Pasta | O que faz |
| --- | --- | --- |
| Aplicativo | `src/ultron/ultron_desktop.py` | ícone perto do relógio, liga o servidor e a tela, ouve pelo modelo local |
| Servidor | `src/ultron/server/` | FastAPI: conversa, regras de bloqueio, Home Assistant, ferramentas do PC |
| Tela | `frontend/` | React + Vite: orbe, palavra de ativação, legenda, configurações |
| Satélite | `satellite/` | GLaSSIST: janela com o orbe, ligado direto ao HA; processo separado |
| Ponte | `satellite/wakeword_bridge/` | microWakeWord que acorda o satélite pelo WebSocket |
| Instalador | `install.ps1`, `uninstall.ps1` | pergunta o nome, grava as chaves e chama `deploy/windows/install.ps1` |

## Portas

| Porta | Quem usa | Observação |
| --- | --- | --- |
| 8000 | servidor | só `127.0.0.1`; ocupada, tenta até 8009 (`ULTRON_API_PORT` fixa) |
| 5173 | tela | `http://localhost:5173/ultron`; tenta até 5182 (`ULTRON_HUD_PORT` fixa) |
| 8765 | animação do satélite | WebSocket local (`ANIMATION_PORT`) |
| 8766 | avisos do satélite | `HA_PROMPT_SERVER_PORT`; só `127.0.0.1`, salvo `SATELLITE_BIND_ADDRESS` |
| 6053 | satélite no modo ESPHome | só `127.0.0.1`, salvo `SATELLITE_BIND_ADDRESS`; o HA conecta no PC; só com `CONNECTION_MODE=esphome` |
| 11434 | Ollama | só se o modelo local for instalado |
| 20128 | OmniRoute | opcional, reúne provedores de nuvem |

## Contrato de configuração

Tudo fica em **um arquivo fora do repositório**: `cloud-keys.env`, em
`%USERPROFILE%\.openjarvis` (ou na pasta de `OPENJARVIS_HOME`). Uma linha por variável,
`NOME=valor`, sem aspas. O aplicativo lê o arquivo ao iniciar.

| Variável | Padrão | Uso |
| --- | --- | --- |
| `ASSISTANT_PRODUCT_NAME` | `BruninhaAI` | título da janela, textos |
| `ASSISTANT_NAME` | `Bruninha` | nome chamado por voz e apresentação |
| `ASSISTANT_WAKE_ALIASES` | vazio | outras grafias aceitas, separadas por vírgula |
| `HOME_ASSISTANT_URL` | vazio | ex.: `http://homeassistant.local:8123` |
| `HOME_ASSISTANT_TOKEN` | vazio | token de longa duração; nunca vai para log nem para a tela |
| `HOME_ASSISTANT_AGENT` | `auto` | agente de conversa do HA (`auto`: o escolhido no Assist) |
| `HOME_ASSISTANT_LANGUAGE` | `pt-BR` | idioma das frases mandadas ao HA: `pt-BR` ou `en` |
| `DEFAULT_CITY` | vazio | cidade usada em "como está o tempo?" |
| `SATELLITE_BIND_ADDRESS` | `127.0.0.1` | endereço em que o satélite escuta; veja o risco em `satellite/README.md` |

Nomes: de 2 a 24 caracteres; só letras (com acento), dígitos e espaços.

A tela recebe o nome do servidor, sem nenhum segredo:

```
GET /v1/assistant/brand
{"product_name": "BruninhaAI", "name": "Bruninha", "wake_aliases": ["..."]}
```

Enquanto a resposta não chega, `frontend/src/lib/marca.ts` usa o padrão. A expressão da
palavra de ativação é gerada do nome, sempre com escape. "Ultron" só acorda o aplicativo se estiver em
`ASSISTANT_WAKE_ALIASES`.

## Caminho de um pedido

1. A tela ouve o tempo todo e só reage a uma frase com o nome da assistente.
2. Antes de tudo, um filtro de palavras recusa pedidos sobre portões, portas e cadeados. Vem
   ligado e só a pessoa o libera, nos ajustes (`ASSISTANT_LOCKS`, em `portao.py`). É só uma
   proteção extra: a real é não expô-los ao Assist.
3. Comandos do PC ficam nas ferramentas locais.
4. O resto vai ao HA: primeiro as frases fixas (`conversation.home_assistant`), depois o
   agente de `HOME_ASSISTANT_AGENT`.
5. Se o HA falhar ou não estiver configurado, responde o modelo próprio.

O satélite (experimental) fala direto com o HA. No modo WebSocket, padrão, ele pede só a
transcrição, aplica a mesma trava (`satellite/lock_guard.py`) e só então manda o texto ao
agente. No modo ESPHome o áudio vai direto ao HA e a trava não é garantida: não exponha
portões, portas e fechaduras ao Assist.

## Arquivos do original

O restante de `docs/` é a documentação em inglês do OpenUltron, mantida como referência.
Endereços de instalação e download citados nela são do projeto original. `render.yaml`,
`deploy/docker`, `deploy/systemd`, `deploy/launchd` e os scripts de Linux e macOS: herdado do
OpenUltron, não testado aqui.
