# Segurança contra os provedores de modelo

O BruninhaAI pode usar modelos de terceiros (OmniRoute, OpenRouter, NVIDIA, Ollama e outros).
Qualquer um deles pode errar, ser trocado ou agir de má-fé. Por isso, tudo o que um provedor
devolve é tratado como entrada hostil, e o que vai para ele é reduzido.

O código fica em `src/ultron/server/model_guard.py` (ferramentas, texto, redação, orçamento) e
em `src/ultron/engine/_safe_http.py` (rede).

## O que é conferido

| Etapa | Regra |
| --- | --- |
| Pedido de ferramenta | Só ferramentas oferecidas naquele turno, com argumentos do tipo certo. Endereços internos, caminhos perigosos e segredos nos argumentos são recusados. |
| Ação com efeito | Se a sua frase não pediu a ação, ela espera um "sim" falado por você. Texto do modelo, de páginas ou de e-mails não vale como confirmação. |
| Texto da resposta | Saem marcas de papel (`system:`), chamadas de ferramenta escritas como texto, caracteres invisíveis e de controle. |
| Tamanho e tempo | Por rodada: 8 ferramentas, 64 KB de texto, 16 KB de argumentos. Por pedido: 32 ferramentas e 90 s, mesmo que o provedor continue mandando sinais de vida. |
| Rede | Cada chave só vai ao host do seu dono. HTTPS é obrigatório fora do PC e redirecionamentos não são seguidos. |
| Orçamento | Limite diário por provedor. Depois de 4 falhas seguidas, o provedor descansa 60 s. |

## O que sai do PC

De tudo o que vai para um provedor externo são ocultados, por formato: chaves, senhas rotuladas,
códigos de verificação, cartões e CPF, em português e inglês. E-mails viram um marcador.

Provedores **grátis** não recebem tela, área de transferência, arquivos, e-mail nem agenda.
OmniRoute, Google, NVIDIA, Pollinations, modelos `:free` do OpenRouter, modelos `:cloud` do Ollama
e qualquer provedor desconhecido contam como grátis. **Efeito prático:** com eles, tarefas que
dependem de ler a tela, como clicar em um item da página, param de funcionar bem até você liberar.

Um provedor por **assinatura** escolhido por você (OpenAI, Anthropic, DeepSeek, MiniMax, GLM,
AtlasCloud, OpenRouter pago) recebe esses dados, já sem os segredos reconhecíveis.

Imagens da câmera e da tela ficam no modelo local, salvo com `VISION_ALLOW_CLOUD=true`.

## Configurações

| Nome | Padrão | Para quê |
| --- | --- | --- |
| `CLOUD_FREE_ALLOW_PRIVATE` | `false` | Libera tela, arquivos, e-mail e agenda para provedores grátis |
| `VISION_ALLOW_CLOUD` | `false` | Libera imagens da câmera e da tela para a nuvem |
| `CLOUD_POLICY_<PROVEDOR>` | - | Muda a classe: `local`, `assinatura` ou `gratis` |
| `CLOUD_EXTRA_HOSTS` | - | Aceita outro host para um provedor: `openai=host.exemplo` |
| `CLOUD_DAILY_CALLS`, `CLOUD_DAILY_CALLS_<PROVEDOR>` | 1500 grátis, 3000 assinatura | Chamadas por dia; `0` tira o limite |
| `CLOUD_DAILY_CHARS`, `CLOUD_DAILY_CHARS_<PROVEDOR>` | 20 milhões grátis, 40 milhões assinatura | Caracteres por dia; `0` tira o limite |
| `CLOUD_MAX_BYTES`, `CLOUD_MAX_SECONDS` | 32 MB, 300 s | Teto de cada resposta nos motores |

## Registro

`model_guard.db`, na pasta de dados, guarda a data, o tipo, o nome da ferramenta ou do provedor e o
motivo de cada recusa (as 2.000 últimas), além da contagem de uso de 60 dias. Não guarda frases,
argumentos nem respostas.

## O que isto não protege

- **Informação errada.** O provedor ainda pode mentir em uma resposta comum.
- **Dados sem formato conhecido.** Telefone, nome, endereço, uma senha dita sem a palavra "senha" e
  os fatos que você pediu para lembrar podem ir ao provedor.
- **Um "sim" dado sem ouvir.** A confirmação diz o que será feito, mas a decisão é sua.
- **Nomes públicos que apontam para a rede de casa.** O endereço é conferido pelo nome, não pelo IP
  que o DNS devolve. Domínios com letras parecidas também podem enganar.
- **Conexões próprias de outras partes.** O LiteLLM, o self-dev, os agentes e a voz abrem as suas; os
  limites de rede desta página não valem para elas.
- **O OmniRoute por dentro.** Ele escolhe para qual serviço repassar o pedido.
