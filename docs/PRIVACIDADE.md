# Privacidade

O BruninhaAI roda no seu PC e o projeto não tem servidor próprio, conta nem estatísticas
de uso. Mas várias funções usam serviços de terceiros. Esta página diz quais.

## O que sai do seu PC

| Função | O que é enviado | Para quem | Como evitar |
| --- | --- | --- | --- |
| Reconhecimento de voz padrão | **Todo o áudio do microfone enquanto ele está ligado**, inclusive o dito sem chamar a assistente | Google (Chrome) ou Microsoft (Edge) | Nas configurações da tela da assistente, Reconhecimento de voz > Servidor de voz (Whisper) |
| Voz da resposta padrão | O texto da resposta | Microsoft, pelo serviço de voz do Edge, usado de forma não oficial (`edge-tts`) | Voz privada, no menu do ícone perto do relógio |
| Conversa e comandos da casa | A frase transcrita | Seu Home Assistant e o agente configurado nele | Usar um agente local no Home Assistant |
| Modelo próprio (tarefas do PC, falha do Home Assistant) | A conversa, os resultados das ferramentas e os fatos que você pediu para lembrar | O provedor escolhido | Modelo local com o Ollama |
| Modo Pilot e controle da tela | Texto e nomes de botões da janela em uso | O provedor escolhido, se for por assinatura; os grátis só com `CLOUD_FREE_ALLOW_PRIVATE=true` | Não usar o Pilot com dados sensíveis abertos |
| Câmera e clique "por imagem" | Nada, por padrão: usa o modelo local. Com `VISION_ALLOW_CLOUD=true`, a imagem da câmera ou da janela | O provedor escolhido; sem um escolhido, NVIDIA e OpenRouter | Não ligar `VISION_ALLOW_CLOUD` |
| Pesquisa na internet e clima | A pesquisa; a cidade | O buscador; Open-Meteo | Não pedir |
| E-mail e agenda (opcionais) | O que for lido vai também ao modelo que responde | Google e o provedor escolhido, com a mesma regra da tela para os grátis | Não configurar |
| Primeira execução | Só o pedido de download dos modelos | Hugging Face e outros repositórios | - |

Chaves, senhas rotuladas, códigos, números de cartão e CPF reconhecíveis são ocultados antes de
ir ao modelo. É um filtro por formato: reduz o risco, não garante. As regras e os limites estão em
[Segurança contra os provedores de modelo](SEGURANCA_MODELOS.md).

Avise quem mora com você ou visita sua casa: um microfone sempre ligado também ouve as
outras pessoas.

## Limites conhecidos

- **OmniRoute.** Se o OmniRoute já estiver no ar quando o programa da bandeja abre, ele confere
  se quem atende na porta 20128 é mesmo o OmniRoute; se não reconhecer, não usa a chave. A
  conferência é só nesse momento: não cobre um programa que tome a porta depois, nem o servidor
  iniciado sem a bandeja. Com `OMNIROUTE_URL` definido, vale o endereço que você escolheu.
- **Código escrito por IA (self-dev).** Os testes rodam sem as suas chaves no ambiente e com uma
  pasta de usuário vazia, mas não é uma caixa isolada: o código roda com o seu usuário do Windows.

**Nome neutro não protege.** A recusa de portões, portas, garagens e fechaduras olha as palavras da frase. Um aparelho desse tipo com um nome que não diz o que ele é passa por ela. Por isso, não o exponha ao Assist.\n\n## O que fica guardado no PC

Em `%USERPROFILE%\.openjarvis`, sem criptografia:

- `cloud-keys.env`: chaves e o token do Home Assistant;
- `ultron_history.jsonl`: conversas, sem apagar sozinho;
- `ultron.db`: ações feitas (as 5.000 últimas), lembretes e fatos lembrados;
- `model_guard.db`: recusas de segurança e contagem de uso por provedor, sem frases nem argumentos;
- `app_usage.db`: tempo de uso por programa, sem títulos de janelas;
- `voiceid`: o perfil da voz do dono, que é um dado biométrico.

Em `%USERPROFILE%\ultron\chrome-hud` fica o perfil de navegador da janela da assistente. Ele
também guarda **conversas** e preferências da tela.

As portas do satélite só atendem em `127.0.0.1` (este PC) por padrão; abri-las exige
`SATELLITE_BIND_ADDRESS`. O satélite escreve no registro dele as frases e respostas; confira antes de compartilhar.
Os trechos de áudio da palavra de ativação só são gravados se você ligar essa opção.

## Apagar tudo

1. Rode o `uninstall.ps1`: ele remove o programa e as chaves que o instalador gravou, mas
   **mantém** as conversas da pasta de dados e o perfil de voz. No fim, pergunta se deve apagar
   o perfil de navegador `%USERPROFILE%\ultron\chrome-hud`; com `-Yes`, ele é mantido.
2. Apague a pasta `%USERPROFILE%\.openjarvis`, e a `chrome-hud` acima, se ainda existir.
3. No Home Assistant, revogue o token da assistente no seu perfil, em Segurança.
4. O que já foi enviado a terceiros segue as regras de cada um.
