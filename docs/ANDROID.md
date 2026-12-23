# BruninhaAI no celular (Android)

Aplicativo **independente**: não precisa do PC, do servidor nem de outro aparelho ligado. O celular fala direto
com o seu Home Assistant e com o provedor de IA que você escolher. Funciona a partir do Android 8.

> **Versão de teste (0.1.0).** O APK gerado pelo GitHub é assinado com uma **chave de depuração**, que muda a cada
> geração. Para trocar por um APK novo, desinstale o anterior (as configurações e as chaves salvas são apagadas).

## Instalar

1. No GitHub, abra **Actions > Android**, escolha a execução mais recente com sinal verde e baixe
   **BruninhaAI-teste-apk**. É um `.zip`, e o `.apk` está dentro dele. É preciso estar conectado ao GitHub.
2. Passe o `.apk` para o celular e toque nele. O Android pede permissão para instalar de fonte desconhecida:
   libere só para o aplicativo que abriu o arquivo e desligue depois.
3. Para conferir se o arquivo é o mesmo, compare com o `.sha256` que vem junto.

Nos Samsung, o **Bloqueador automático** pode impedir a instalação. Ele fica em **Configurações > Segurança e
privacidade**. Se precisar desligar, ligue de novo em seguida.

## Configurar

O primeiro uso pergunta tudo, e só o nome é obrigatório. Depois, tudo muda em **Ajustes**.

| Parte | O que pôr |
| --- | --- |
| **Aparência** | Nome da assistente e cor |
| **Voz** | Idioma, voz (toque para ouvir) e velocidade |
| **Casa** | Endereço do Home Assistant e uma chave de acesso de longa duração. **Testar conexão** só lê: não aciona nada. Depois escolha o agente de conversa ou deixe no automático |
| **Conversa** | Provedor de IA, chave e modelo. A lista de modelos vem do próprio provedor |
| **No celular** | Ser o assistente do aparelho e aparecer sobre outros aplicativos |

A chave da casa é criada no seu perfil do Home Assistant, aba **Segurança**. Prefira um usuário **sem administrador**.

### Satélite da sua casa

Em **Voz**, ligue **Ouvir pela casa** e **Falar com a voz da casa**. O áudio vai para o assistente preferido (Assist),
que devolve o texto, e a voz da resposta também vem de lá. É o caminho que o aplicativo Companion usa, com uma
diferença: aqui a casa só transcreve, e o texto passa pelo bloqueio de portões antes de virar pedido.
O Home Assistant não lista o celular como um aparelho satélite, então ele não recebe avisos nem temporizadores.

### Assistente do celular

Em **No celular**, toque em **Usar como assistente** e escolha a BruninhaAI na tela do Android. No Samsung, o botão
lateral é outro ajuste: **Configurações > Recursos avançados > Botão lateral > Manter pressionado > Assistente
digital**. Os nomes mudam um pouco conforme a versão. Com o celular bloqueado, ela pede o desbloqueio antes de ouvir.

### Sobre outros aplicativos

O **botão flutuante** abre um cartão por cima do que você estiver usando. O Android exige a permissão **Aparecer por
cima** e uma notificação fixa. O botão não ouve nada sozinho: o microfone só liga depois do toque.
Para desligar, arraste o botão até o X. Há também um atalho para as **Configurações rápidas**.

## Como um pedido anda

1. **Bloqueio de portões**: portão, porta, garagem, tranca e fechadura param aqui. Nada é enviado.
2. **Pedido da casa** ("liga a luz") vai só ao Home Assistant: primeiro as frases prontas, depois o agente escolhido.
   Se falhar, ela diz que falhou. O pedido não passa para a IA de conversa.
3. **O resto** é tentado como frase pronta da casa (para as frases que você criou) e depois vai ao provedor de IA.
   Essa IA só conversa: não tem como acionar nada.

"Mas a casa não confirmou" quer dizer que o agente **disse** que fez, e o Home Assistant não mostrou mudança. Confira.

## Segurança

- **Chaves**: cifradas com uma chave do cofre do Android (Keystore), que não sai do aparelho. Não aparecem na tela
  depois de salvas e ficam fora de backup. Cada uma só vai ao endereço para o qual foi salva: mudou o endereço, é
  preciso pôr a chave de novo.
- **Sem criptografia (http)**: só na rede local, com aviso. Para usar fora de casa, use um endereço `https`.
- **Certificado próprio** (autoassinado) não é aceito.
- **Portões e fechaduras**: não há opção de liberar no celular.

### O que o bloqueio não garante

- Ele é por palavras. Um script, uma cena ou um apelido com nome inocente que abre o portão **não** é reconhecido.
  A proteção de verdade é **não expor** portões, portas e fechaduras ao Assist. Se a casa tiver algum, o teste de
  conexão avisa.
- O agente do Home Assistant recebe o seu pedido e os aparelhos expostos, com nome e estado.
- Quem estiver com o celular desbloqueado na mão pode dar pedidos à casa.
- O provedor de IA recebe o que você conversa. Chaves, senhas rotuladas, cartões, CPF e e-mails reconhecidos pelo
  formato são ocultados antes. Nome, endereço e o resto não são.
- A transcrição do Android costuma usar o serviço de voz do fabricante ou do Google, pela internet. Em **Voz** dá
  para pedir a transcrição sem internet ou usar a da casa.

## Ainda não faz

- **Chamar pelo nome** com o aplicativo sempre ouvindo. Exige um serviço permanente com o microfone aberto, que gasta
  bateria, mostra o aviso de microfone o tempo todo e que o Samsung pode encerrar. O caminho previsto é um detector
  que roda no próprio aparelho (microWakeWord ou openWakeWord) e só então liga a transcrição.
- O que depende do PC: abrir programas, ler a tela, modo Piloto e modo Visão.
- Do que já existe no PC: scripts temporários, personalidade ajustável, modelos reservas, lembretes, memória entre
  sessões e voz do dono. A conversa some ao fechar o aplicativo.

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
| `voz` | Ouvir e falar |
| `sistema` | Assistente do aparelho, botão flutuante e atalho |
| `ui` | Telas |
