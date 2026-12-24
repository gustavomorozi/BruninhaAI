# BruninhaAI no celular (Android)

Aplicativo **independente**: não precisa do PC, do servidor nem de outro aparelho ligado. O celular fala direto
com o seu Home Assistant e com o provedor de IA que você escolher. Funciona a partir do Android 8.

> **Versão de teste (0.3.0).** O APK gerado pelo GitHub é assinado com uma **chave de depuração**, que muda a cada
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
aberto, com o aviso do Android e uma notificação, e isso gasta mais bateria. Se o nome não for entendido, use
**Testar** e guarde o que o celular ouviu como outro jeito de chamar. Depois de reiniciar o aparelho, toque na
notificação para voltar a ouvir: o Android não deixa o microfone voltar sozinho. Qualquer voz pode chamar.

### O que ela faz no celular

- **Lembretes, alarmes e timer**: "me lembra de beber água às três", "timer de dez minutos".
- **Memória**: "lembra que eu moro perto da praia". Os fatos ficam no aparelho e vão ao provedor de IA nas conversas.
- **Celular**: abrir aplicativo ou site, volume, música, lanterna, bateria, configurações.
- **Informações**: previsão do tempo (Open-Meteo), manchetes (Google Notícias) e a agenda do próprio aparelho.
- **Scripts temporários**: "cria um script temporário", diga os passos e o nome; depois, "roda o script cinema".

### Ícone com o seu nome

O ícone segue a cor escolhida. O Android não deixa um aplicativo instalado trocar de nome, então a lista mostra
BruninhaAI; em **Aparência**, **Criar ícone com o nome** põe na tela inicial um atalho como "EdithAI".

### Assistente do celular

Em **No celular**, toque em **Usar como assistente** e escolha a BruninhaAI na tela do Android. No Samsung, o botão
lateral é outro ajuste: **Configurações > Recursos avançados > Botão lateral > Manter pressionado > Assistente
digital**. Os nomes mudam um pouco conforme a versão. Com a tela bloqueada, ela atende
a casa e a conversa; o que mexe no celular (abrir aplicativo, volume, lembretes, agenda) pede o desbloqueio. Dá para
desligar isso em **Ajustes > No celular**.

### Sobre outros aplicativos

O **botão flutuante** abre um cartão por cima do que você estiver usando. O Android exige a permissão **Aparecer por
cima** e uma notificação fixa. O botão não ouve nada sozinho: o microfone só liga depois do toque.
Se o Android disser que a configuração é restrita, abra a página do aplicativo nas configurações do aparelho, toque
nos três pontos e em **Permitir configurações restritas**. Para desligar, arraste o botão até o X. Há também um atalho para as **Configurações rápidas**.

Ao chamar pelo nome com outro aplicativo aberto, **a rede aparece se mexendo** por cima dele enquanto ela ouve, pensa e
fala. Arraste para mudar a altura; o resto da tela continua funcionando. Usa a mesma permissão e não aparece com a tela
bloqueada. Em Ajustes, no mesmo lugar, dá para desligar e escolher a transparência do cartão.

## Como um pedido anda

1. **Bloqueio de portões**: portão, porta, garagem, tranca e fechadura param aqui. O pedido não vai à casa nem à IA.
   Se você falou, o áudio já passou pelo serviço de voz escolhido, que é quem escreve o texto.
2. **Pedido da casa** ("liga a luz") vai só ao Home Assistant: primeiro as frases prontas, depois o agente escolhido.
   Se falhar, ela diz que falhou. O pedido não passa para a IA de conversa.
3. **O resto** é tentado como frase pronta da casa (para as frases que você criou) e depois vai ao provedor de IA.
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
- **Portões e fechaduras**: não há opção de liberar no celular.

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
- **Não aciona portões, portas e trancas.**

## Ainda não faz

- Ler e-mail e criar evento na agenda. A conversa some ao fechar o aplicativo.
- O que é próprio do computador: abrir programas do Windows, modo Piloto e ler a tela.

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
