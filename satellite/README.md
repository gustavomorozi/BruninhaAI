# Satélite (GLaSSIST) — EXPERIMENTAL

> **Experimental.** Não foi testado em instalação limpa nem, neste formato, com microfone e
> Home Assistant reais. O aplicativo principal funciona sem ele.

Assistente de voz de mesa ligado direto ao Home Assistant, derivado do
[GLaSSIST](https://github.com/SmolinskiP/GLaSSIST) (MIT), com o orbe do OpenUltron.
É opcional e roda separado do aplicativo principal.

```powershell
.\install.ps1 -WithSatellite            # na raiz do repositório
.\satellite\.venv\Scripts\python.exe .\satellite\main.py
```

Nome, endereço e token vêm do mesmo `cloud-keys.env`. Um `satellite\.env` é opcional e
vale mais que ele; a tela de configurações do satélite grava nesse `.env`, com o token,
por isso ele está no `.gitignore`.

| Opção do `.env` | Padrão | O que faz |
| --- | --- | --- |
| `HA_UI_STYLE` | `orbe` | `anel` volta ao visual original do GLaSSIST |
| `HA_HOTKEY` | `ctrl+shift+h` | chama por teclado |
| `HA_WAKE_WORD_ENABLED` | `false` | liga a palavra de ativação |
| `HA_WAKE_WORD_MODELS` | `alexa` | modelos openWakeWord |
| `HA_SOUND_FEEDBACK` | `true` | sons de aviso; exige arquivos em `satellite\sound` |
| `HA_UPDATE_CHECK` | `false` | consulta versões do GLaSSIST original |

**A palavra de ativação do satélite não muda com o nome.** Ela depende de um modelo
treinado: use um pronto (`alexa`, `hey_jarvis`...) ou treine o seu e ponha o arquivo em
`satellite\models`. Modelos e sons não acompanham este repositório.

## Segurança

**Trava de portões, portas e cadeados.** Depende do modo de conexão (`CONNECTION_MODE`):

| Modo | Como funciona | Trava |
| --- | --- | --- |
| `websocket` (padrão) | o satélite entra no HA com o token | o HA só transcreve; o satélite confere o texto e, se for sobre portão, porta ou cadeado, **não o envia** ao agente e mostra a recusa na janela |
| `esphome` | o HA entra no satélite e recebe o áudio direto | **não dá para garantir**: o texto só chega aqui quando o HA já está executando. O satélite tenta cancelar, mas pode ser tarde |

A trava é um filtro de palavras e pode falhar se a transcrição errar. Nos dois modos, a
proteção que vale é **não expor portões, portas, garagens e fechaduras ao Assist**: no HA,
Configurações, Assistentes de voz, Expor.

**Portas.** Por padrão, todas escutam só neste PC (`127.0.0.1`). Para o HA em outra máquina
mandar avisos (8766) ou usar o modo `esphome` (6053), é preciso abrir de propósito, com esta
linha no `cloud-keys.env`:

```
SATELLITE_BIND_ADDRESS=0.0.0.0
```

Risco: as portas não têm senha nem criptografia. Qualquer aparelho da rede poderia fazer a
assistente falar e abrir o microfone para uma resposta e, no modo `esphome`, conectar-se no
lugar do HA e receber o áudio. Prefira o endereço do PC em vez de `0.0.0.0` e, no Firewall do
Windows, libere as portas só para o endereço do Home Assistant. Nunca as abra na internet.

## Ponte microWakeWord (`wakeword_bridge/`)

Alternativa: ouve com o microWakeWord e avisa o satélite pelo WebSocket local. Precisa do
pacote `pymicro-wakeword` no mesmo ambiente. As opções são variáveis de ambiente:

- `MWW_DIR`: pasta do registro. `MWW_CLIPES=1` grava 4 s de áudio por disparo; padrão desligado.
- `MWW_CONFERE=log` ou `bloqueia`: confere a palavra com o reconhecimento de voz do HA
  (`MWW_CONFERE_STT`, ex.: `stt.home_assistant_cloud`). O trecho vai ao provedor escolhido.
- `MWW_CONFERE_PALAVRAS`: grafias aceitas, separadas por vírgula.

Testes: `python test_lock_guard.py`, `python test_shared_config.py`,
`python test_animation_origin.py` e `python wakeword_bridge\teste_confere.py`.
