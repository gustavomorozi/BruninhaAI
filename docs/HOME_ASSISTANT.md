# A ponte com o Home Assistant

A assistente e o Home Assistant dividem o trabalho. Este guia mostra o que se configura **em cada lado**
e o que protege a sua casa. Tudo é opcional: sem Home Assistant, ela conversa e cuida do PC.

```mermaid
flowchart LR
  V[Sua voz] --> B[Assistente no PC]
  B -->|pedido da casa| F{Filtro de portões<br>portas e trancas}
  F -->|recusado| R[Ela explica e nada acontece]
  F -->|liberado| H[Frases prontas do Home Assistant]
  H -->|não reconheceu| A[Modelo escolhido no Home Assistant]
  A -->|erro, cota ou não entendeu| S[Modelos reservas]
  B -->|conversa e tarefas do PC| P[Provedor de IA do PC]
  P --> G{Proteção dos modelos}
```

## Quem decide o quê

| O quê | No Home Assistant | Na assistente |
| --- | --- | --- |
| Quais aparelhos ela alcança | **Configurações > Assistentes de voz > Expor** | Não amplia: só usa o que foi exposto |
| Modelo que cuida da casa | O agente de conversa do assistente preferido | Segue o do Home Assistant, ou outro fixado em **Configurações > Casa** |
| Modelos reservas | Cada um é um agente de conversa criado lá | A ordem, em **Casa > Mais opções** |
| Jeito de responder sobre a casa | As instruções de cada agente | A personalidade, usada na conversa |
| Modelo da conversa e do PC | - | O provedor de IA, nas Configurações |
| Reconhecimento de voz | O do assistente preferido, se você quiser usá-lo | **Voz e ouvido** |
| Frases e rotinas suas | Automações com gatilho de frase, e scripts expostos | Nada a fazer: elas são tentadas primeiro |
| Luzes ao conversar | Uma automação com o evento | Os nomes dos eventos, em **Casa > Mais opções** |

## No Home Assistant

1. **Crie os modelos.** Em **Configurações > Dispositivos e serviços**, adicione a integração do modelo que
   você usa (Gemini, Claude, OpenAI, Ollama e outros). Cada uma cria um agente de conversa. Ligue nele o
   controle do Home Assistant pelo Assist, senão ele só conversa.
2. **Escolha o principal.** Em **Configurações > Assistentes de voz**, abra o assistente preferido (o da
   estrela) e escolha o agente de conversa. A opção de tentar os comandos locais primeiro deixa tudo mais rápido.
3. **Exponha só o necessário.** Na aba **Expor**, deixe luzes, ar, TV e o que for inofensivo.
   **Portões, portas, garagens, fechaduras e alarmes ficam de fora.** Vale também para scripts, cenas e
   botões que os acionem: um script com nome inocente que abre o portão é um portão.
4. **Crie a chave.** No seu perfil, aba **Segurança**, crie um token de acesso de longa duração.

Qual usuário usar para a chave:

| Usuário | O que funciona | Risco |
| --- | --- | --- |
| **Sem administrador** (recomendado) | Conversa, comandos e modelos | Menor |
| Administrador | O mesmo, mais as **luzes ao conversar**: o Home Assistant só aceita eventos de administradores | Quem conseguir a chave manda na casa toda |

## Na assistente

1. Abra **Configurações > Casa**, ponha o endereço (o mesmo que você usa no navegador) e a chave.
2. Aperte **Testar conexão**. Ela lê a versão e a lista de assistentes, sem acionar nada.
3. Em **Assistente a usar**, deixe no automático para acompanhar o que estiver escolhido no Home Assistant:
   trocou o modelo lá, ela troca junto em até um minuto ou dois. Ou fixe um da lista.
4. Em **Mais opções**, liste os **reservas**, na ordem e separados por vírgula:

```
HOME_ASSISTANT_FALLBACK_AGENTS=conversation.modelo_reserva,conversation.modelo_local
```

Quando um modelo dá erro, estoura a cota ou diz que não reconheceu o pedido, ela passa para o próximo. Com erro
ou cota, ele ainda descansa 5 minutos. Se o tempo esgotar, ela **não repete** em outro, porque a ação pode já
ter acontecido.

O painel **Sistema** mostra o modelo que está cuidando da casa e o painel **Caminho**, por onde passou cada
pedido. O nome exato aparece quando a integração o informa ao Home Assistant.

### Luzes ao conversar

Ela avisa quando começa a ouvir e quando termina. No Home Assistant, crie uma automação para cada aviso, trocando
a luz pela sua:

```yaml
alias: Luz ao falar com a assistente
triggers:
  - trigger: event
    event_type: assistant_listening
actions:
  - action: light.turn_on
    target:
      entity_id: light.sua_luz
    data:
      color_name: blue
```

Para voltar ao normal, faça outra com `assistant_done`.

## O que protege a sua casa

São camadas. A primeira é a que garante; as outras reduzem o estrago se algo passar.

| Camada | O que faz | Onde |
| --- | --- | --- |
| **1. O que você expõe** | Um modelo só alcança o que está exposto ao Assist. O resto nem aparece para ele | Home Assistant > Expor |
| **2. Filtro de trancas** | Pedidos de portão, porta, garagem e cadeado são recusados antes de chegar ao Home Assistant ou a um modelo. Vem ligado; liberar é uma escolha sua, na tela | Ajustes > Casa |
| **3. Chave separada** | A chave do Home Assistant não vai nos pedidos ao modelo: é escondida se aparecer num texto, e a leitura do arquivo onde ela fica é recusada. Ela só é enviada ao endereço para o qual foi salva | Fixo no programa |
| **4. Só o combinado** | O modelo só usa as ferramentas oferecidas naquela vez. Ação que você não pediu espera o seu "sim" falado | [Segurança dos modelos](SEGURANCA_MODELOS.md) |
| **5. Menos dados para fora** | Senhas, códigos, cartões e CPF reconhecidos pelo formato são ocultados antes de sair do PC | [Segurança dos modelos](SEGURANCA_MODELOS.md) |

### Liberar portões, trancas e fechaduras

Vem **bloqueado**. Em **Ajustes > Casa > Portões, trancas e fechaduras** você pode escolher:

- **Só com a frase e a palavra-chave.** Só vale para portão. Ela passa ao Home Assistant apenas uma frase completa,
  como "abrir o portão esquerdo" mais uma palavra-chave que você inventou. Se faltar o lado ou a palavra, ela
  pergunta. Quem confere é uma automação sua, com o gatilho **Frase**: sem ela, nada abre. Cinco erros em dez
  minutos travam os pedidos por dez minutos.
- **Permitir tudo.** Ela repete o que você pediu e só segue depois de um "sim". O aparelho precisa estar
  exposto ao Assist, e aí os outros assistentes da sua casa também passam a enxergá-lo.

Nos dois casos:

- quem aciona é o assistente próprio do Home Assistant (`conversation.home_assistant`); a frase não vai ao modelo de IA;
- só vale falando ou digitando no próprio PC, nunca pelo celular;
- a aba Scripts, o modo Piloto e os modelos continuam sem acesso.

**O risco é real**: quem estiver perto do microfone, ou uma gravação da sua voz, pode conseguir abrir. A voz
passa pelo reconhecimento do navegador, que costuma ser um serviço na internet. Ligue a voz do dono, e confira com
os olhos se abriu ou fechou: ela só sabe que o comando foi enviado.

### OmniRoute e modelos grátis

O OmniRoute reúne vários modelos e escolhe para qual mandar cada pedido. Isso é prático, mas você nem sempre
sabe quem recebeu. Por isso ele conta como **provedor grátis**, o nível de menor confiança:

- não recebe a tela, a área de transferência, arquivos, e-mail nem agenda;
- o que ele devolve é tratado como texto suspeito: não vira comando sozinho;
- há limite de tempo, de tamanho e de chamadas por dia.

Dá para mudar em **Configurações > Privacidade**, em "Confiança em: OmniRoute". Só faça isso se você souber para
quais serviços ele repassa.

### O que nenhuma camada resolve

- O modelo que você escolhe **no Home Assistant** é chamado por ele, e não por este programa: as camadas 4 e 5
  não se aplicam. Ele recebe o seu pedido e os aparelhos expostos, com nome e estado. Se isso incomoda, use um
  modelo local, como o Ollama, e exponha menos.
- O filtro de trancas é por palavras. Uma transcrição errada ou um apelido do aparelho pode passar. Por isso a
  camada 1 é a que vale.
- Conversas podem levar o que você contar: nome, rotina, endereço. Não diga a um modelo grátis o que não contaria
  a um desconhecido.

## Não funcionou?

| Sintoma | Veja |
| --- | --- |
| "O Home Assistant não respondeu" | Endereço, chave e **Testar conexão** |
| Ela conversa, mas não liga nada | O aparelho está exposto? O agente tem o controle pelo Assist ligado? |
| Um pedido funciona e outro não | O painel **Caminho** mostra quem recusou. Dê ao aparelho um apelido simples no Home Assistant |
| As luzes não acompanham a conversa | A chave é de administrador? Os nomes dos eventos são iguais dos dois lados? |
| Aparece o nome do agente, e não o do modelo | A integração não informou o modelo |
