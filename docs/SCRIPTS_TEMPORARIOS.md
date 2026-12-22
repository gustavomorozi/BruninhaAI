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
| "tira o passo 2", "troca o passo 1 por...", "desfaz" | corrige a lista |
| "só isso" | ela pede o nome, lê tudo e pergunta se pode guardar |
| "(nome da assistente), cinema" | usa o script chamado cinema |
| "adiciona o script cinema no Home Assistant" | cria lá, depois do seu sim |
| "apaga o script cinema" | apaga, depois do seu sim |

Na aba, os scripts aparecem separados por contexto (Quarto, Sala, Cinema e TV...), que a IA escolhe de uma lista fixa.
Cada um tem **Usar**, **Enviar pro HA**, **Desfazer** e **Excluir**. O último excluído pode ser trazido de volta.

Enquanto montam, a aba mostra o **código** (YAML) que iria para o Home Assistant, e dá para copiar.

A montagem só escuta com a aba Scripts aberta. Na conversa normal ou na tela do Home Assistant, ela obedece como sempre, e o
rascunho espera você voltar (até 15 minutos). Usar um script pelo nome funciona em qualquer tela.

Para entender a fala solta, ela usa uma tarefa de IA do Home Assistant (`ai_task`), que não tem acesso aos aparelhos. Sem ela,
usa o modelo comum, também sem ferramentas.

Um script só junta comandos que a sua casa já entende. Quando falta um comando, a assistente avisa e sugere; ela não cria
nada por conta própria.

## Travas

- O modo só liga com um pedido claro, e nada é guardado, enviado ou apagado sem confirmação.
- Cada passo passa pelas mesmas travas de um pedido falado, ao criar, ao usar e ao enviar.
- Portão, porta, fechadura, alarme, câmera, gás, forno, geladeira, internet, senhas e compras ficam de fora.
- Não há horário nem condição: ele só roda quando você chama. São até 10 passos, e o ar vai de 16 a 30 graus.
- Enquanto monta, a IA roda **sem ferramentas** e só sugere itens de uma lista curta de coisas inofensivas.
- No Home Assistant só se cria script novo. "Desfazer" só retira o que saiu daqui e continua igual.

É um filtro de palavras, uma camada a mais: não exponha portões e fechaduras ao Assist.

Para enviar, a chave do Home Assistant precisa ser de administrador. Sem isso, os scripts funcionam só na assistente.
Eles ficam em `scripts_temporarios.json`, na pasta de configuração.
