# Segurança

## Relatar uma falha

Use **Security > Report a vulnerability** nesta página do GitHub: o relato fica privado.
Se a opção não aparecer, abra uma issue dizendo só que quer relatar uma falha, sem
detalhes, e combinamos um canal. Não inclua tokens nem dados de outras pessoas.

Este é um projeto pessoal, sem prazo garantido de resposta. Só a versão mais recente
da `main` recebe correções. Falha também presente no
[OpenUltron](https://github.com/codeWithNitish01/OpenUltron) ou no
[GLaSSIST](https://github.com/SmolinskiP/GLaSSIST) deve ser avisada a eles.

## O que a assistente pode fazer no seu PC

Ela clica, digita, abre programas e lê páginas, com as permissões do seu usuário do
Windows. Trate-a como alguém sentado no seu computador.

- **Não exponha as portas à internet nem a redes de convidados.** O servidor (8000) e a
  tela (5173) são só para o próprio PC. No satélite, a 8766 e a 6053 não têm senha: se
  você as abrir para a rede, libere-as no firewall apenas para o Home Assistant.
- **Páginas e e-mails podem tentar dar ordens ao modelo.** Há avisos ao modelo e
  confirmação para ações de risco, mas nenhuma dessas barreiras é completa. Não deixe o
  modo Pilot ligado sem olhar e não o use em banco ou com dados sensíveis abertos.
- **Qualquer voz no ambiente pode chamá-la.** O reconhecimento da voz do dono reduz
  isso, mas não é uma fechadura.
- **Portões, portas, garagens e fechaduras**: a proteção real é não expô-los ao Assist, o
  assistente do Home Assistant. A recusa da assistente é um filtro de palavras, só uma
  proteção extra: pode falhar com uma transcrição errada ou um apelido do aparelho. No
  computador ela só cai se você liberar nos ajustes (vem bloqueado). No
  satélite, ela vale no modo WebSocket e não é garantida no modo ESPHome.
- **O token do Home Assistant** fica em texto simples em
  `%USERPROFILE%\.openjarvis\cloud-keys.env`. Crie um só para a assistente, com um usuário
  que não seja administrador, e apague-o no Home Assistant se o PC for perdido.
- **Mudar o próprio código** (`ULTRON_SELF_DEV`) vem desligado. Mantenha assim.

**Nome neutro não protege.** A recusa de portões, portas, garagens e fechaduras olha as palavras da frase. Um aparelho desse tipo com um nome que não diz o que ele é passa por ela. Por isso, não o exponha ao Assist.\n\n## Antes de publicar uma mudança

```
python scripts/verifica_segredos.py --termos C:\caminho\fora-do-repositorio\termos.txt
```

O arquivo de termos é seu e opcional: nomes, endereço de casa, nome da rede Wi-Fi, um por
linha. Se um segredo já foi publicado, **revogue-o primeiro**; apagar o arquivo ou o
commit não basta.
