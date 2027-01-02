# Configuração

O jeito mais fácil é a tela **Configurações**, no menu da assistente. Na primeira vez, cinco passos
curtos cuidam do nome, da cor, do microfone e do Home Assistant; dá para só apertar Avançar.

Tudo fica em um arquivo fora do repositório, o `cloud-keys.env`, em `%USERPROFILE%\.openjarvis`
(ou na pasta de `OPENJARVIS_HOME`): uma linha por variável, `NOME=valor`, sem aspas. A tela troca só
as linhas do que você mudou. Quem prefere editar à mão parte do `.env.example` e, depois, fecha e abre
a assistente.

Passo a passo da ligação com a casa, dos dois lados: [A ponte com o Home Assistant](HOME_ASSISTANT.md).

## Bom saber

- **Chaves e senhas** entram pela tela e nunca são mostradas de volta: ela só diz se estão configuradas.
- **Reiniciar** na tabela quer dizer: feche e abra a assistente pelo ícone perto do relógio.
- **O que faz dados saírem do PC**, o Modo Piloto e o Modo Visão começam desligados e avisam antes de ligar.
- **Exportar** gera um arquivo sem chaves, senhas, pastas nem e-mail, mas com o endereço do Home Assistant.
- **Importar** mostra o que vai mudar e só aplica depois do seu sim. Nunca liga permissões, desliga “Só a minha voz”
  nem troca o endereço de uma casa que já tem chave; o que foi ignorado aparece na tela.
- **Endereço e chave andam juntos:** mudou o esquema, a máquina ou a porta, a chave antiga não é usada no novo.
- **Testar conexão** só lê a versão do Home Assistant e a lista de assistentes. Não aciona nada.
- O reconhecimento de voz, o tipo de voz, as mãos livres e o modo leve ficam no navegador, não no arquivo.

## Onde fica cada função

Nada é fixo de uma casa ou de um PC. "Sem casa" é o que acontece sem Home Assistant.

| Função | Onde se muda | Padrão | Sem casa |
| --- | --- | --- | --- |
| Endereço e chave do Home Assistant | Configurações > Casa; passo 4 dos primeiros passos | vazio | A assistente funciona como conversa e controle do PC |
| Botões IA e HA na tela de voz | Aparecem quando há endereço em Casa | - | Não aparecem |
| Ela pequena por cima do Home Assistant, canto e tamanho; tocar nela volta para a conversa e arrastar muda de lugar | Casa, os botões ao lado dela, ou arrastando; escolher o canto desfaz o arrasto | ligada, à direita, média | Não aparece |
| Escutar (interruptor dos dois microfones) | Voz e ouvido > Escutar, botão da tela ou ícone perto do relógio | ligado; a escolha sobrevive ao reinício | Igual |
| Toque curto quando ela entende que é com ela | Voz e ouvido > Som ao ouvir o nome | ligado | Igual |
| Pronúncia: como se escreve e como se fala | Voz e ouvido > Pronúncia, ou a engrenagem da tela de voz | dois exemplos; veja [Pronúncia](#pronúncia) | Igual |
| Palavra que faz ela parar de falar na hora, sem o nome; várias, separadas por vírgula | Voz e ouvido > Palavra para parar de falar | `stop` | Igual |
| Cancelar quando ela liga sem querer: esquece o que ouviu, larga o pedido e se cala. O que a casa já recebeu não volta atrás | Botão vermelho Cancelar, que só aparece com ela ativa | sempre | Igual |
| Interromper falando ou pelo nome | Voz e ouvido > Interromper falando | ligado | Igual |
| Responder a uma pergunta dela sem dizer o nome | Voz e ouvido > Responder às perguntas dela | 12 segundos | Igual |
| Continuar a conversa fora da tela | Voz e ouvido > Continuar a conversa | 8 segundos | Igual |
| Assistente da casa e reservas | Casa; reservas em Mais opções | o escolhido no Home Assistant, sem reservas | Não se aplica |
| Separar conversa e pedidos da casa na mesma fala | Automático | sempre | Tudo é conversa |
| Luzes ao conversar | Casa > Mais opções: nomes dos dois eventos; a automação se cria no Home Assistant | `assistant_listening` e `assistant_done` | Nenhum aviso é enviado |
| Orbe ao chamar, posição, tamanho e monitor | Aparência | ligado, centro, 100%, monitor principal | Igual |
| Área de trabalho com o mesmo fundo da IA | Aparência | desligado | Igual |
| Cor | Assistente; passo 2 | `#2f9bff` | Igual |
| Nome | Assistente; passo 1 | `Bruninha` | Igual |
| Personalidade | Assistente | calorosa | Igual |
| Quem entende a fala | Voz e ouvido | navegador | A opção Home Assistant fica apagada |

Trocar de casa: o endereço novo pede uma chave nova, porque a antiga nunca é mandada para outra máquina.
A tela, a voz e os comandos passam a usar o endereço novo na hora. O satélite, que é um programa à parte,
lê o endereço ao abrir.

## Chamar por um botão

Um botão de fora (controle remoto, tecla de atalho, outro programa deste PC) pode fazer o papel do nome:

```
curl -X POST http://127.0.0.1:8000/v1/ultron/chamar
```

Ela dá o toque de "entendi" e ouve o pedido por alguns segundos, sem precisar do nome. Se estiver falando, para e ouve.
Só funciona a partir deste PC e com a escuta ligada: o botão não religa um microfone desligado.

Se o controle tem microfone próprio, o programa dele chama com `?microfone=true` e depois entrega a fala. Enquanto
espera (até 20 segundos), ela não ouve pelo microfone da tela:

```
curl -X POST "http://127.0.0.1:8000/v1/ultron/chamar?microfone=true"
curl -X POST "http://127.0.0.1:8000/v1/ultron/chamar/som?rate=16000" --data-binary @fala.pcm
```

O som é PCM de 16 bits, mono, com até 25 segundos. Mandar vazio quer dizer que ninguém falou. A tela busca a fala uma
vez e ela não fica guardada. A conferência da sua voz, se ligada, vale também para ela.

A continuação também pode vir do controle. `/chamar/som` devolve um número em `resposta`; peça
`GET /v1/ultron/chamar/continua?visto=<número>` (espera até 20 segundos; repita se o número não mudou). Se vier
`segundos` maior que zero, ela perguntou algo: chame de novo com `?microfone=true` e mande a fala.

## Pronúncia

Quando a voz lê uma palavra errado, escreva como ela deve soar em **Voz e ouvido > Pronúncia**. Cada linha tem
**Como se escreve**, **Como se fala**, uma chave para ligar ou desligar e o botão **Ouvir**, que fala na hora o que está escrito.

- O nome dela também: se a voz lê “Edith” errado, preencha **Como se fala**, ao lado do nome, com “Editi”. É a mesma lista.
  Se ao chamar ela não entender o nome, use **Outros jeitos de chamar**.
- Só a voz muda, em qualquer motor. A tela, o histórico, o que você falou e os comandos da casa ficam com a escrita certa.
- Troca a palavra ou expressão inteira, sem diferenciar maiúscula nem acento. Por isso “IA” trocaria também o “ia” de “eu ia sair”.
- A expressão mais longa vale primeiro, e o resultado não é trocado de novo.
- Até 200 linhas, com 60 letras na escrita e 120 na fala. Linha incompleta não é salva.
- A lista fica em `pronuncia.json`, na pasta de dados, no formato `[{"escrita": "Mbps", "fala": "megabits por segundo", "ativa": true}]`,
  e vai junto em Exportar e Importar. Se o arquivo estragar, vale a lista inicial: ela nunca fica muda por isso.

## Opções

Tabela gerada do catálogo em `src/ultron/server/ajustes.py`. Para atualizar:
`python -m ultron.server.ajustes`. Um teste confere esta tabela e o `.env.example`.

### Casa

| Variável | Na tela | Para quê | Valores | Padrão | Observação |
| --- | --- | --- | --- | --- | --- |
| `HOME_ASSISTANT_URL` | Endereço do Home Assistant | O mesmo que você usa no navegador. | texto | vazio | - |
| `ASSISTANT_LOCKS` | Portões, trancas e fechaduras | Vem bloqueado. Liberado, só vale falando ou digitando neste PC, e quem aciona é o Home Assistant, nunca o modelo de IA. | vazio, `frase`, `tudo` | vazio | - |
| `HOME_ASSISTANT_TOKEN` | Chave do Home Assistant | No Home Assistant: seu perfil > Segurança > Tokens de acesso de longa duração. | segredo | vazio | - |
| `HOME_ASSISTANT_AGENT` | Assistente da casa | Quem responde quando a frase não é um comando simples. | texto | vazio | - |
| `HOME_ASSISTANT_FALLBACK_AGENTS` | Assistentes reservas | Tentados em ordem quando o principal falha, separados por vírgula. | texto | vazio | - |
| `HOME_ASSISTANT_EVENT_LISTENING` | Aviso ao começar a ouvir | Evento enviado ao Home Assistant, para acender luzes. Crie nele uma automação com este evento. | texto | `assistant_listening` | - |
| `HOME_ASSISTANT_EVENT_DONE` | Aviso ao terminar | Evento enviado no fim da conversa. | texto | `assistant_done` | - |
| `HOME_ASSISTANT_EVENT_CALLED` | Aviso de conversa começando | Evento enviado quando você chama, por qualquer microfone, para a casa pausar a música. | texto | `assistant_called` | - |
| `HOME_ASSISTANT_EVENT_FREE` | Aviso de conversa encerrada | Evento enviado depois da resposta falada, para a música voltar. | texto | `assistant_free` | - |

### Assistente

| Variável | Na tela | Para quê | Valores | Padrão | Observação |
| --- | --- | --- | --- | --- | --- |
| `ASSISTANT_NAME` | Nome | Como ela se apresenta e a palavra que a chama. | texto | `Bruninha` | - |
| `ASSISTANT_PRODUCT_NAME` | Nome do programa | Aparece nos títulos e no atalho. Acompanha o nome: Luna vira LunaAI. | texto | `BruninhaAI` | - |
| `ASSISTANT_WAKE_ALIASES` | Outros jeitos de chamar | Se ela não entende o nome, escreva como ele costuma ser ouvido, separado por vírgulas. | texto | vazio | - |
| `ASSISTANT_COLOR` | Cor | A cor do orbe, do ícone e dos destaques. | `#rrggbb` | `#2f9bff` | - |
| `ASSISTANT_PERSONALITY` | Personalidade | O jeito de conversar. | `calorosa`, `direta`, `divertida` | `calorosa` | - |
| `HOME_ASSISTANT_LANGUAGE` | Idioma | O idioma das conversas e dos pedidos para a casa. | `pt-BR`, `en` | `pt-BR` | reiniciar |
| `DEFAULT_CITY` | Sua cidade | Usada em “como está o tempo?”. Vazia, ela pergunta. | texto | vazio | - |

### Voz e ouvido

| Variável | Na tela | Para quê | Valores | Padrão | Observação |
| --- | --- | --- | --- | --- | --- |
| `ULTRON_VOICE` | Voz dela | As do Google soam mais naturais, demoram um pouco mais e precisam da Chave do Google Gemini. Se o limite de uso acabar, ela fala com a Francisca. | `pt-BR-FranciscaNeural`, `pt-BR-AntonioNeural`, `en-US-ChristopherNeural`, `gemini:Sulafat`, `gemini:Aoede`, `gemini:Leda`, `gemini:Kore` | `pt-BR-FranciscaNeural` | - |
| `ASSISTANT_ONLY_MY_VOICE` | Só a minha voz | Ignora outras pessoas e a TV. Liga sozinha quando você grava a sua voz na tela da assistente. | `0` ou `1` | vazio: automático | - |
| `ASSISTANT_FOLLOW_UP_S` | Continuar a conversa | Depois de responder, por quanto tempo ela ouve sem você repetir o nome. | 0 a 60 segundos | `8` | - |
| `HOME_ASSISTANT_STT` | Ouvir pelo Home Assistant | Fora do modo Navegador, a fala é entendida pelo reconhecimento escolhido no Home Assistant. | `0` ou `1` | ligado | - |

### Aparência

| Variável | Na tela | Para quê | Valores | Padrão | Observação |
| --- | --- | --- | --- | --- | --- |
| `ASSISTANT_ORB` | Orbe ao chamar | Mostra o orbe flutuando quando você chama. | `0` ou `1` | ligado | - |
| `ASSISTANT_ORB_POSITION` | Posição do orbe | Onde ele aparece na tela. | `centro`, `direita`, `esquerda` | `centro` | - |
| `ASSISTANT_WINDOW_MAX` | Abrir maximizada | A janela dela ocupa a tela toda ao iniciar. | `0` ou `1` | ligado | - |
| `ASSISTANT_WALLPAPER_DIR` | Pasta das imagens do papel de parede | Vazia, usa a pasta de configuração. | texto | vazio | só no arquivo |
| `ASSISTANT_ORB_SIZE` | Tamanho do orbe | 100 é o tamanho normal. | 25 a 300 % | `100` | - |
| `ASSISTANT_ORB_MONITOR` | Monitor do orbe | Para quem usa mais de uma tela. | vazio, `mouse`, `2`, `3` | vazio | - |
| `ASSISTANT_WALLPAPER` | Área de trabalho com o mesmo fundo da IA | O papel de parede fica igual à tela dela, na cor escolhida, e o orbe surge no meio ao chamar. Desligar volta ao anterior. | `0` ou `1` | desligado | - |

### Tela

| Variável | Na tela | Para quê | Valores | Padrão | Observação |
| --- | --- | --- | --- | --- | --- |
| `ASSISTANT_SCREEN_WAKE` | Acender a tela ao chamar | Liga o monitor quando você chama e apaga de novo depois. | `0` ou `1` | desligado | - |
| `ASSISTANT_SCREEN_OFF_S` | Apagar depois de | Só apaga se foi ela que acendeu e ninguém mexeu no PC. | 5 a 600 segundos | `15` | - |

### Computador

| Variável | Na tela | Para quê | Valores | Padrão | Observação |
| --- | --- | --- | --- | --- | --- |
| (registro do Windows) | Iniciar com o Windows | Ela já fica pronta quando você liga o PC. | `0` ou `1` | desligado | - |
| `ULTRON_DISABLE_DESKTOP_CONTROL` | Permitir clicar e digitar | Ela usa os botões e campos dos programas quando você pede. Desligada, só abre programas. | `0` ou `1` (`1` desliga) | ligado | - |
| `ASSISTANT_PILOT` | Permitir o Modo Piloto | Ela usa o mouse e o teclado sozinha, em vários passos. Esc duas vezes para. | `0` ou `1` | desligado | - |
| `ASSISTANT_VISION` | Permitir o Modo Visão | Ela usa a câmera para responder sobre o que você mostra. | `0` ou `1` | desligado | - |

### Privacidade

| Variável | Na tela | Para quê | Valores | Padrão | Observação |
| --- | --- | --- | --- | --- | --- |
| `VISION_ALLOW_CLOUD` | Enviar imagens à nuvem | Para entender melhor a câmera e a tela. Desligada, usa só o modelo deste PC. | `0` ou `1` | desligado | - |
| `CLOUD_FREE_ALLOW_PRIVATE` | Dados pessoais em serviços grátis | Alguns pedidos, como clicar em algo da tela, só funcionam bem com serviços grátis se isto estiver ligado. | `0` ou `1` | desligado | - |
| `ASSISTANT_DEBUG_TRANSCRIPTS` | Anotar o que foi ouvido | Guarda neste PC as frases ditas a ela, a gravação e o motivo de cada fala ignorada, só para descobrir um problema. | `0` ou `1` | desligado | - |
| `OPENJARVIS_WORKSPACE` | Pastas que ela pode ler | Para a tela Fontes de dados. Separe com ponto e vírgula; vazia, nenhuma. | texto | vazio | - |
| `CLOUD_POLICY_OMNIROUTE` | Confiança em: OmniRoute | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_POLICY_GOOGLE` | Confiança em: Google Gemini | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_POLICY_NVIDIA` | Confiança em: NVIDIA | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_POLICY_OPENROUTER` | Confiança em: OpenRouter | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_POLICY_OPENAI` | Confiança em: OpenAI | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_POLICY_ANTHROPIC` | Confiança em: Anthropic | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_POLICY_GLM` | Confiança em: Z.ai (GLM) | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_POLICY_DEEPSEEK` | Confiança em: DeepSeek | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_POLICY_CUSTOM` | Confiança em: outro servidor | Automático usa a regra segura para este serviço. | vazio, `gratis`, `assinatura` | vazio | - |
| `CLOUD_EXTRA_HOSTS` | Outro endereço para um serviço | Ex.: openai=host.exemplo | texto | vazio | reiniciar, só no arquivo |
| `CLOUD_DAILY_CALLS` | Pedidos por dia a cada serviço | Vazio: 1500 nos grátis e 3000 nos de assinatura. 0 tira o limite. | número | vazio | só no arquivo |
| `CLOUD_DAILY_CHARS` | Caracteres por dia a cada serviço | Vazio: 20 milhões nos grátis e 40 milhões nos de assinatura. 0 tira o limite. | número | vazio | só no arquivo |
| `CLOUD_MAX_BYTES` | Tamanho máximo de uma resposta | Vazio: 32 MB. | número | vazio | reiniciar, só no arquivo |
| `CLOUD_MAX_SECONDS` | Tempo máximo de uma resposta | Vazio: 300 segundos. | número | vazio | reiniciar, só no arquivo |

### Avançado

| Variável | Na tela | Para quê | Valores | Padrão | Observação |
| --- | --- | --- | --- | --- | --- |
| `ULTRON_PROVIDER` | Serviço de IA | Usado nas tarefas do PC e quando o Home Assistant não responde. | vazio, `gemini`, `openai`, `claude`, `glm`, `deepseek`, `openrouter`, `nvidia`, `custom` | vazio | reiniciar |
| `ULTRON_BRAIN_MODEL` | Modelo | Vazio usa o recomendado para o serviço. | texto | vazio | reiniciar |
| `GEMINI_API_KEY` | Chave do Google Gemini | Chave da sua conta neste serviço. | segredo | vazio | reiniciar |
| `OPENAI_API_KEY` | Chave da OpenAI | Chave da sua conta neste serviço. | segredo | vazio | reiniciar |
| `ANTHROPIC_API_KEY` | Chave da Anthropic | Chave da sua conta neste serviço. | segredo | vazio | reiniciar |
| `ZAI_API_KEY` | Chave da Z.ai (GLM) | Chave da sua conta neste serviço. | segredo | vazio | reiniciar |
| `DEEPSEEK_API_KEY` | Chave da DeepSeek | Chave da sua conta neste serviço. | segredo | vazio | reiniciar |
| `OPENROUTER_API_KEY` | Chave do OpenRouter | Chave da sua conta neste serviço. | segredo | vazio | reiniciar |
| `NVIDIA_API_KEY` | Chave da NVIDIA | Chave da sua conta neste serviço. | segredo | vazio | reiniciar |
| `ULTRON_API_BASE` | Endereço do outro servidor | Só para “Outro servidor”. | texto | vazio | reiniciar |
| `ULTRON_API_KEY` | Chave do outro servidor | Chave da sua conta neste serviço. | segredo | vazio | reiniciar |
| `GMAIL_ADDRESS` | Gmail | Para ela ler e rascunhar e-mails. | texto | vazio | reiniciar |
| `GMAIL_APP_PASSWORD` | Senha de app do Gmail | Crie em myaccount.google.com/apppasswords. Não é a senha da conta. | segredo | vazio | reiniciar |
| `GOOGLE_CALENDAR_ICS` | Endereço secreto da agenda | O link iCal particular do Google Agenda. | segredo | vazio | reiniciar |
| `ULTRON_REPLY_LANGUAGE` | Idioma das respostas | Acompanha a opção Idioma. Vazio responde em inglês. | texto | vazio | reiniciar, só no arquivo |
| `ULTRON_STT_LANGUAGE` | Idioma do reconhecimento de voz | Acompanha a opção Idioma. | texto | `en` | reiniciar, só no arquivo |
| `ULTRON_API_PORT` | Porta do servidor | Vazio escolhe sozinho. | número | vazio | reiniciar, só no arquivo |
| `ULTRON_HUD_PORT` | Porta da tela | Vazio escolhe sozinho. | número | vazio | reiniciar, só no arquivo |
| `OPENJARVIS_CORS_ORIGINS` | Outras telas liberadas | Endereços exatos. Substitui a lista padrão. | texto | vazio | reiniciar, só no arquivo |
| `ULTRON_ALLOWED_ORIGINS` | Outras telas na conversa por voz | A mesma regra da anterior. | texto | vazio | reiniciar, só no arquivo |
| `SATELLITE_BIND_ADDRESS` | Rede do satélite | Vazio: só este PC. Outro valor abre portas sem senha; leia satellite/README.md. | texto | vazio | reiniciar, só no arquivo |

`CLOUD_POLICY_<PROVEDOR>`, `CLOUD_DAILY_CALLS_<PROVEDOR>` e `CLOUD_DAILY_CHARS_<PROVEDOR>` valem também
para os outros provedores. Veja [Segurança contra os provedores de modelo](SEGURANCA_MODELOS.md).
