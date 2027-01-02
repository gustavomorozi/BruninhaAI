# BruninhaAI

![BruninhaAI: a tela principal](assets/tela.png)

*Tela real, com uma conversa e números de exemplo.*

**Uma assistente de voz com nome, personalidade e rosto, que cuida da sua casa e conversa com você.**
Você escolhe como ela se chama. Diga o nome, fale como falaria com uma pessoa e ela faz.

> *"Bruninha, meu dia foi cansativo. Liga o ar em 20 e o projetor."*
>
> Ela liga os dois, conta o que fez e pergunta como foi o seu dia.

- 🗣️ **Chame pelo nome que você quiser.** Ela separa quando você fala *com* ela e quando fala *dela*.
- 🏠 **A sua casa junto.** Usa o [Home Assistant](https://www.home-assistant.io) que você já tem, com o
  assistente que você escolheu lá. Um botão alterna entre ela e a tela da casa, e ela continua ali no canto.
- 💬 **Pedido e conversa na mesma frase.** Ela separa as tarefas, faz cada uma e segue o papo.
- 🔁 **Não para quando um modelo estoura.** Passa sozinha para os assistentes reservas que você definir. Se um modelo
  responde que não reconhece o pedido, ela também tenta o próximo.
- 🧭 **Você vê por onde passou.** O painel **Caminho** mostra ao vivo cada pedido: voz, texto, Home
  Assistant, modelo, computador e fala, com o tempo que a casa, os modelos e o computador levaram. Veja
  [Painéis da tela](#painéis-da-tela).
- 🔇 **Botão "Parar de ouvir" de verdade.** Fecha o microfone, em vez de só fingir que não escuta.
- 🎨 **Do seu jeito.** Nome, cor, personalidade, voz, orbe e papel de parede mudam na tela de configurações.
- 🗣️ **Fala do jeito certo.** Uma lista de [pronúncia](docs/CONFIGURACAO.md#pronúncia) diz como cada palavra deve soar, sem mudar a escrita.
- 🔒 **Aberta e honesta.** Código livre, sem conta própria, e [o que sai do seu PC](#privacidade) está escrito aqui.

> ⚠️ **Versão beta, para Windows.** Funciona no computador de quem criou; ainda falta testar em muitos
> outros. Veja [o que não foi testado](#o-que-não-foi-testado) e conte nos [Issues](../../issues) como foi no seu.

> ☕ **Gostou?** É grátis. Se quiser, [pague um café](#pague-um-café) no fim da página.

![Configurações: tudo muda na tela, sem editar arquivo](assets/configuracoes.png)

*Configurações com uma casa e um nome de exemplo.*

> **English summary.** BruninhaAI is a Windows voice assistant (Brazilian Portuguese by
> default) that merges [OpenUltron](https://github.com/codeWithNitish01/OpenUltron)
> (Apache-2.0: animated orb, always-on listening, PC control) with
> [GLaSSIST](https://github.com/SmolinskiP/GLaSSIST) (MIT: Home Assistant satellite).
> You pick her name, colour and personality. Questions and home commands go to your Home
> Assistant conversation agent, with fallback agents. Gates, doors and locks go through a word
> filter that refuses them; it is only an extra layer, so do not expose them to Assist. By
> default the browser sends microphone audio to Google or Microsoft for recognition; a local
> Whisper option is available. Run `install.ps1`.

## O que veio de cada projeto

| OpenUltron | GLaSSIST | Novo aqui |
| --- | --- | --- |
| Tela com o orbe, escuta contínua, voz | Satélite de voz do Home Assistant (experimental) | Nome escolhido na instalação |
| Controle do PC, lembretes, e-mail | Modos WebSocket e ESPHome | Conversa e casa pelo Home Assistant |
| Vários provedores de IA ou Ollama | Janela transparente na área de trabalho | Português do Brasil e trava de portões |

Como as peças se encaixam: [docs/ARQUITETURA.md](docs/ARQUITETURA.md).

No celular há um aplicativo Android independente, em teste, com repositório próprio: **[BruninhaAI-Android](https://github.com/gustavomorozi/BruninhaAI-Android)**.

## A ponte com o Home Assistant

Os dois lados são configuráveis, e um acompanha o outro:

- **No Home Assistant** você escolhe o modelo que cuida da casa e quais aparelhos ele alcança.
- **Na assistente** você escolhe se segue esse modelo ou fixa outro, os reservas, o modelo da conversa,
  a voz, o nome e a personalidade.

Trocou o modelo no Home Assistant? Ela passa a usar o novo sozinha. O passo a passo dos dois lados, com
exemplos e solução de problemas: **[docs/HOME_ASSISTANT.md](docs/HOME_ASSISTANT.md)**.

## Scripts temporários

Diga "criar script temporário" e monte com ela, na tela ou por voz, uma lista de ações com um nome só. A IA sugere, você
corrige e nada é guardado sem o seu sim. O script fica com a assistente até você tocar em **Enviar pro HA**, e dá para
desfazer. Comandos e travas: **[docs/SCRIPTS_TEMPORARIOS.md](docs/SCRIPTS_TEMPORARIOS.md)**.

## Requisitos

- Windows 10 (1809) ou 11, microfone e alto-falante; Google Chrome ou Microsoft Edge.
- [Node.js](https://nodejs.org) 22.22 ou mais novo, com o npm que vem nele ou mais novo.
- [Visual Studio Build Tools](https://visualstudio.microsoft.com/downloads/) com
  "Desenvolvimento para desktop com C++" (vários GB): uma parte em Rust é compilada no seu PC.
- Python 3.11 a 3.13, git e uv: o instalador coloca os que faltarem.
- Home Assistant acessível pela rede e um token de longa duração.
- Para as tarefas do computador, um modelo de IA: a chave de um provedor (alguns têm plano
  grátis) ou um modelo local pelo Ollama.

## Instalação

1. No Home Assistant, abra o seu perfil, aba **Segurança**, e crie um **token de acesso de
   longa duração**. Prefira um usuário sem administrador, só para a assistente.
2. Do jeito mais curto, abra o PowerShell e cole a linha abaixo. Ela baixa o projeto para
   `%LOCALAPPDATA%\BruninhaAI`, instala o que faltar e faz as perguntas ([veja o que ela faz](instalar-web.ps1)):

   ```powershell
   irm https://raw.githubusercontent.com/gustavomorozi/BruninhaAI/main/instalar-web.ps1 | iex
   ```

   Ou baixe este repositório para uma pasta definitiva e dê dois cliques em **`Instalar.cmd`**.
   Os passos 3 e 4 são para quem prefere o PowerShell nessa pasta.
3. Veja o que seria feito, sem mudar nada:
   `powershell -ExecutionPolicy Bypass -File .\install.ps1 -DryRun`
4. Instale e responda às perguntas:
   `powershell -ExecutionPolicy Bypass -File .\install.ps1`
5. Abra a assistente pelo menu Iniciar, permita o microfone e diga
   **"Bruninha, que horas são?"**
   Quer falar sem repetir o nome? **"Bruninha, me escuta"**: ela responde "Pode falar" e ouve por 15 segundos.

Para instalar também um modelo local, acrescente `-WithLocalModel`; para o satélite,
`-WithSatellite` (**experimental**, não testado em instalação limpa; veja
[satellite/README.md](satellite/README.md)).

Sem perguntas, com o token na variável de ambiente `HOME_ASSISTANT_TOKEN` (só nesta janela, com `$env:`;
não a deixe salva no Windows):

```powershell
.\install.ps1 -NonInteractive -AssistantName "Jarvis" -HomeAssistantUrl http://homeassistant.local:8123 -StartWithWindows sim
```

O instalador pergunta o nome dela, o Home Assistant, o modelo de IA e a chave dele, a pasta ou o link das suas
[skills](docs/SCRIPTS_TEMPORARIOS.md#skills-que-ela-consulta) e se ela liga com o Windows. Tudo muda depois na tela.

### Passar para outro PC

No PC antigo, `.\Instalar.cmd -ExportTo meus-ajustes.json` grava nome, endereço da casa, modelo, scripts e link das skills.
No novo, `.\Instalar.cmd -ImportFrom meus-ajustes.json` usa isso como resposta. Chaves e tokens **não** vão no arquivo:
são digitados de novo. Ele tem o endereço da sua casa e os seus scripts, então não o publique.

`uninstall.ps1` remove só o que o instalador criou. Ele aceita `-DryRun`.

## Painéis da tela

- **Caminho**: as etapas do último pedido, quem passou adiante, quem falhou e quem resolveu. Guarda só
  nomes, tempos e resultado, nunca o que foi dito.
- **Agora**: as últimas ações no computador e também os comandos da casa, com o pedido e a resposta.
- **Sistema**: os modelos em uso pelo nome real, quando ele é conhecido. O Chrome e o Edge não
  divulgam qual modelo usam para reconhecer a voz, e a tela diz isso.

## Como mudar o nome

Pela tela: **Configurações**, **Assistente**. Também dá para rodar o `install.ps1` de novo ou editar
`%USERPROFILE%\.openjarvis\cloud-keys.env` e abrir a assistente outra vez:

```
ASSISTANT_NAME=Zé Maria
ASSISTANT_WAKE_ALIASES=zemaria,seu zé
```

O nome do programa acompanha: com `Luna`, vira **LunaAI**. Para usar outro, defina
`ASSISTANT_PRODUCT_NAME`; se ela já estiver no arquivo com outro nome, apague-a para voltar a acompanhar.

O nome tem de 2 a 24 letras, números e espaços. Se ela não acordar, veja na legenda o que o
reconhecimento escreveu e ponha essa grafia em `ASSISTANT_WAKE_ALIASES`. Nomes de três
sílabas ou mais, pouco usados em conversa, erram menos. As outras opções estão em
[.env.example](.env.example).

## Pastas e outras telas

Duas opções do `cloud-keys.env`, lidas quando a assistente abre pelo atalho (feche-a pelo ícone
e abra de novo depois de mudar):

- `OPENJARVIS_WORKSPACE`: **obrigatória para indexar pastas** em Fontes de dados. Liste as pastas
  permitidas, separadas por `;`. Vazia, a indexação é recusada. Libere só o necessário: trechos
  dos arquivos indexados podem ir ao provedor de IA nas respostas.
- `OPENJARVIS_CORS_ORIGINS`: só para usar outra tela ou uma extensão do navegador. Ponha os
  endereços exatos, separados por vírgula, **incluindo o da tela da assistente**
  (`http://localhost:5173`), porque o valor substitui a lista padrão. `*` não é aceito. Para a
  conversa por voz, repita a lista em `ULTRON_ALLOWED_ORIGINS`.

Ao rodar `ultron serve` à mão, defina-as como variáveis de ambiente: o arquivo só é carregado
pelo atalho.

## Privacidade

- **No modo padrão, o reconhecimento de voz é o do navegador: enquanto o microfone está
  ligado, o áudio vai o tempo todo ao Google (Chrome) ou à Microsoft (Edge)**, inclusive o
  que for dito sem chamar a assistente.
- Para reconhecer no próprio PC: Configurações, **Reconhecimento de voz**, **Servidor de voz
  (Whisper)**. É de 2 a 4 segundos mais lento.
- As perguntas vão ao seu Home Assistant e, dele, ao agente que você configurou. Se ele
  falhar, e nas tarefas do computador, vão ao provedor de IA escolhido.
- A voz padrão usa o pacote `edge-tts`: o texto da resposta vai ao serviço de voz do Edge, da
  Microsoft. É um uso **não oficial**, sem contrato nem garantia, e pode parar de funcionar.
  No menu do ícone há a opção de voz privada, sem internet.
- Chaves e token ficam em texto simples no arquivo do seu usuário, fora desta pasta.
- As estatísticas de uso do projeto original estão desligadas.

## Segurança

Modelos de terceiros, como os que o OmniRoute reúne, são tratados como não confiáveis: por padrão não recebem
tela, arquivos, e-mail nem agenda, só usam as ferramentas oferecidas, e uma ação que você não pediu espera o seu
"sim". As camadas, e o que elas **não** resolvem: [a ponte com a casa](docs/HOME_ASSISTANT.md#o-que-protege-a-sua-casa)
e [segurança dos modelos](docs/SEGURANCA_MODELOS.md).

- **Não exponha portões, portas, garagens e fechaduras ao Assist**: no Home Assistant,
  Configurações, Assistentes de voz, Expor. Essa é a proteção real.
- Há também um filtro de palavras que recusa esses pedidos e vem ligado. Você pode liberar nos
  ajustes, [sabendo o risco](docs/HOME_ASSISTANT.md#liberar-portões-trancas-e-fechaduras). É uma proteção extra: uma transcrição errada ou um apelido do aparelho pode passar por ele.
- O satélite, que é **experimental**, aplica o mesmo filtro no modo padrão. No modo ESPHome o
  áudio vai direto ao Home Assistant e **não dá para garantir o filtro**: não exponha
  fechaduras, portas e portões ao Assist.
- A assistente clica, digita e abre programas. Ações de risco pedem confirmação, mas
  qualquer voz no ambiente pode chamá-la; há reconhecimento da voz do dono nas configurações.
- O servidor e as portas do satélite (8765, 8766 e 6053) só atendem em `127.0.0.1`, o próprio PC,
  por padrão. Abrir o satélite para a rede exige
  `SATELLITE_BIND_ADDRESS`; leia antes o risco em [satellite/README.md](satellite/README.md).

## O que não foi testado

- A instalação completa num Windows limpo: foram testados a simulação, as validações e o
  ciclo instalar/desinstalar com a etapa do Python substituída por uma falsa.
- O satélite e a ponte neste formato, com microfone e Home Assistant reais.
- Nomes diferentes de Bruninha com voz real; só há testes automáticos com texto.
- `render.yaml`, `deploy/docker`, `deploy/systemd`, `deploy/launchd` e o que é de Linux e
  macOS: herdado do OpenUltron, não testado aqui.

## Pague um café

**Ela te ajudou?** O projeto é de graça. Se quiser agradecer, aponte a câmera do app do banco para o
QR code e mande um Pix de qualquer valor:

<img src="assets/pix-qrcode.png" alt="QR code do Pix para pagar um café" width="240">

**Chave Pix (aleatória):** `88f688c6-5d31-4bbb-b969-b8dcc42aa73a`

**Pix copia e cola:**

```
00020126580014BR.GOV.BCB.PIX013688f688c6-5d31-4bbb-b969-b8dcc42aa73a5204000053039865802BR5915CAFE BRUNINHAAI6006BRASIL62070503***630428EC
```

No app do banco: **Pix > Ler QR code** ou **Pix copia e cola**, escolha o valor e confirme. Obrigado! ☕

Sem dinheiro também ajuda: deixe uma ⭐ no projeto ou conte um problema nos [Issues](../../issues).

## Créditos e licença

- [OpenUltron](https://github.com/codeWithNitish01/OpenUltron), de Nitish, derivado do
  [OpenJarvis](https://github.com/open-jarvis/OpenJarvis) (Stanford). Apache-2.0. O orbe e
  as imagens são dele.
- [GLaSSIST](https://github.com/SmolinskiP/GLaSSIST), de SmolinskiP. MIT.
- [linux-voice-assistant](https://github.com/OHF-Voice/linux-voice-assistant), da Open Home
  Foundation: base do modo ESPHome do satélite. Apache-2.0.
- [three.js](https://threejs.org). MIT.
- [Lucide](https://lucide.dev). ISC.

Sem relação com a Marvel; Ultron é citado só como origem do projeto OpenUltron.
Este projeto não é afiliado a eles nem ao Home Assistant. Licença
[Apache-2.0](LICENSE); veja [NOTICE](NOTICE), [licenses/](licenses/) e
[CHANGES.md](CHANGES.md).
