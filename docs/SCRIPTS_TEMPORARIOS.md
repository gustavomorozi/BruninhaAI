# Scripts temporários

Uma lista de ações da casa com um nome só, montada por você e pela assistente. Ela fica guardada na assistente, fora do
Home Assistant, até você decidir enviar.

## Como usar

| Você diz | O que acontece |
|---|---|
| "criar script temporário" | abre a aba **Scripts** e vocês montam juntos |
| "apaga a luz e liga a TV" | cada ação vira um passo na lista |
| "quero um clima bom para um filme" | a IA **sugere** passos; só entram com o seu sim |
| "quando eu falar cheguei cansado, fala descansa um pouco e liga a luz" | ela tira daí o nome, a frase que vai falar e as ações |
| "eu vou falar cheguei cansado ou tô moído" | define o que **você** fala para ativar; pode ter até quatro frases |
| "você fala descansa um pouco" | é o contrário: um passo em que **ela** fala |
| "faz agora" | testa a lista uma vez, sem guardar |
| "tira o passo 2", "troca o passo 1 por...", "desfaz" | corrige a lista |
| "só isso" | ela pede a frase que ativa, se faltar, lê tudo e pergunta se pode guardar |
| "(nome da assistente), cinema" | usa o script chamado cinema |
| "adiciona o script cinema no Home Assistant" | cria lá, depois do seu sim |
| "apaga o script cinema" | apaga, depois do seu sim |

Na aba, os scripts aparecem separados por contexto (Quarto, Sala, Cinema e TV...), que a IA escolhe de uma lista fixa.
Cada um tem **Usar**, **Enviar pro HA**, **Desfazer** e **Excluir**. O último excluído pode ser trazido de volta.

Embaixo de cada passo aparece **onde ele acontece na casa**: aparelho, cômodo e comando do Home Assistant. A IA escolhe, e o
programa confere: só vale aparelho liberado para a voz, comando de uma lista curta e campo que existe. Na dúvida, o passo
segue como frase. O script enviado usa esses comandos e fica no cômodo deles.

## Dar uma ordem para agora

Com a aba aberta, "faz agora" e uma ordem de várias partes ("abrir o Stremio no projetor e procurar Matrix") junta os comandos
da casa e roda uma vez, sem guardar. Se faltar algo, como o nome do filme, ela pergunta. Se uma parte for proibida, nada roda.

Ela só faz o que a casa já tem como comando. Setas e OK do controle ficam de fora: às cegas, apertariam a coisa errada.

## O código

Enquanto montam, a aba mostra o **código** (YAML) que iria para o Home Assistant, e dá para copiar.

A montagem só escuta com a aba Scripts aberta. Na conversa normal ou na tela do Home Assistant, ela obedece como sempre, e o
rascunho espera você voltar (até 2 horas). Usar um script pelo nome funciona em qualquer tela.

Para entender a fala solta, ela usa uma tarefa de IA do Home Assistant (`ai_task`), que não tem acesso aos aparelhos. Sem ela,
usa o modelo comum, também sem ferramentas.

Um script só junta comandos que a sua casa já entende. Quando falta um comando, a assistente avisa e sugere; ela não cria
nada por conta própria.

## Travas

- O modo só liga com um pedido claro, e nada é guardado, enviado ou apagado sem confirmação.
- Cada passo passa pelas mesmas travas de um pedido falado, ao criar, ao usar e ao enviar.
- Portão, porta, fechadura, alarme, câmera, gás, forno, geladeira, internet, senhas e compras ficam de fora. A única exceção é mostrar as câmeras na TV, que só troca a entrada dela.
- Não há horário nem condição: ele só roda quando você chama. São até 10 passos, e o ar vai de 16 a 30 graus.
- Enquanto monta, a IA roda **sem ferramentas** e só sugere itens de uma lista curta de coisas inofensivas.
- No Home Assistant só se cria script novo. "Desfazer" só retira o que saiu daqui e continua igual.

É um filtro de palavras, uma camada a mais: não exponha portões e fechaduras ao Assist.

Para enviar, a chave do Home Assistant precisa ser de administrador. Sem isso, os scripts funcionam só na assistente.
Eles ficam em `scripts_temporarios.json`, na pasta de configuração.

## Mudar o que já está na lista

Falando:

- "eu preciso que toque no projetor" completa ou troca o aparelho do passo que toca, sem criar outro passo.
- "muda a luz para azul", "coloca o ar em 20", "troca a música por ..." mudam o passo daquele aparelho.
- "tira as fitas", "não quero mais o ar", "tira o passo 2" e "desfaz" tiram.
- "põe a música primeiro" muda a ordem.

Na tela, o lápis muda o texto do passo, a seta o coloca antes e o X tira. Em um script guardado, **Editar** o traz de volta para a
montagem; o guardado só muda quando você guardar. Enquanto você fala, o texto aparece na conversa da aba.

## Os dois modos da aba

- **Criar script**: você e ela montam a lista, e nada é acionado até você testar, guardar ou chamar o script.
- **Fazer agora**: você pede ("abre um filme na TV") e ela faz na hora, sem guardar nada. Primeiro consulta, depois executa, confere e conta
  o que deu certo.

Nos dois, o agente trabalha em etapas e mostra cada uma: procura na casa, vê como os aparelhos estão, lê as skills ligadas. Essas
consultas só leem. Se faltar algo que muda o resultado, ele faz uma pergunta, com respostas em botões quando dá.

Como ela confere no **Fazer agora**: luz, volume, temperatura e liga/desliga são comparados com o estado do aparelho. Para comandos que são
scripts da casa, a IA compara o antes e o depois; quando não dá para saber, ela diz que não conseguiu confirmar. Se algo falhou, tenta uma
vez por outro caminho, só no aparelho que falhou, sem repetir o mesmo comando. Com o modelo reserva, não há segunda tentativa.

O modelo que faz esse trabalho é escolhido no alto da aba, em **Modelo que ela usa aqui**, e vale para os dois modos.

Quando ela sugere passos, "sim", "pode colocar na lista" ou "coloca aí" põem todos na lista. Luz piscando ou em clima de festa usa um efeito
que a luz tem de verdade; lâmpada sem efeitos recebe uma cor.

## Brincar e contar o que fez

- "Brinca comigo, fala qualquer coisa tipo ..." cria um passo com até seis falas, e ela sorteia uma a cada vez. No lápis, separe as
  falas com `|`. Cada uma passa pelas mesmas travas.
- "No final fala o que você fez" cria um último passo em que ela conta só o que deu certo e avisa o que falhou.
- Pela voz, a brincadeira sai antes das ações. No Home Assistant, a resposta inteira sai no fim, porque ele só guarda a última.

## Skills que ela consulta

Skills são pastas de notas suas, cada uma com um `SKILL.md`. Em **Skills que ela consulta**, informe uma pasta deste PC ou um link
`https://github.com/dono/repositorio` e ligue as que ela pode ler. O agente de scripts procura nelas o que tem a ver com o pedido e
mostra quais consultou.

- Todas começam desligadas.
- Só os trechos ligados ao pedido vão para a IA configurada. Se ela é um serviço na nuvem, esses trechos saem do seu PC.
- Skills de senha, credencial ou portão não podem ser ligadas. Dos trechos saem linhas de senha e portão, IPs, MACs, e-mails, links e
  chaves. É um filtro, não uma garantia: não deixe segredos em skills.
- O texto é só consulta. Nada nele vira comando sem passar pelas mesmas travas dos scripts.
- Repositório privado: ao usar o link, o Git abre o login do GitHub neste PC. A senha não passa pelo BruninhaAI.
- O link é relido sozinho, no máximo uma vez por hora.

## Escolher o modelo

Em **Modelo que monta os scripts**, escolha o automático, o mesmo da conversa, uma IA do Home Assistant (as entidades `ai_task`) ou um
provedor com chave nas configurações (Claude, Gemini, OpenAI, OpenRouter, NVIDIA, DeepSeek ou GLM), com o nome do modelo se quiser.
Agentes de conversa do Home Assistant não aparecem, porque podem acionar aparelhos. Se o escolhido falhar, o da conversa responde e a
tela avisa. Provedores podem cobrar pelo uso.

## Na conversa normal: "pronto" só quando algo rodou

Quando o modelo da conversa diz que fez um pedido da casa, o programa confere no Home Assistant se algum comando rodou. Se nada rodou, manda o
comando certo, com as mesmas travas; se não achar, ela diz que não conseguiu. Se a leitura falhar, nada é repetido.

O resto de um pedido, dito até 5 segundos depois da pausa e começando com "e", "também" ou "depois" ("... e desliga o ar"), é aceito sem repetir
o nome dela.
