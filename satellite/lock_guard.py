"""Trava fixa de portões, portas e cadeados, igual à do servidor principal.

As regras são cópia de src/ultron/server/home_assistant_brain.py (o satélite roda em outro
ambiente e não importa o servidor); test_lock_guard.py confere que continuam iguais.
"""
import re
import time
import unicodedata

import shared_config

REFUSAL = "O portão eu não opero por aqui. Use o aplicativo da casa."

# -- regras da trava de voz (copiadas em satellite/lock_guard.py) --
# Nomes da coisa. Tudo abaixo e testado no texto sem acento e em minusculas.
_PORTAO = re.compile(
    r"\b(port[aã]o\w*|port[aã]ozinho|port[oõ]es|pot[aã]o|garage[mn]\w*|cadeados?|destranc\w*"
    r"|porteiras?|fechaduras?|tranc(?:a|as|ar|ando|ou|ue)?)\b", re.I
)
# So na voz: na tela "gate", "door" e "lock" sozinhos nao dizem nada.
_VOZ = re.compile(
    r"\b(?:gate|doors?|garage|(?:un)?lock(?:s|ed|ing)?|portons?|puertas?)\b"
    r"|\b(?:open|close)\w*\s+(?:the\s+)?gates\b"
)
# O reconhecimento parte a palavra ao meio: "por tao", "port ao".
_COLADO = set("portao portoes portaozinho potao cadeado garagem porteira fechadura".split())
# "cancela" e tambem o comando de cancelar: so conta como coisa ("abre a cancela", "da cancela").
_CANCELA = re.compile(
    r"\b(?:(?:abr|fech|levant|baix|solt|acion|deix|trav|destrav)\w*(?:\s+(?:a|as|essa|esta|aquela|minha|nossa))?"
    r"|da|na)\s+cancelas?\b", re.I
)
# "porta USB" e "porta 8000" sao de computador.
_PORTA = re.compile(r"\bportas?\b(?!\s*(?:usb|hdmi|serial|com\d|tcp|udp|\d{2,}))", re.I)
# Perguntar o estado da porta pode; qualquer outra frase com porta, nao.
_CONSULTA = re.compile(
    r"(?:^|[,.!?]\s*)\W*(?:(?:a|as|essa|aquela)\s+portas?\b[^,]*?\b(?:esta|estao|ta|tao|ficou|ficaram)\b"
    r"|(?:sera que|voce sabe se|sabe se|me diz se|ve se|tem alguma porta)\b)"
)
_COMANDO = re.compile(
    r"\b(?:abre|abra|abrir|fecha|feche|fechar|tranca|trancar|destrava|destravar|trava|travar|desbloqueia|"
    r"desbloqueie|desbloquear|aciona|acionar|deixa|deixe|deixar|open|close|lock|unlock)\b"
)
_LADO = re.compile(r"\b(esquerd[oa]s?|direit[oa]s?)\b", re.I)
_TRAVA = re.compile(r"\b(?:abr|fech|tranc|destranc|trav|destrav)", re.I)
# Com um destes, "abre ... da direita" e coisa da tela, nao do portao.
_OBJETO = re.compile(
    r"\b(menu|aba|abas|navegador|janela|tela|site|gaveta|painel|barra|coluna|lista|arquivo|pasta|opcao|"
    r"opcoes|guia|botao|pagina|link|item|app|aplicativo|programa)\b"
)
_ENCHE = set(
    "hey olá ola oi ei ok jarvis bruninha ultron por favor pode poderia você voce me o a os as "
    "de do da ao à no na pelo pela pro pra para mim lado lá la aí ali e é código codigo senha "
    "abre abrir abra abriu abri fecha fechar feche então entao sim".split()
)
_NUMERO = set(
    "zero um uma dois duas três tres quatro cinco seis meia sete oito nove dez onze doze treze "
    "quatorze catorze quinze dezesseis dezessete dezoito dezenove vinte trinta quarenta cinquenta "
    "sessenta setenta oitenta noventa cem cento duzentos trezentos quatrocentos quinhentos "
    "seiscentos setecentos oitocentos novecentos mil".split()
)
# Resposta curta a "qual?": lado ou ordem, com no maximo estas palavras em volta.
_ORDEM = set(
    "primeiro primeira segundo segunda terceiro terceira ultimo ultima ambos ambas outro outra".split()
)
_CURTA = set("quero queria prefiro mesmo mesma so esse essa este esta aquele aquela ser".split())
_CONFIRMA = set("sim pode isso confirmo confirma claro abre abrir abra fecha fechar feche".split())
_GATE = {"at": -1e9, "ha": -1e9}  # quando o portao foi citado: por alguem / pelo HA
GATE_SECONDS = 120


# Palavras que so parecem da trava: cabelo, o computador e o grupo de humor (com verbo de midia).
_TRANCA_CABELO = re.compile(r"\btrança\w*")
_TRANCA_PC = re.compile(r"\btranc(?:a|ar|ue)(?=\s+(?:(?:o|a|meu|minha)\s+)?(?:computador|pc|notebook|tela)\b)")
_HUMOR = re.compile(
    r"(\b(?:toc\w+|coloc\w+|bot[ae]|assist\w+)\s+(?:(?:o|um|uns|os)\s+)?"
    r"(?:(?:videos?|canal|episodios?|v[ií]deos?|epis[oó]dios?)\s+(?:do\s+)?)?)porta\s+dos\s+fundos"
    r"(?=\s*(?:$|[.!?,]|(?:na|no)\s+(?:tv|televis|youtube|netflix|projetor|sala|quarto)))"
)


def _plain(text: str) -> str:
    text = unicodedata.normalize("NFC", (text or "").lower())
    text = _TRANCA_CABELO.sub("cabelo", text)
    text = _TRANCA_PC.sub("bloqueia", text)
    if not re.search(r"\b(?:abr|fech|tranc|destranc|trav|destrav)", text):
        text = _HUMOR.sub(r"\1humor", text)
    text = unicodedata.normalize("NFD", text)
    return "".join(c for c in text if not unicodedata.combining(c))


def _names_gate(text: str) -> bool:
    """A frase fala do portao, da porta (sem ser pergunta de estado), do cadeado..."""
    plain = _plain(text)
    if _PORTAO.search(plain) or _VOZ.search(plain) or _CANCELA.search(plain):
        return True
    words = re.findall(r"[a-z]+", plain)
    if any("".join(words[i : i + n]) in _COLADO for n in (2, 3) for i in range(len(words) - n + 1)):
        return True
    if not _PORTA.search(plain):
        return False
    return bool(_COMANDO.search(plain)) or not _CONSULTA.search(plain)


def _gate_phrase(text: str, filler: set, asked: str) -> bool:
    """True para qualquer frase que o HA possa entender como portao ou parte dele. *asked* e
    a ultima fala da assistente: "dez" responde "em quantos minutos?"."""
    if _names_gate(text):
        return True
    plain = _plain(text)
    words = re.findall(r"[a-z]+|\d+", plain)
    now = time.monotonic()
    skip = {_plain(w) for w in filler} | _CURTA
    rest = [w for w in words if w not in skip]
    if rest and all(_LADO.fullmatch(w) or w in _ORDEM or w in _NUMERO or w.isdigit() for w in rest):
        # So lado, ordem ou numero: passa apenas como resposta a outra pergunta. Na duvida, barra.
        return (
            now - _GATE["at"] < GATE_SECONDS
            or not (asked or "").rstrip().endswith("?")
            or _names_gate(asked)
        )
    # O HA acabou de falar do portao: um "pode" ou "sim" sozinho nao volta para ele.
    if now - _GATE["ha"] < GATE_SECONDS and _CONFIRMA & set(words) and not set(rest) - _CONFIRMA:
        return True
    return bool(not _OBJETO.search(plain) and _LADO.search(plain) and _TRAVA.search(plain))
# -- fim das regras --


# Só para o texto dos avisos, que costuma vir em inglês.
_DOOR = re.compile(r"\b(?:doors?|gates?|garage|(?:pad|un)?lock(?:s|ed|ing)?)\b", re.I)


def _filler():
    names = " ".join(filter(None, (shared_config.read("ASSISTANT_NAME"),
                                   shared_config.read("ASSISTANT_WAKE_ALIASES"))))
    words = re.findall(r"[a-z]+|\d+", _plain(names))
    return _ENCHE | {w for w in words
                     if not (_LADO.fullmatch(w) or w in _NUMERO or w in _ORDEM or w.isdigit())}


def blocked(text, asked=""):
    """True se a frase nunca pode ir ao Home Assistant. *asked*: a última fala da assistente."""
    if not _gate_phrase(text, _filler(), asked):
        return False
    if _names_gate(text):
        _GATE["at"] = time.monotonic()
    return True


def blocked_prompt(*texts):
    """O mesmo para o texto de um aviso: basta citar porta, portão ou fechadura."""
    return any(_names_gate(t) or _PORTA.search(_plain(t)) or _DOOR.search(t or "") for t in texts)
