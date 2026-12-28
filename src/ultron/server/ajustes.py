"""Central de configurações: o catálogo único das opções e as rotas que leem e gravam.

Cada opção vive em uma linha do cloud-keys.env. O catálogo alimenta a tela, a tabela de
docs/CONFIGURACAO.md (``python -m ultron.server.ajustes``) e o teste que confere o .env.example.

Segredos entram e nunca saem: a leitura só diz se estão configurados. Portões, trancas e
fechaduras vêm bloqueados; liberar é uma escolha, confirmada na tela.
"""

from __future__ import annotations

import logging
import re
import sys
import threading
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

import httpx
from fastapi import APIRouter, HTTPException, Request

from ultron.server import brand

logger = logging.getLogger(__name__)

GRUPOS = (
    ("casa", "Casa", "A ligação com o Home Assistant. É opcional."),
    ("assistente", "Assistente", "Como ela se chama e como conversa."),
    ("voz", "Voz e ouvido", "Como ela ouve e fala, e para onde vai o áudio."),
    ("aparencia", "Aparência", "O orbe, as cores e o papel de parede."),
    ("tela", "Tela", "O monitor pode acender quando você chama."),
    ("computador", "Computador", "O que ela pode fazer neste PC."),
    ("privacidade", "Privacidade", "O que sai do PC e o que fica guardado."),
    ("avancado", "Avançado", "Modelos próprios, e-mail e detalhes técnicos."),
)


@dataclass(frozen=True)
class Opcao:
    chave: str
    rotulo: str
    ajuda: str
    tipo: str  # liga, texto, nome, nomes, cor, numero, escolha, endereco, evento, pastas, segredo
    grupo: str
    padrao: str = ""  # o que vale sem nada gravado
    exemplo: str | None = None  # valor no .env.example, quando não é o padrão
    escolhas: tuple[tuple[str, str], ...] = ()
    minimo: int | None = None
    maximo: int | None = None
    unidade: str = ""
    reiniciar: bool = False
    aviso: str = ""  # mostrado, e confirmado pela pessoa, antes de sair do padrão
    detalhe: bool = False  # fica em "Mais opções"
    so_arquivo: bool = False  # técnica: só no cloud-keys.env e na documentação
    exporta: bool = True
    invertida: bool = False  # a linha do arquivo diz o contrário do rótulo
    onde: str = "arquivo"  # ou "windows"


_SIM = {"1", "true", "yes", "on", "sim"}
_POLITICA = (
    ("", "Automático"),
    ("gratis", "Grátis: não recebe tela, arquivos, e-mail nem agenda"),
    ("assinatura", "Assinatura: recebe esses dados, sem os segredos reconhecidos"),
)
_SAI = "Passa a sair do PC: "


def _politica(sufixo: str, nome: str) -> Opcao:
    return Opcao(
        f"CLOUD_POLICY_{sufixo}", f"Confiança em: {nome}",
        "Automático usa a regra segura para este serviço.", "escolha", "privacidade",
        escolhas=_POLITICA, detalhe=True,
        aviso=f"{_SAI}como assinatura, {nome} pode receber o texto da tela, a área de "
        "transferência, arquivos, e-mails e agenda quando um pedido seu precisar deles.",
    )


def _chave(chave: str, nome: str, ajuda: str = "") -> Opcao:
    return Opcao(chave, nome, ajuda or "Chave da sua conta neste serviço.", "segredo", "avancado", reiniciar=True)


CATALOGO: tuple[Opcao, ...] = (
    # Assistente
    Opcao("ASSISTANT_NAME", "Nome", "Como ela se apresenta e a palavra que a chama.", "nome", "assistente",
          brand.DEFAULT_NAME, minimo=2, maximo=24),
    Opcao("ASSISTANT_PRODUCT_NAME", "Nome do programa", "Aparece nos títulos e no atalho. Acompanha o nome: Luna vira LunaAI.", "nome",
          "assistente", brand.DEFAULT_PRODUCT, minimo=2, maximo=24),
    Opcao("ASSISTANT_WAKE_ALIASES", "Outros jeitos de chamar",
          "Se ela não entende o nome, escreva como ele costuma ser ouvido, separado por vírgulas.",
          "nomes", "assistente", maximo=10),
    Opcao("ASSISTANT_COLOR", "Cor", "A cor do orbe, do ícone e dos destaques.", "cor", "assistente",
          brand.DEFAULT_COLOR),
    Opcao("ASSISTANT_PERSONALITY", "Personalidade", "O jeito de conversar.", "escolha", "assistente",
          "calorosa", escolhas=(("calorosa", "Calorosa: próxima e natural"),
                                ("direta", "Direta: só o necessário"),
                                ("divertida", "Divertida: mais leve e brincalhona"))),
    Opcao("HOME_ASSISTANT_LANGUAGE", "Idioma", "O idioma das conversas e dos pedidos para a casa.", "escolha",
          "assistente", "pt-BR", escolhas=(("pt-BR", "Português do Brasil"), ("en", "Inglês")), reiniciar=True),
    Opcao("DEFAULT_CITY", "Sua cidade", "Usada em “como está o tempo?”. Vazia, ela pergunta.", "texto",
          "assistente", maximo=100),
    # Voz e ouvido
    Opcao("ULTRON_VOICE", "Voz dela",
          "As do Google soam mais naturais, demoram um pouco mais e precisam da Chave do Google Gemini. "
          "Se o limite de uso acabar, ela fala com a Francisca.", "escolha", "voz", "pt-BR-FranciscaNeural",
          escolhas=(("pt-BR-FranciscaNeural", "Francisca (Microsoft)"), ("pt-BR-AntonioNeural", "Antônio (Microsoft)"),
                    ("en-US-ChristopherNeural", "Christopher, inglês (Microsoft)"),
                    ("gemini:Sulafat", "Sulafat (Google)"), ("gemini:Aoede", "Aoede (Google)"),
                    ("gemini:Leda", "Leda (Google)"), ("gemini:Kore", "Kore (Google)"))),
    Opcao("ASSISTANT_ONLY_MY_VOICE", "Só a minha voz",
          "Ignora outras pessoas e a TV. Liga sozinha quando você grava a sua voz na tela da assistente.",
          "liga", "voz"),  # vazio: ligada se há voz gravada (voice_id.only_mine)
    Opcao("ASSISTANT_FOLLOW_UP_S", "Continuar a conversa",
          "Depois de responder, por quanto tempo ela ouve sem você repetir o nome.", "numero", "voz", "8",
          minimo=0, maximo=60, unidade="segundos"),
    Opcao("HOME_ASSISTANT_STT", "Ouvir pelo Home Assistant",
          "Fora do modo Navegador, a fala é entendida pelo reconhecimento escolhido no Home Assistant.",
          "liga", "voz", "1"),
    # Casa
    Opcao("HOME_ASSISTANT_URL", "Endereço do Home Assistant", "O mesmo que você usa no navegador.",
          "endereco", "casa", exemplo="http://homeassistant.local:8123", maximo=200),
    Opcao("ASSISTANT_LOCKS", "Portões, trancas e fechaduras",
          "Vem bloqueado. Liberado, só vale falando ou digitando neste PC, e quem aciona é o Home "
          "Assistant, nunca o modelo de IA.", "escolha", "casa", exporta=False,
          escolhas=(("", "Bloqueado"),
                    ("frase", "Só com a frase e a palavra-chave que eu criei no Home Assistant"),
                    ("tudo", "Permitir tudo, com um \"sim\" antes de abrir ou fechar")),
          aviso="Quem estiver perto do microfone, ou uma gravação, pode conseguir abrir sua casa. "
          "Confira sempre com os olhos se abriu ou fechou."),
    Opcao("HOME_ASSISTANT_TOKEN", "Chave do Home Assistant",
          "No Home Assistant: seu perfil > Segurança > Tokens de acesso de longa duração.", "segredo", "casa"),
    Opcao("HOME_ASSISTANT_AGENT", "Assistente da casa",
          "Quem responde quando a frase não é um comando simples.", "texto", "casa",
          exemplo="", maximo=100),
    Opcao("HOME_ASSISTANT_FALLBACK_AGENTS", "Assistentes reservas",
          "Tentados em ordem quando o principal falha, separados por vírgula.", "texto", "casa", maximo=300,
          exemplo="", detalhe=True),
    Opcao("HOME_ASSISTANT_EVENT_LISTENING", "Aviso ao começar a ouvir",
          "Evento enviado ao Home Assistant, para acender luzes. Crie nele uma automação com este evento.",
          "evento", "casa", "assistant_listening", detalhe=True),
    Opcao("HOME_ASSISTANT_EVENT_DONE", "Aviso ao terminar", "Evento enviado no fim da conversa.",
          "evento", "casa", "assistant_done", detalhe=True),
    Opcao("HOME_ASSISTANT_EVENT_CALLED", "Aviso de conversa começando",
          "Evento enviado quando você chama, por qualquer microfone, para a casa pausar a música.",
          "evento", "casa", "assistant_called", detalhe=True),
    Opcao("HOME_ASSISTANT_EVENT_FREE", "Aviso de conversa encerrada",
          "Evento enviado depois da resposta falada, para a música voltar.",
          "evento", "casa", "assistant_free", detalhe=True),
    # Aparência
    Opcao("ASSISTANT_ORB", "Orbe ao chamar", "Mostra o orbe flutuando quando você chama.", "liga",
          "aparencia", "1"),
    Opcao("ASSISTANT_ORB_POSITION", "Posição do orbe", "Onde ele aparece na tela.", "escolha", "aparencia",
          "centro", escolhas=(("centro", "Centro"), ("direita", "Canto inferior direito"),
                              ("esquerda", "Canto inferior esquerdo"))),
    Opcao("ASSISTANT_WINDOW_MAX", "Abrir maximizada", "A janela dela ocupa a tela toda ao iniciar.", "liga",
          "aparencia", "1"),
    Opcao("ASSISTANT_WALLPAPER_DIR", "Pasta das imagens do papel de parede", "Vazia, usa a pasta de configuração.",
          "texto", "aparencia", maximo=300, so_arquivo=True, exemplo=""),
    Opcao("ASSISTANT_ORB_SIZE", "Tamanho do orbe", "100 é o tamanho normal.", "numero", "aparencia", "100",
          minimo=25, maximo=300, unidade="%"),
    Opcao("ASSISTANT_ORB_MONITOR", "Monitor do orbe", "Para quem usa mais de uma tela.", "escolha", "aparencia",
          escolhas=(("", "O principal"), ("mouse", "Onde está o mouse"), ("2", "Segundo"), ("3", "Terceiro"))),
    Opcao("ASSISTANT_WALLPAPER", "Área de trabalho com o mesmo fundo da IA",
          "O papel de parede fica igual à tela dela, na cor escolhida, e o orbe surge no meio ao chamar. Desligar volta ao anterior.", "liga", "aparencia", "0"),
    # Tela
    Opcao("ASSISTANT_SCREEN_WAKE", "Acender a tela ao chamar",
          "Liga o monitor quando você chama e apaga de novo depois.", "liga", "tela", "0"),
    Opcao("ASSISTANT_SCREEN_OFF_S", "Apagar depois de",
          "Só apaga se foi ela que acendeu e ninguém mexeu no PC.", "numero", "tela", "15", minimo=5,
          maximo=600, unidade="segundos"),
    # Computador
    Opcao("iniciar_com_windows", "Iniciar com o Windows", "Ela já fica pronta quando você liga o PC.", "liga",
          "computador", "0", exporta=False, onde="windows"),
    Opcao("ULTRON_DISABLE_DESKTOP_CONTROL", "Permitir clicar e digitar",
          "Ela usa os botões e campos dos programas quando você pede. Desligada, só abre programas.", "liga",
          "computador", "1", invertida=True),
    Opcao("ASSISTANT_PILOT", "Permitir o Modo Piloto",
          "Ela usa o mouse e o teclado sozinha, em vários passos. Esc duas vezes para.", "liga", "computador",
          "0", aviso="Ela passa a agir em sequência no seu PC, e o texto da janela aberta pode ir ao "
          "modelo de IA escolhido. Feche antes o que for sensível."),
    Opcao("ASSISTANT_VISION", "Permitir o Modo Visão",
          "Ela usa a câmera para responder sobre o que você mostra.", "liga", "computador", "0",
          aviso="A câmera poderá ser ligada pela tela ou por voz. A imagem fica neste PC, salvo se "
          "“Enviar imagens à nuvem”, em Privacidade, também estiver ligado."),
    # Privacidade
    Opcao("VISION_ALLOW_CLOUD", "Enviar imagens à nuvem",
          "Para entender melhor a câmera e a tela. Desligada, usa só o modelo deste PC.", "liga",
          "privacidade", "0", aviso=f"{_SAI}imagens da câmera e da janela aberta, para o serviço de IA "
          "escolhido ou, sem um escolhido, para NVIDIA e OpenRouter."),
    Opcao("CLOUD_FREE_ALLOW_PRIVATE", "Dados pessoais em serviços grátis",
          "Alguns pedidos, como clicar em algo da tela, só funcionam bem com serviços grátis se isto "
          "estiver ligado.", "liga", "privacidade", "0",
          aviso=f"{_SAI}texto da tela, área de transferência, arquivos, e-mails e agenda, para serviços "
          "grátis, que podem guardar ou usar esses dados."),
    Opcao("ASSISTANT_DEBUG_TRANSCRIPTS", "Anotar o que foi ouvido",
          "Guarda neste PC as frases ditas a ela, a gravação e o motivo de cada fala ignorada, só para descobrir um problema.", "liga",
          "privacidade", "0", detalhe=True,
          aviso="As frases ditas perto do microfone ficam gravadas em um arquivo neste PC."),
    Opcao("OPENJARVIS_WORKSPACE", "Pastas que ela pode ler",
          "Para a tela Fontes de dados. Separe com ponto e vírgula; vazia, nenhuma.", "pastas",
          "privacidade", maximo=1000, detalhe=True, exporta=False,
          aviso="O conteúdo dessas pastas pode ser usado nas respostas e ir ao modelo de IA escolhido. "
          "Aponte só o necessário."),
    _politica("OMNIROUTE", "OmniRoute"),
    _politica("GOOGLE", "Google Gemini"),
    _politica("NVIDIA", "NVIDIA"),
    _politica("OPENROUTER", "OpenRouter"),
    _politica("OPENAI", "OpenAI"),
    _politica("ANTHROPIC", "Anthropic"),
    _politica("GLM", "Z.ai (GLM)"),
    _politica("DEEPSEEK", "DeepSeek"),
    _politica("CUSTOM", "outro servidor"),
    # Avançado
    Opcao("ULTRON_PROVIDER", "Serviço de IA", "Usado nas tarefas do PC e quando o Home Assistant não responde.",
          "escolha", "avancado", escolhas=(
              ("", "Automático (OmniRoute, se instalado, ou o modelo deste PC)"), ("gemini", "Google Gemini"),
              ("openai", "OpenAI"), ("claude", "Anthropic Claude"), ("glm", "Z.ai (GLM)"),
              ("deepseek", "DeepSeek"), ("openrouter", "OpenRouter"), ("nvidia", "NVIDIA"),
              ("custom", "Outro servidor")), reiniciar=True,
          aviso=f"{_SAI}suas conversas com ela, para o serviço escolhido."),
    Opcao("ULTRON_BRAIN_MODEL", "Modelo", "Vazio usa o recomendado para o serviço.", "texto", "avancado",
          maximo=120, reiniciar=True),
    _chave("GEMINI_API_KEY", "Chave do Google Gemini"),
    _chave("OPENAI_API_KEY", "Chave da OpenAI"),
    _chave("ANTHROPIC_API_KEY", "Chave da Anthropic"),
    _chave("ZAI_API_KEY", "Chave da Z.ai (GLM)"),
    _chave("DEEPSEEK_API_KEY", "Chave da DeepSeek"),
    _chave("OPENROUTER_API_KEY", "Chave do OpenRouter"),
    _chave("NVIDIA_API_KEY", "Chave da NVIDIA"),
    Opcao("ULTRON_API_BASE", "Endereço do outro servidor", "Só para “Outro servidor”.", "endereco", "avancado",
          maximo=200, reiniciar=True, exporta=False,
          aviso="As conversas passam a ir para este endereço. Se ele for outra máquina, a chave atual é "
          "apagada: cole a nova em seguida."),
    _chave("ULTRON_API_KEY", "Chave do outro servidor"),
    Opcao("GMAIL_ADDRESS", "Gmail", "Para ela ler e rascunhar e-mails.", "texto", "avancado", maximo=120,
          exporta=False, reiniciar=True,
          aviso="Os e-mails que você pedir para ler também vão ao modelo de IA que responde."),
    _chave("GMAIL_APP_PASSWORD", "Senha de app do Gmail",
           "Crie em myaccount.google.com/apppasswords. Não é a senha da conta."),
    _chave("GOOGLE_CALENDAR_ICS", "Endereço secreto da agenda", "O link iCal particular do Google Agenda."),
    # Só no arquivo
    Opcao("ULTRON_REPLY_LANGUAGE", "Idioma das respostas", "Acompanha a opção Idioma. Vazio responde em inglês.",
          "texto", "avancado", exemplo="Brazilian Portuguese", so_arquivo=True, reiniciar=True),
    Opcao("ULTRON_STT_LANGUAGE", "Idioma do reconhecimento de voz", "Acompanha a opção Idioma.", "texto",
          "avancado", "en", exemplo="pt", so_arquivo=True, reiniciar=True),
    Opcao("CLOUD_EXTRA_HOSTS", "Outro endereço para um serviço", "Ex.: openai=host.exemplo", "texto",
          "privacidade", so_arquivo=True, reiniciar=True),
    Opcao("CLOUD_DAILY_CALLS", "Pedidos por dia a cada serviço",
          "Vazio: 1500 nos grátis e 3000 nos de assinatura. 0 tira o limite.", "numero", "privacidade",
          so_arquivo=True),
    Opcao("CLOUD_DAILY_CHARS", "Caracteres por dia a cada serviço",
          "Vazio: 20 milhões nos grátis e 40 milhões nos de assinatura. 0 tira o limite.", "numero",
          "privacidade", so_arquivo=True),
    Opcao("CLOUD_MAX_BYTES", "Tamanho máximo de uma resposta", "Vazio: 32 MB.", "numero", "privacidade",
          so_arquivo=True, reiniciar=True),
    Opcao("CLOUD_MAX_SECONDS", "Tempo máximo de uma resposta", "Vazio: 300 segundos.", "numero",
          "privacidade", so_arquivo=True, reiniciar=True),
    Opcao("ULTRON_API_PORT", "Porta do servidor", "Vazio escolhe sozinho.", "numero", "avancado",
          so_arquivo=True, reiniciar=True),
    Opcao("ULTRON_HUD_PORT", "Porta da tela", "Vazio escolhe sozinho.", "numero", "avancado",
          so_arquivo=True, reiniciar=True),
    Opcao("OPENJARVIS_CORS_ORIGINS", "Outras telas liberadas", "Endereços exatos. Substitui a lista padrão.",
          "texto", "avancado", so_arquivo=True, reiniciar=True),
    Opcao("ULTRON_ALLOWED_ORIGINS", "Outras telas na conversa por voz", "A mesma regra da anterior.", "texto",
          "avancado", so_arquivo=True, reiniciar=True),
    Opcao("SATELLITE_BIND_ADDRESS", "Rede do satélite",
          "Vazio: só este PC. Outro valor abre portas sem senha; leia satellite/README.md.", "texto",
          "avancado", so_arquivo=True, reiniciar=True),
)
POR_CHAVE = {o.chave: o for o in CATALOGO}
DA_TELA = {o.chave: o for o in CATALOGO if not o.so_arquivo}


# -- validação -------------------------------------------------------------------


def _endereco(texto: str, caminho: bool) -> str:
    texto = texto.rstrip("/")
    try:
        partes = urlsplit(texto)
        partes.port  # noqa: B018 - levanta ValueError numa porta inválida
    except ValueError:
        raise ValueError("Endereço inválido.") from None
    if partes.scheme not in ("http", "https") or not partes.hostname:
        raise ValueError("Comece com http:// ou https://")
    if "@" in partes.netloc:
        raise ValueError("Não coloque usuário nem senha no endereço.")
    if partes.query or partes.fragment or (partes.path and not caminho) or re.search(r"[\s\\]", texto):
        raise ValueError("Use só o endereço e a porta, como http://homeassistant.local:8123")
    return texto


def validar(opcao: Opcao, valor: Any) -> str:
    """O valor pronto para a pessoa ler; ValueError com um texto que a tela pode mostrar."""
    if isinstance(valor, bool):
        valor = "1" if valor else "0"
    if isinstance(valor, int):
        valor = str(valor)
    if not isinstance(valor, str):
        raise ValueError("Valor inválido.")
    valor = valor.strip()
    if not valor.isprintable() or '"' in valor:
        raise ValueError("Não use aspas nem quebras de linha.")
    if opcao.tipo == "segredo":
        if opcao.chave == "GMAIL_APP_PASSWORD":
            valor = valor.replace(" ", "")
        if not valor or len(valor) > 4096 or re.search(r"\s", valor):
            raise ValueError("Cole a chave inteira, sem espaços.")
        return valor
    if opcao.tipo == "liga":
        if valor.lower() not in _SIM | {"0", "false", "no", "off", "nao", "não"}:
            raise ValueError("Escolha ligado ou desligado.")
        return "1" if valor.lower() in _SIM else "0"
    if opcao.tipo == "escolha":
        if valor not in [v for v, _ in opcao.escolhas]:
            raise ValueError("Escolha uma das opções da lista.")
        return valor
    if opcao.tipo == "nome":
        nome = brand._valid(valor)
        if not nome:
            raise ValueError("Use de 2 a 24 letras, números ou espaços.")
        if opcao.chave == "ASSISTANT_NAME" and not brand.can_be_name(nome):
            raise ValueError("Essa palavra é comum demais para ser o nome. Escolha outra.")
        return nome
    if opcao.tipo == "nomes":
        nomes = [n.strip() for n in valor.split(",") if n.strip()]
        if len(nomes) > (opcao.maximo or 10):
            raise ValueError(f"Use no máximo {opcao.maximo} nomes.")
        for n in nomes:
            if not brand.can_be_name(n):
                raise ValueError(f"“{n[:30]}” não serve: use de 2 a 24 letras e evite palavras comuns.")
        return ",".join(brand._valid(n) for n in nomes)
    if opcao.tipo == "cor":
        if not brand._hex(valor):
            raise ValueError("Escolha uma cor.")
        return brand._hex(valor)
    if opcao.tipo == "numero":
        if not re.fullmatch(r"[0-9]{1,9}", valor):
            raise ValueError("Digite um número inteiro.")
        n = int(valor)
        if (opcao.minimo is not None and n < opcao.minimo) or (opcao.maximo is not None and n > opcao.maximo):
            raise ValueError(f"Use de {opcao.minimo} a {opcao.maximo}.")
        return str(n)
    if opcao.tipo == "evento":
        if not re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", valor):
            raise ValueError("Use só letras sem acento, números, ponto, hífen e _.")
        return valor
    if opcao.maximo and len(valor) > opcao.maximo:
        raise ValueError(f"Use até {opcao.maximo} caracteres.")
    if opcao.tipo == "endereco" and valor:
        return _endereco(valor, caminho=opcao.chave != "HOME_ASSISTANT_URL")
    if opcao.tipo == "pastas":
        pastas = [p.strip() for p in valor.split(";") if p.strip()]
        for p in pastas:
            caminho = Path(p)
            if not caminho.is_absolute() or not caminho.is_dir():
                raise ValueError(f"Não achei a pasta {p[:80]}")
            caminho = caminho.resolve()
            if caminho == Path(caminho.anchor) or Path.home().resolve().is_relative_to(caminho):
                raise ValueError("Escolha uma pasta menor, não o disco nem a pasta do usuário inteira.")
        return ";".join(pastas)
    return valor


# -- leitura e gravação ----------------------------------------------------------


def _guardado(chave: str) -> str:
    return brand._from_file(chave) or brand.setting(chave)  # o arquivo vale mais


def valor_atual(opcao: Opcao) -> str:
    """O que vale agora. Nunca chame para mostrar um segredo."""
    if opcao.onde == "windows":
        return "1" if _inicia_com_windows() else "0"
    cru = _guardado(opcao.chave)
    if not cru and opcao.chave == "ASSISTANT_ONLY_MY_VOICE":
        # Sem escolha gravada, vale se já existe uma voz gravada (a regra de voice_id).
        from ultron import voice_id

        return "1" if voice_id.only_mine() else "0"
    if not cru:
        return opcao.padrao
    if opcao.tipo == "liga":
        return "1" if (cru.lower() in _SIM) != opcao.invertida else "0"
    if opcao.tipo in ("escolha", "cor", "numero", "nome", "evento"):
        try:
            return validar(opcao, cru)
        except ValueError:
            return cru if opcao.chave.startswith("CLOUD_POLICY_") else opcao.padrao
    return cru


def estado() -> dict[str, Any]:
    """O que GET devolve: textos, valores e, dos segredos, só se estão configurados."""
    opcoes = []
    for o in DA_TELA.values():
        item = asdict(o)
        for interno in ("exemplo", "so_arquivo", "invertida", "exporta", "onde"):
            del item[interno]
        if o.tipo == "segredo":
            item["configurado"] = bool(_guardado(o.chave))
        else:
            item["valor"] = valor_atual(o)
        opcoes.append(item)
    grupos = [{"id": i, "titulo": t, "ajuda": a} for i, t, a in GRUPOS]
    return {"grupos": grupos, "opcoes": opcoes}


class Invalidos(ValueError):
    def __init__(self, erros: dict[str, str]):
        super().__init__("valores inválidos")
        self.erros = erros


_PT = {"ULTRON_REPLY_LANGUAGE": "Brazilian Portuguese", "ULTRON_STT_LANGUAGE": "pt"}
_EN = {"ULTRON_REPLY_LANGUAGE": "", "ULTRON_STT_LANGUAGE": "en"}


def salvar(novos: dict[str, Any]) -> dict[str, Any]:
    """Confere tudo antes de gravar qualquer coisa. None apaga (volta ao padrão)."""
    prontos: dict[str, str] = {}
    erros: dict[str, str] = {}
    for chave, valor in novos.items():
        opcao = DA_TELA.get(chave)
        if opcao is None:
            erros[str(chave)[:60]] = "Esta opção não existe."
            continue
        try:
            prontos[chave] = ("" if opcao.tipo == "segredo" else opcao.padrao) if valor is None else validar(opcao, valor)
        except ValueError as exc:
            erros[chave] = str(exc)
    if not erros:
        _chave_do_endereco(prontos, erros)
    if erros:
        raise Invalidos(erros)
    novo = prontos.get("ASSISTANT_NAME")
    if novo and "ASSISTANT_PRODUCT_NAME" not in prontos and brand.product_name() == brand.product_for(brand.name()):
        prontos["ASSISTANT_PRODUCT_NAME"] = brand.product_for(novo)  # o nome do programa acompanha
    antes = {c: valor_atual(POR_CHAVE[c]) for c in ("ASSISTANT_WALLPAPER", "ASSISTANT_COLOR")}
    if "iniciar_com_windows" in prontos:
        try:
            _iniciar_com_windows(prontos["iniciar_com_windows"] == "1")
        except ValueError as exc:
            raise Invalidos({"iniciar_com_windows": str(exc)}) from exc
    linhas = {}
    for chave, valor in prontos.items():
        opcao = DA_TELA[chave]
        if opcao.onde == "arquivo":
            linhas[chave] = ("0" if valor == "1" else "1") if opcao.invertida else valor
    idioma = prontos.get("HOME_ASSISTANT_LANGUAGE")
    if idioma:
        linhas |= _PT if idioma == "pt-BR" else _EN
    if linhas:
        brand.write_keys(linhas)
    depois = {c: valor_atual(POR_CHAVE[c]) for c in antes}
    if depois != antes:
        _papel(antes["ASSISTANT_WALLPAPER"] == "1", depois["ASSISTANT_WALLPAPER"] == "1", depois["ASSISTANT_COLOR"])
    return {"salvas": list(prontos), "reiniciar": any(DA_TELA[c].reiniciar for c in prontos)}


# Todo par endereço + chave das opções: a chave vale só para a máquina em que foi salva.
_PARES = {"HOME_ASSISTANT_URL": "HOME_ASSISTANT_TOKEN", "ULTRON_API_BASE": "ULTRON_API_KEY"}


def _chave_do_endereco(prontos: dict[str, str], erros: dict[str, str]) -> None:
    """A chave antiga nunca vai a um endereço novo (esquema, máquina ou porta)."""
    for endereco, chave in _PARES.items():
        url, salvo = prontos.get(endereco), _guardado(endereco)
        if url is None or prontos.get(chave) or not _guardado(chave):
            continue
        if url and _maquina(url) == _maquina(salvo):
            continue
        if not url:
            prontos[chave] = ""  # sem endereço, a chave não é de ninguém
        elif endereco == "HOME_ASSISTANT_URL":
            if chave not in prontos:
                erros[chave] = "O endereço mudou: cole também a chave criada nesse Home Assistant."
        elif salvo:  # os dois campos são salvos um de cada vez: sai a antiga, a pessoa cola a nova
            prontos[chave] = ""


def _papel(era: bool, ligado: bool, cor: str) -> None:
    """Aplica ou desfaz o papel de parede sem segurar a resposta."""
    if not era and not ligado:
        return

    def trabalho() -> None:
        try:
            from ultron import papel

            papel.aplicar_papel(cor) if ligado else papel.restaurar_papel()
        except Exception as exc:  # noqa: BLE001 - enfeite: nunca derruba o servidor
            logger.warning("Papel de parede não mudou: %s", type(exc).__name__)

    threading.Thread(target=trabalho, daemon=True).start()


# -- iniciar com o Windows ---------------------------------------------------------

_RAIZ = Path(__file__).resolve().parents[3]
_RUN = r"Software\Microsoft\Windows\CurrentVersion\Run"
_RUN_NOME = "Ultron"  # o mesmo valor do instalador e do menu do ícone


def _run_ler() -> str:
    if sys.platform != "win32":
        return ""
    import winreg

    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, _RUN) as k:
            return str(winreg.QueryValueEx(k, _RUN_NOME)[0])
    except OSError:
        return ""


def _run_gravar(comando: str) -> None:
    import winreg

    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, _RUN) as k:
        if comando:
            winreg.SetValueEx(k, _RUN_NOME, 0, winreg.REG_SZ, comando)
        else:
            winreg.DeleteValue(k, _RUN_NOME)


def _nosso(comando: str) -> bool:
    return f"{_RAIZ}\\".lower() in comando.lower()


def _inicia_com_windows() -> bool:
    return _nosso(_run_ler())


def _iniciar_com_windows(ligar: bool) -> None:
    if sys.platform != "win32":
        raise ValueError("Só funciona no Windows.")
    agora = _run_ler()
    if ligar == _nosso(agora):
        return
    if not ligar:
        _run_gravar("")
        return
    if agora:
        raise ValueError("Outra instalação já inicia com o Windows. Desligue lá primeiro.")
    programa = _RAIZ / ".venv" / "Scripts" / "pythonw.exe"
    if not programa.exists():
        raise ValueError("Não achei o programa instalado. Rode o install.ps1.")
    _run_gravar(f'"{programa}" -m ultron.ultron_desktop')


# -- Home Assistant: só leitura ------------------------------------------------------


def _maquina(endereco: str) -> tuple[str, str | None, int | None]:
    p = urlsplit(endereco)
    return p.scheme, p.hostname, p.port


def testar_casa(endereco: Any = None, chave: Any = None) -> dict[str, Any]:
    """Pergunta a versão e os assistentes ao Home Assistant. Não muda nem aciona nada."""

    def falha(texto: str) -> dict[str, Any]:
        return {"ok": False, "mensagem": texto}

    salvo = _guardado("HOME_ASSISTANT_URL").rstrip("/")
    try:
        url = validar(POR_CHAVE["HOME_ASSISTANT_URL"], endereco) if endereco else salvo
        token = validar(POR_CHAVE["HOME_ASSISTANT_TOKEN"], chave) if chave else ""
    except ValueError as exc:
        return falha(str(exc))
    if not url:
        return falha("Escreva o endereço do Home Assistant.")
    if not token:
        token = _guardado("HOME_ASSISTANT_TOKEN")
        # A chave guardada só vai ao endereço para o qual foi guardada.
        if token and _maquina(url) != _maquina(salvo):
            return falha("O endereço mudou: cole a chave também para testar.")
    if not token:
        return falha("Falta a chave do Home Assistant.")
    cabecalho = {"Authorization": f"Bearer {token}"}
    try:
        r = httpx.get(f"{url}/api/config", headers=cabecalho, timeout=6, follow_redirects=False)
        if r.status_code in (401, 403):
            return falha("O Home Assistant respondeu, mas recusou a chave. Crie outra e cole de novo.")
        versao = r.json().get("version") if r.status_code == 200 else None
        if not isinstance(versao, str):
            return falha("Esse endereço respondeu, mas não parece ser o Home Assistant.")
        agentes = []
        r = httpx.get(f"{url}/api/states", headers=cabecalho, timeout=10, follow_redirects=False)
        for e in r.json() if r.status_code == 200 else []:
            if str(e.get("entity_id", "")).startswith("conversation."):
                nome = (e.get("attributes") or {}).get("friendly_name") or e["entity_id"]
                agentes.append({"id": e["entity_id"][:100], "nome": str(nome)[:100]})
    except httpx.TimeoutException:
        return falha("O Home Assistant demorou demais. Ele está ligado e na mesma rede?")
    except httpx.HTTPError:
        return falha("Não achei o Home Assistant nesse endereço. Confira o número e a porta.")
    except (ValueError, AttributeError, TypeError):
        return falha("Esse endereço respondeu, mas não parece ser o Home Assistant.")
    from ultron.engine._safe_http import is_local

    saida: dict[str, Any] = {
        "ok": True, "mensagem": f"Conectado. Home Assistant {versao[:20]}.", "agentes": agentes[:30],
    }
    host = urlsplit(url).hostname or ""
    if url.startswith("http://") and not is_local(host) and not host.startswith("100."):
        saida["aviso"] = "Este endereço usa http fora da sua rede: a chave viaja sem proteção. Prefira https."
    return saida


# -- exportar, importar e apagar -------------------------------------------------------


def exportar() -> dict[str, Any]:
    """O que foi escolhido, sem segredos nem pastas e contas pessoais."""
    valores = {
        o.chave: valor_atual(o)
        for o in DA_TELA.values()
        if o.exporta and o.tipo != "segredo" and _guardado(o.chave)
    }
    from ultron.server import pronuncia

    return {"tipo": "configuracoes-assistente", "versao": 1, "valores": valores, "pronuncia": pronuncia.ler()}


def _afrouxa(opcao: Opcao, novo: str) -> bool:
    """Aceitar este valor de um arquivo daria mais poder ou soltaria mais dados?"""
    if novo == valor_atual(opcao):
        return False
    if opcao.chave == "ASSISTANT_ONLY_MY_VOICE":
        return novo == "0"
    if opcao.chave in ("ULTRON_DISABLE_DESKTOP_CONTROL", "HOME_ASSISTANT_STT"):
        return novo == "1"
    return bool(opcao.aviso) and novo not in ("0", "gratis")


def _para_ler(opcao: Opcao, valor: str) -> str:
    if opcao.tipo == "liga":
        return "Ligado" if valor == "1" else "Desligado"
    return dict(opcao.escolhas).get(valor) or valor or "Vazio"


def importar(dados: Any, confirmar: bool = False) -> dict[str, Any]:
    """Diz o que o arquivo mudaria e o que ficou de fora; só grava com *confirmar*. Um arquivo
    nunca afrouxa a segurança nem leva a chave da casa a outro endereço."""
    valores = dados.get("valores") if isinstance(dados, dict) else None
    if not isinstance(valores, dict) or dados.get("versao") != 1 or len(valores) > 200:
        raise ValueError("Este arquivo não é de configurações da assistente.")
    bons: dict[str, Any] = {}
    mudar: list[dict[str, str]] = []
    fora: list[dict[str, str]] = []
    for chave, valor in valores.items():
        opcao = DA_TELA.get(chave)
        nome = opcao.rotulo if opcao else str(chave)[:60]
        try:
            if opcao is None or opcao.tipo == "segredo" or not opcao.exporta:
                raise ValueError("Não é importada.")
            pronto = validar(opcao, valor)
            if _afrouxa(opcao, pronto):
                raise ValueError("Ignorada por segurança. Se quiser, mude à mão.")
            if (
                chave == "HOME_ASSISTANT_URL"
                and _guardado("HOME_ASSISTANT_TOKEN")
                and _maquina(pronto) != _maquina(_guardado(chave))
            ):
                raise ValueError("Mantive o endereço atual, que já tem uma chave.")
            atual = valor_atual(opcao)
            if pronto != atual:
                bons[chave] = pronto
                mudar.append({"rotulo": nome, "de": _para_ler(opcao, atual), "para": _para_ler(opcao, pronto)})
        except ValueError as exc:
            fora.append({"rotulo": nome, "motivo": str(exc)})
    if dados.get("pronuncia") is not None:
        from ultron.server import pronuncia

        try:
            lista, atual = pronuncia.conferir(dados["pronuncia"]), pronuncia.ler()
            if lista != atual:
                mudar.append({"rotulo": "Pronúncia", "de": f"{len(atual)} palavras", "para": f"{len(lista)} palavras"})
                if confirmar:
                    pronuncia.salvar(lista)
        except ValueError as exc:
            fora.append({"rotulo": "Pronúncia", "motivo": str(exc)})
    feito = salvar(bons) if confirmar and bons else {"salvas": [], "reiniciar": False}
    return {**feito, "mudar": mudar, "fora": fora}


def apagar(o_que: str) -> int:
    """Apaga as conversas ou os fatos lembrados deste PC; devolve quantos itens saíram."""
    from ultron.server import ultron_safety

    if o_que == "historico":
        from ultron.server.ultron_brain import _history_file

        arquivo = _history_file()
        n = len(arquivo.read_text(encoding="utf-8").splitlines()) if arquivo.exists() else 0
        arquivo.unlink(missing_ok=True)
        tabela = "actions"
    elif o_que == "memoria":
        from ultron.memory.store import LocalFactStore

        n = LocalFactStore().clear()
        tabela = "memory"
    else:
        raise ValueError("Escolha o histórico ou a memória.")
    with ultron_safety._lock:
        con = ultron_safety.db()
        try:
            with con:
                n += con.execute(f"DELETE FROM {tabela}").rowcount  # noqa: S608 - nome fixo acima
        finally:
            con.close()
    return n


# -- rotas -----------------------------------------------------------------------------

ajustes_router = APIRouter()


def _entrada(request: Request, muda: bool = True) -> None:
    """As travas das outras rotas. Mudar exige também este PC e, com a trava do dono, o dono."""
    from ultron import owner_lock
    from ultron.server.ultron_brain import _check, _local_only

    _check(request, json_body=muda)
    if muda:
        _local_only(request)
        if owner_lock.locked() and not owner_lock.owner_ok.get():
            raise HTTPException(status_code=403, detail="Só o dono pode mudar as configurações.")


def _fazer(acao, *args):  # noqa: ANN001, ANN002, ANN202
    try:
        return acao(*args)
    except Invalidos as exc:
        raise HTTPException(status_code=400, detail={"erros": exc.erros}) from exc
    except UnicodeError as exc:
        raise HTTPException(status_code=500, detail="O cloud-keys.env não está em UTF-8; nada mudou.") from exc
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except OSError as exc:
        logger.warning("Configurações não gravadas: %s", type(exc).__name__)
        raise HTTPException(status_code=500, detail="Não consegui gravar. Tente de novo.") from exc


@ajustes_router.get("/v1/assistant/settings")
def ler(request: Request) -> dict[str, Any]:
    _entrada(request, muda=False)
    return estado()


@ajustes_router.put("/v1/assistant/settings")
def gravar(request: Request, body: dict[str, Any]) -> dict[str, Any]:
    _entrada(request)
    return _fazer(salvar, body) | estado()


@ajustes_router.post("/v1/assistant/settings/testar-casa")
def rota_testar(request: Request, body: dict[str, Any]) -> dict[str, Any]:
    _entrada(request)
    return testar_casa(body.get("url"), body.get("token"))


@ajustes_router.get("/v1/assistant/settings/exportar")
def rota_exportar(request: Request) -> dict[str, Any]:
    _entrada(request, muda=False)
    return exportar()


@ajustes_router.post("/v1/assistant/settings/importar")
def rota_importar(request: Request, body: dict[str, Any]) -> dict[str, Any]:
    _entrada(request)
    return _fazer(importar, body, body.get("confirmar") is True) | estado()


@ajustes_router.post("/v1/assistant/settings/apagar")
def rota_apagar(request: Request, body: dict[str, Any]) -> dict[str, int]:
    _entrada(request)
    if body.get("confirmar") is not True:
        raise HTTPException(status_code=400, detail="Falta confirmar.")
    return {"apagados": _fazer(apagar, body.get("o_que"))}


# -- documentação ------------------------------------------------------------------------


def _na_tabela(o: Opcao) -> str:
    if o.tipo == "liga":
        padrao = {"1": "ligado", "": "vazio: automático"}.get(o.padrao, "desligado")
    else:
        padrao = f"`{o.padrao}`" if o.padrao else "vazio"
    valores = {
        "liga": "`0` ou `1`" + (" (`1` desliga)" if o.invertida else ""),
        "escolha": ", ".join(f"`{v}`" if v else "vazio" for v, _ in o.escolhas),
        "segredo": "segredo",
        "cor": "`#rrggbb`",
        "numero": f"{o.minimo} a {o.maximo} {o.unidade}".strip() if o.minimo is not None else "número",
    }.get(o.tipo, "texto")
    extra = [t for t, sim in (("reiniciar", o.reiniciar), ("só no arquivo", o.so_arquivo)) if sim]
    chave = f"`{o.chave}`" if o.onde == "arquivo" else "(registro do Windows)"
    return f"| {chave} | {o.rotulo} | {o.ajuda} | {valores} | {padrao} | {', '.join(extra) or '-'} |"


def tabela() -> str:
    partes = []
    for grupo, titulo, _ in GRUPOS:
        partes += [f"### {titulo}", "", "| Variável | Na tela | Para quê | Valores | Padrão | Observação |",
                   "| --- | --- | --- | --- | --- | --- |"]
        partes += [_na_tabela(o) for o in CATALOGO if o.grupo == grupo] + [""]
    return "\n".join(partes)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    print(tabela())
