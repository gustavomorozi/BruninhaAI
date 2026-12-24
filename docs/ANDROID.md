# BruninhaAI no celular (Android)

Aplicativo **independente**: não precisa do PC, do servidor nem de outro aparelho ligado. O celular fala direto
com o seu Home Assistant e com o provedor de IA que você escolher. Funciona a partir do Android 8.

> **Versão de teste (0.8.1).** O APK gerado pelo GitHub é assinado com uma **chave de depuração**, que muda a cada
> geração. Para trocar por um APK novo, desinstale o anterior (as configurações e as chaves salvas são apagadas).

## Instalar

1. No GitHub, abra **Actions > Android**, filtre por **Branch: main**, escolha a execução mais recente com sinal
   verde e baixe **BruninhaAI-teste-apk**. É um `.zip`, e o `.apk` está dentro dele. É preciso estar conectado ao GitHub.
2. Passe o `.apk` para o celular e toque nele. O Android pede permissão para instalar de fonte desconhecida:
   libere só para o aplicativo que abriu o arquivo e desligue depois.
3. O `.sha256` que vem junto só mostra se o arquivo chegou inteiro. Ele não prova de onde o arquivo veio.

Nos Samsung, o **Bloqueador automático** pode impedir a instalação. Ele fica em **Configurações > Segurança e
privacidade**. Se precisar desligar, ligue de novo em seguida.

## Configurar

O primeiro uso pergunta tudo, e só o nome é obrigatório. Depois, tudo muda em **Ajustes**.

| Parte | O que pôr |
| --- | --- |
| **Aparência** | Nome, cor, ícone e personalidade |
| **Voz** | Idioma, velocidade e voz: cada uma mostra se é feminina ou masculina e de onde vem (celular ou casa) |
| **Casa** | Endereço do Home Assistant e **Entrar no Home Assistant**, com o seu usuário e senha. O aplicativo não vê a senha: recebe uma chave de acesso, que aparece no seu perfil com o nome BruninhaAI. Também dá para colar uma chave. **Testar conexão** só lê: não aciona nada. Depois escolha o agente de conversa ou deixe no automático |
| **Conversa** | Provedor de IA, chave e modelo. A lista de modelos vem do próprio provedor |
| **No celular** | Ser o assistente do aparelho e aparecer sobre outros aplicativos |

A chave da casa, criada pelo aplicativo ou à mão, fica no seu perfil do Home Assistant, aba **Segurança**; apagar ali corta o acesso. Prefira um usuário **sem administrador**.

### Pronúncia

Se a voz errar uma palavra, abra **Voz > Pronúncia**, escreva a palavra e como ela soa: "Edith" e "Edíti". **Ouvir** toca
antes de salvar, e cada linha pode ser desligada. O nome da assistente tem um campo próprio, em **Aparência**. A troca
vale só para a voz: a tela, o histórico, os pedidos e o bloqueio de portões continuam com a escrita certa.

### Satélite da sua casa

Em **Voz**, ligue **Ouvir pela casa**: o áudio vai para o assistente preferido (Assist), que devolve o texto. Para a
resposta sair com uma voz da casa, escolha uma marcada com **pela sua casa** na lista; se a casa não responder, fala a
voz do celular. É o caminho que o aplicativo Companion usa, com uma
diferença: aqui a casa só transcreve, e o texto passa pelo bloqueio de portões antes de virar pedido.
O Home Assistant não lista o celular como um aparelho satélite, então ele não recebe avisos nem temporizadores.

### Chamar pelo nome

Em **Ajustes > Chamar pelo nome**, ligue **Ouvir quando eu chamar**. Na primeira vez o aplicativo baixa a voz em
português (31 MB, projeto Vosk, Apache 2.0) e confere o arquivo. Depois é só dizer o nome e falar, com o aplicativo
fechado. O nome é reconhecido **dentro do celular**: o som não é gravado e não sai dele antes do nome. O microfone fica
aberto, com o ponto verde do Android, e isso gasta mais bateria. Se o nome não for entendido, use
**Testar** e guarde o que o celular ouviu como outro jeito de chamar. Depois de reiniciar o aparelho, a
escuta volta sozinha se a BruninhaAI for o assistente do celular; se não for, toque na notificação. Qualquer voz pode chamar, a não ser que você ligue
**Só a minha voz**: ela grava uma medida da sua voz no aparelho (não o som) e ignora as outras. Ajuda contra a TV e as
visitas, mas não é uma senha: uma gravação ou uma voz parecida pode passar.

### Conversar, como no programa do PC

- **O botão da casa** abre o seu Home Assistant dentro do aplicativo, já conectado. Portões, portas e trancas continuam barrados ali,
  pelo tipo e pelo nome do aparelho ([casa.js](../android/app/src/main/assets/casa.js)); para eles, toque em **Abrir a casa fora do
  aplicativo**, no alto. Um aparelho sem nada disso no nome não é reconhecido.
- **Ponto ao lado da bateria** (em Chamar pelo nome): verde quando ela espera o nome (do Android 12 em diante, o do próprio
  sistema), vermelho quando parou ou está em pausa. No mesmo
  lugar, um botão abre a tela do Android para esconder o aviso fixo do microfone.
- **Comando cumprido**: “liga a luz” deu certo, ela confirma, para de ouvir e a tela da chamada se fecha. Pergunta, aviso ou erro
  fica na tela. Dá para desligar em Voz, **Fechar depois do comando**.
  Quem usa a voz da casa ouve essa confirmação na voz do celular, que sai na hora; também se desliga ali.
- **Aguardando “nome”** aparece quando ela só espera ser chamada. Depois de responder, a tela mostra **Ouvindo · continuação** com os
  segundos em que você ainda pode falar sem dizer o nome. Se ela terminou com uma pergunta, esse tempo é maior.
- **"Para"**, **"chega"** ou **"silêncio"** calam, sem resposta. Com **Interromper pela voz**, diga o nome enquanto ela fala.
- **"Me escuta"**: ela responde "Pode falar." e ouve por 15 segundos. **"Nova conversa"** esquece o assunto atual.
- A tela principal, a do botão lateral e a rede sobre outros aplicativos mostram o mesmo: **Processando** com os pontinhos, **Falando** com a
  rede acompanhando a voz da casa, e a rede em vermelho quando algo falhou. Um toque curto avisa que ela entendeu o nome com o pedido.
- Um **anel em volta da rede** esvazia enquanto conta o tempo para falar, também logo depois de chamar (8 segundos).
- **Aparecer com a tela bloqueada** (em Chamar pelo nome): a tela acende, a rede aparece e some 8 segundos depois da conversa. Abrir o app
  e digitar só surgem depois de desbloquear.
- Uma ordem que para no meio ("liga o...") espera 5 segundos pelo resto.
- **Conversar pela casa** (em Conversa): quem responde é o assistente do seu Home Assistant, com os modelos e as reservas escolhidos em
  Casa. O provedor de IA do app entra se ele falhar. O assistente da casa pode acionar o que você expôs a ele; a trava de portões vale antes.

### O que ela faz no celular

- **Lembretes, alarmes e timer**: "me lembra de beber água às três", "timer de dez minutos".
- **Memória**: "lembra que eu moro perto da praia". Os fatos ficam no aparelho e vão ao provedor de IA nas conversas.
- **Celular**: abrir aplicativo ou site, volume, música, lanterna, bateria, configurações.
- **Informações**: previsão do tempo (Open-Meteo), manchetes (Google Notícias) e a agenda do próprio aparelho.
- **Pesquisa**: "pesquisa na internet receita de bolo" resume os resultados e abre pelo número (DuckDuckGo).
- **Agenda e e-mail**: "cria um evento amanhã às 15 horas, dentista" abre a agenda preenchida, e você salva. "Leia meus
  e-mails" diz remetente e assunto dos não lidos, por IMAP com senha de app, sem marcar como lidos e sem passar pela IA.
  "Escreve um e-mail para..." abre o rascunho no seu aplicativo; quem envia é você.
- **Arquivos**: "acha a foto da viagem" procura pelo nome, só nas pastas que você escolher.
- **Texto copiado**: "lê", "resume" ou "traduz o que eu copiei", com a assistente aberta na tela.
- **Aparelho**: "brilho em 30", "silencia o celular", "quanto usei o celular hoje".
- **Resumo do dia**: tempo, agenda, lembretes, e-mails não lidos e manchetes.
- **Scripts temporários**: "cria um script temporário", diga os passos e o nome; depois, "roda o script cinema". Se quiser que a casa toda use,
  **Enviar pro HA** cria um script novo lá, depois de mostrar os passos. Ele nunca troca um que já exista. Precisa de uma
  chave de administrador.

### Visão

Em **Ajustes > Visão**, permita o modo e toque na câmera da tela inicial. Pergunte "o que é isso?" ou "lê isso". A foto
só vai ao provedor de IA quando você pergunta, e não é guardada. O modelo escolhido precisa aceitar imagem.

### Painéis, histórico e aparência

- **Painéis** mostra o caminho de cada pedido (trava, celular, casa, modelo, voz) e quanto cada parte demorou.
- **Histórico**: a conversa fica só no aparelho, pelo tempo que você escolher, e dá para apagar.
- **Rede flutuante**: posição e tamanho; **modo leve** para gastar menos bateria; e a rede como **papel de parede**.
- **Levar os ajustes** salva tudo num arquivo, menos as chaves.

### Conversa: limites, privacidade e notas

- **Limites**: pedidos e letras por dia, tempo e tamanho da resposta.
- **Dados pessoais em serviços grátis**: desligado, o texto copiado não vai para modelo grátis, que pode guardar o que recebe.
- **Suas notas**: uma pasta ou link com arquivos `SKILL.md`. Só os trechos que têm a ver com a pergunta vão junto, sem
  senhas nem endereços, e nunca como ordem.
- **Assistentes reservas da casa**: tentam quando o principal não entende. Se houve qualquer dúvida de que algo foi feito,
  ela para, para não fazer duas vezes.

### Ícone com o seu nome

O ícone segue a cor escolhida. O Android não deixa um aplicativo instalado trocar de nome, então a lista mostra
BruninhaAI; em **Aparência**, **Criar ícone com o nome** põe na tela inicial um atalho como "EdithAI".

### Assistente do celular

Em **No celular**, toque em **Usar como assistente** e escolha a BruninhaAI na tela do Android. No Samsung, o botão
lateral é outro ajuste: **Configurações > Recursos avançados > Botão lateral > Manter pressionado > Assistente
digital**. Os nomes mudam um pouco conforme a versão. Com a tela bloqueada, ela atende
a casa e a conversa; o que mexe no celular (abrir aplicativo, volume, lembretes, agenda) pede o desbloqueio. Dá para
desligar isso em **Ajustes > No celular**. O Android oferece a todo assistente o texto e a foto da tela aberta: a BruninhaAI
recusa os dois ([AssistenteCompleto.kt](../android/app/src/main/java/ai/bruninha/app/sistema/AssistenteCompleto.kt)).

### Sobre outros aplicativos

O **botão flutuante** abre um cartão por cima do que você estiver usando. O Android exige a permissão **Aparecer por
cima**. O Android exige um aviso fixo, que dá para esconder nos ajustes. O botão não ouve nada sozinho: o microfone só liga depois do toque.
Se o Android disser que a configuração é restrita, abra a página do aplicativo nas configurações do aparelho, toque
nos três pontos e em **Permitir configurações restritas**. Para desligar, arraste o botão até o X. Há também um atalho para as **Configurações rápidas**.

Ao chamar pelo nome com outro aplicativo aberto, **a rede aparece se mexendo** por cima dele enquanto ela ouve, pensa e
fala. Arraste para mudar a altura; o resto da tela continua funcionando. Usa a mesma permissão e não aparece com a tela
bloqueada. Em Ajustes, no mesmo lugar, dá para desligar e escolher a transparência do cartão e a do fundo preto.

## Como um pedido anda

1. **Bloqueio de portões**: portão, porta, garagem, tranca e fechadura param aqui. O pedido não vai à casa nem à IA. A única exceção,
   desligada de fábrica, é **Portão com palavra-chave** (em Casa): a frase inteira, com o lado e a palavra, vai uma vez às frases prontas
   da casa, onde uma automação sua confere a palavra. Exige o celular desbloqueado; cinco erros param tudo por dez minutos.
   Se você falou, o áudio já passou pelo serviço de voz escolhido, que é quem escreve o texto.
2. **Pedido da casa** ("liga a luz") vai só ao Home Assistant: primeiro as frases prontas, depois o agente escolhido.
   Se falhar, ela diz que falhou. O pedido não passa para a IA de conversa.
3. **O resto** é tentado como frase pronta da casa (para as frases que você criou) e depois vai ao provedor de IA. Com **Conversar pela casa**, vai
   primeiro ao assistente da casa.
   Essa IA só conversa: não tem como acionar nada. Se a casa não responder, a conversa deixa de tentá-la por 3 minutos.

"Mas a casa não confirmou" quer dizer que o agente **disse** que fez, e o Home Assistant não mostrou o
aparelho citado mudando. Pode ter feito mesmo assim, por exemplo quando o nome do aparelho não tem o cômodo. Confira.

## Segurança

- **Chaves**: cifradas com uma chave do cofre do Android (Keystore), que não sai do aparelho. Não aparecem na tela
  depois de salvas e ficam fora de backup. Cada uma só vai ao endereço para o qual foi salva: mudou o endereço, é
  preciso pôr a chave de novo.
- **Sem criptografia (http)**: só para endereço de rede local, com aviso. Com dados
  móveis ele nem tenta. Mas o aplicativo não sabe em qual Wi-Fi você está: em outro, um aparelho com o mesmo endereço
  receberia o pedido e a chave da casa. Saindo muito com o celular, prefira `https`. Para usar fora de casa, use um endereço `https`.
- **Certificado próprio** (autoassinado) não é aceito.
- **Portões e fechaduras**: só o portão, e só pela frase com a palavra-chave que a sua casa confere. A IA nunca participa.

### O que o bloqueio não garante

- Ele é por palavras. Um script, uma cena ou um apelido com nome inocente que abre o portão **não** é reconhecido.
  A proteção de verdade é **não expor** portões, portas e fechaduras ao Assist. O teste de conexão avisa
  dos que reconhece pelo tipo ou pelo nome, mas pode deixar passar algum.
- O agente do Home Assistant recebe o seu pedido e os aparelhos expostos, com nome e estado.
- Quem estiver com o celular na mão pode dar pedidos à casa, mesmo com a tela bloqueada, se essa opção estiver ligada.
- O provedor de IA recebe o que você conversa. Chaves, senhas rotuladas, cartões, CPF e e-mails reconhecidos pelo
  formato são ocultados antes. Nome, endereço e o resto não são.
- A transcrição do Android costuma usar o serviço de voz do fabricante ou do Google, pela internet. Em **Voz** dá
  para pedir a transcrição sem internet ou usar a da casa.

## O que ela nunca faz

- **Não mexe na tela de outros aplicativos.** O Modo Piloto do PC não existe no celular: ele precisaria da permissão de
  acessibilidade, que alcança tudo o que aparece na tela, inclusive o banco. Cada compilação confere o APK pronto e falha
  se surgir um serviço de acessibilidade, de captura de tela, de leitura de notificações, ou uma permissão fora da lista
  ([travas.sh](../android/ci/travas.sh)).
- **Não abre aplicativo nem site de banco, pagamento ou senhas** que reconheça pelo nome ou pelo pacote.
- **Não aciona portas e trancas**, nem portões sem a palavra-chave.

## Ainda não faz

- Apagar ou mover arquivos, enviar mensagens e e-mails sozinha.
- O visual humanoide do PC.
- O que é próprio do computador: abrir programas do Windows, modo Piloto, ler a tela, bloquear e desligar o PC.

## Compilar

A compilação roda no GitHub (`.github/workflows/android.yml`): testes, lint, APK e telas em um emulador.
No computador, com JDK 21 e o Android SDK: `cd android` e `./gradlew testDebugUnitTest assembleRelease`.

Para assinar com a sua própria chave, guarde a keystore **fora do repositório** e defina `BRUNINHA_KEYSTORE`,
`BRUNINHA_KEYSTORE_SENHA`, `BRUNINHA_CHAVE_NOME` e `BRUNINHA_CHAVE_SENHA` no ambiente. Perder essa chave impede
atualizar o aplicativo já instalado.

| Pasta (`android/app/src/main/java/ai/bruninha/app`) | O que tem |
| --- | --- |
| `base` | Contratos entre as partes |
| `nucleo` | O caminho de um pedido |
| `seguranca` | Bloqueio de portões, portado de `home_assistant_brain.py` |
| `casa` | Home Assistant e modo satélite |
| `ia`, `dados` | Provedores, preferências e cofre |
| `rede` | Única saída para a internet |
| `habilidades` | O que o celular resolve sozinho |
| `escuta` | Reconhecer o nome |
| `voz` | Ouvir e falar |
| `sistema` | Assistente do aparelho, botão flutuante e atalho |
| `ui` | Telas |
