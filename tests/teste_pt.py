"""Testa as regras em portugues do ultron_brain.py sem o pacote ultron:
executa so as constantes e funcoes puras extraidas do fonte.
Uso: python teste_pt.py"""

import ast
import importlib.util
import json
import os
import re
import sys
import time
import types
import unicodedata
from datetime import datetime
from pathlib import Path
from typing import Any

HERE = Path(__file__).resolve().parents[1] / "src" / "ultron" / "server"
os.environ["DEFAULT_CITY"] = "Curitiba, PR"
os.environ.pop("ULTRON_REPLY_LANGUAGE", None)


def top_nodes(file: str):
    return ast.parse((HERE / file).read_text(encoding="utf-8")).body


def names(node) -> list[str]:
    if isinstance(node, (ast.FunctionDef, ast.ClassDef)):
        return [node.name]
    targets = getattr(node, "targets", None) or [getattr(node, "target", None)]
    return [t.id for t in targets if isinstance(t, ast.Name)]


# pc_control de mentira, com a lista real de apelidos de apps
pc = types.ModuleType("ultron.server.pc_control")
for n in top_nodes("pc_control.py"):
    if "_ALIASES" in names(n):
        pc._ALIASES = ast.literal_eval(n.value)
pc._start_menu_shortcuts = lambda: {}
for mod in ("ultron", "ultron.server"):
    sys.modules[mod] = types.ModuleType(mod)
sys.modules["ultron.server.pc_control"] = pc
sys.modules["ultron.server"].pc_control = pc

for var in ("ASSISTANT_NAME", "ASSISTANT_WAKE_ALIASES"):
    os.environ.pop(var, None)


def load_server(name):
    spec = importlib.util.spec_from_file_location(f"ultron.server.{name}", HERE / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    setattr(sys.modules["ultron.server"], name, module)
    spec.loader.exec_module(module)
    return module


load_server("brand")  # o home_assistant_brain e o ultron_brain o importam
load_server("caminho")  # idem

SKIP_FN = {"_run_tool", "_restart", "_voice_setup", "_vision", "_forget_voice"}
ns: dict[str, Any] = dict(
    os=os, re=re, json=json, time=time, unicodedata=unicodedata,
    datetime=datetime, Any=Any, log_action=lambda *a: None,
    desktop_control_enabled=lambda: False,
    logger=types.SimpleNamespace(warning=lambda *a: None),
    _run_tool=lambda conv, name, args, said="": f"{name} {json.dumps(args, sort_keys=True, ensure_ascii=False)}",
    _restart=lambda: "RESTART",
    _voice_setup=lambda: "VOICE_SETUP",
    _vision=lambda on: f"VISION {on}",
    _forget_voice=lambda: "FORGET",
)
body = top_nodes("ultron_brain.py")
wanted = re.compile(
    r"_(SAME_VERB|spoken_result|plain|pt|YES\w*|NO|UNSURE|PT_\w+|restates|EMAIL_RE|PLACEHOLDER|FINAL|DRAFTS|FILLER|N|N_PT|SET_PT|"
    r"APPS_PT|INSTANT\w*|instant|date_pt|pt_re|keys|media|self_dev_\w+|pilot|who|announce|approved|"
    r"TEXT_CALL|TEXT_PARAM|text_tool_calls|PC_TASK|ANNOUNCED|CLAIMED_DONE|WEATHER_\w+|NOT_SKY_PT|WHEN_PT|"
    r"LIVE_Q|ASK|PERSONAL|ULTRON_BROWSER|PAGE_ACT|QUESTION|LAUNCH_BROWSER|OWN_PAGE|weather_place|prefetch)"
    r"|DEFAULT_PLACE"
)
picked = [
    n for n in body
    if any(wanted.fullmatch(x) and x not in SKIP_FN for x in names(n))
]
module = ast.Module([ast.ImportFrom("__future__", [ast.alias("annotations")], 0), *picked], [])
exec(compile(ast.fix_missing_locations(module), "brain", "exec"), ns)

total = 0
failures: list[str] = []


def check(ok, label):
    global total
    total += 1
    if not ok:
        failures.append(label)


YES, NO, restates = ns["_YES"], ns["_NO"], ns["_restates"]
for t in ("sim", "Sim.", "isso", "pode", "Pode mandar.", "manda", "confirma", "confirmo", "claro",
          "beleza", "tá bom", "ta bom", "vai", "faz isso", "sim, por favor", "Sim, senhor.",
          "pode mandar, ultron", "sim, pode", "enviar"):
    check(YES.match(t), f"YES {t}")
for t in ("sim, mas espera", "pode ser que não", "não pode", "nao", "sim mas muda o assunto",
          "pode ser", "vai chover?", "pode?", "isso não", "manda para o João",
          "claro que não", "hã.", "tá bom, mas depois", "sim, cancela", "faz isso amanhã"):
    check(not YES.match(t), f"not YES {t}")
for t in ("não", "nao", "cancela", "para", "deixa", "esquece", "melhor não", "não pode"):
    check(NO.match(t), f"NO {t}")
ASKED = "I'm about to close CalculatorApp (1 process). Say yes to close it, or cancel."
for t in ("sim, fecha a calculadora", "pode fechar", "sim, por favor", "isso, close calculator"):
    check(restates(t, ASKED), f"restates {t}")
for t in ("sim, mas espera", "pode ser que não", "não pode", "sim, não fecha", "sim mas deixa aberta",
          "sim, abre a calculadora", "sim, fecha o bloco de notas", "sim, só que depois",
          "fecha", "sim, cancela", "pode parar", "vai não"):
    check(not restates(t, ASKED) and not YES.match(t), f"not restates {t}")

instant = ns["_instant"]
ROUTES = {
    "set_volume": ["volume em 40", "coloca o volume em 40%", "Ultron, volume no 40 por cento."],
    '"volume_up"': ["aumenta o volume", "aumentar o som, por favor"],
    '"volume_down"': ["abaixa o volume", "diminui o som um pouco"],
    '"mute"': ["mudo", "tira o som"],
    '"play_pause"': ["pausa", "continua o vídeo", "toca", "pausa a música", "você pode pausar"],
    '"next"': ["próxima", "próxima música", "pula essa música"],
    '"previous"': ["música anterior", "volta a música"],
    '"ctrl+tab"': ["próxima aba"],
    '"ctrl+shift+tab"': ["aba anterior", "vai para a aba anterior"],
    '"alt+left"': ["volta a página", "página anterior"],
    '"alt+right"': ["avança a página", "próxima página"],
    '"pagedown"': ["rola a página", "desce a página", "role para baixo"],
    '"pageup"': ["sobe a página", "rola para cima"],
    'set_brightness {"level": 70}': ["brilho em 70", "coloca o brilho da tela em 70%"],
    "lock_pc": ["bloqueia o computador", "bloqueia a tela"],
    "read_screen": ["o que tem na minha tela?", "lê a tela"],
    'open_app {"name": "notepad"}': ["abre o bloco de notas", "abra o notepad"],
    'open_app {"name": "calculator"}': ["abrir a calculadora", "inicia a calculadora"],
    "VISION True": ["modo visão", "liga a câmera", "ativa o modo câmera"],
    "VISION False": ["desliga o modo visão", "desliga a câmera"],
    "FORGET": ["esquece minha voz"],
    "VOICE_SETUP": ["aprende minha voz"],
    "RESTART": ["reinicia o ultron", "reinicie-se"],
    "Hoje é ": ["que dia é hoje?", "qual a data?", "Qual é a data de hoje"],
    "São ": ["que horas são?"],
}
os.environ["ULTRON_REPLY_LANGUAGE"] = "Brazilian Portuguese"
for want, phrases in ROUTES.items():
    for t in phrases:
        got = instant("t", t)
        check(got and want in got, f"instant {t!r} -> {got}")
os.environ.pop("ULTRON_REPLY_LANGUAGE")
for t in ("abre a wikipedia e aperta F12", "abre meu email", "toca despacito no youtube",
          "coloca o volume em 40 e abre o chrome", "continua", "que horas são em Londres",
          "rola até os comentários", "abre o site", "não pausa", "sim", "quanto tempo leva"):
    check(instant("t", t) is None, f"cloud {t!r} -> {instant('t', t)}")
check(ns["_date_pt"](datetime(2026, 12, 22)) == "Hoje é terça-feira, 22 de dezembro de 2026.", "data pt")

prefetch = ns["_prefetch"]
for t, place in (
    ("Qual a previsão do tempo em Santos?", "Santos"),
    ("vai chover hoje?", "Curitiba, PR"),
    ("como está o tempo?", "Curitiba, PR"),
    ("Ultron, me diz a temperatura em São Paulo agora", "São Paulo"),
    ("clima no Rio de Janeiro amanhã", "Rio de Janeiro"),
    ("previsão do tempo para amanhã", "Curitiba, PR"),
    ("você pode me dizer se vai chover em Campinas?", "Campinas"),
):
    got = prefetch("t", t)
    check(got == f'get_weather {{"location": "{place}"}}', f"weather {t!r} -> {got}")
for t in ("qual a cotação do dólar hoje?", "quem ganhou o jogo do Corinthians?", "quais as notícias de hoje",
          "quanto custa um iPhone", "quem é o presidente da França?", "pesquisa o preço do bitcoin",
          "qual o placar do Palmeiras"):
    got = prefetch("t", t)
    check(got and got.startswith("web_search"), f"search {t!r} -> {got}")
for t in ("que horas são", "quanto tempo leva para cozinhar arroz", "como você está hoje",
          "qual é a minha agenda hoje", "me lembra amanhã de ligar pra mãe", "abre o chrome",
          "qual a temperatura do computador", "bom dia", "tudo bem?"):
    got = prefetch("t", t)
    check(got is None, f"no prefetch {t!r} -> {got}")

# paginas, com o controle do desktop ligado
ns["desktop_control_enabled"] = lambda: True
for t in ("clica em discussões", "rola essa página", "o que tem nesta página?", "abre a aba de issues"):
    got = prefetch("t", t)
    check(got and got.startswith("desktop_elements"), f"page {t!r} -> {got}")
for t in ("que horas abre o mercado amanhã", "abre o navegador", "qual o próximo jogo do Brasil"):
    got = prefetch("t", t)
    check(not (got or "").startswith("desktop_elements"), f"not page {t!r} -> {got}")
ns["desktop_control_enabled"] = lambda: False

for name, yes, no in (
    ("_ANNOUNCED", ["Vou abrir o GitHub.", "Abrindo o site agora.", "Deixa eu verificar."],
     ["Brasília é a capital."]),
    ("_CLAIMED_DONE", ["Pronto.", "Feito!", "Já abri o Chrome.", "Cliquei no botão."],
     ["Pronto para ajudar quando quiser.", "A capital é Lima."]),
):
    for t in yes:
        check(ns[name].search(ns["_plain"](t)) if name == "_ANNOUNCED" else ns[name].match(ns["_plain"](t)), f"{name} {t}")
    for t in no:
        check(not ns[name].match(ns["_plain"](t)), f"not {name} {t}")

# rascunho: respostas faladas em portugues
sent = []
ns["send_email"] = lambda *a: sent.append(a)
ns["_modules"] = lambda: ()
os.environ["ULTRON_REPLY_LANGUAGE"] = "Brazilian Portuguese"
draft = {"to": "a@b.com", "subject": "x", "body": "y"}
check(ns["_approved"]("t", draft, "não pode").startswith("Certo") and not sent, "email nao")
check(ns["_approved"]("t", draft, "sim, mas espera") is None and not sent, "email espera")
check(ns["_approved"]("t", draft, "pode mandar").startswith("Pronto") and len(sent) == 1, "email sim")
check(ns["_announce"](draft).startswith("Este é o rascunho"), "announce pt")
os.environ.pop("ULTRON_REPLY_LANGUAGE")

# ciclo completo: a pergunta real de cada modulo -> resposta -> executa ou nao
os.environ["ULTRON_REPLY_LANGUAGE"] = "Brazilian Portuguese"


def module_fns(file: str, extra: dict) -> dict:
    picked = [n for n in top_nodes(file) if isinstance(n, ast.FunctionDef) and n.name in ("_pt", "run")]
    mod = ast.Module([ast.ImportFrom("__future__", [ast.alias("annotations")], 0), *picked], [])
    env = dict(os=os, re=re, time=time, Any=Any, **extra)
    exec(compile(ast.fix_missing_locations(mod), file, "exec"), env)
    return env


proc = types.SimpleNamespace(info={"name": "CalculatorApp.exe"})
pcm = module_fns("pc_control.py", dict(
    _match_processes=lambda name: [proc], _temp_dirs=lambda: ["x"], _dir_size=lambda d, c: (10 * 2**20, 12),
    _startup_entries=lambda: [{"name": "Spotify", "scope": "HKCU"}]))
asm = module_fns("assistant_tools.py", dict(
    _LAST_FILES=[Path("relatorio.pdf")], _FOLDERS=["Documents"]))


def cycle(question: str, yes: list[str], extra_no: list[str] = []):
    ran = []
    ns["_modules"] = lambda: (types.SimpleNamespace(__name__="m", execute=lambda a, k: ran.append(a) or "ok"),)

    def answer(said):
        ran.clear()
        got = ns["_approved"]("t", {"kind": "pc", "mod": "m", "say": question, "action": "a", "args": {}}, said)
        return got, bool(ran)

    for said in yes + ["sim"]:
        check(answer(said)[1], f"confirma {said!r} em {question!r}")
    for said in ["sim, mas espera", "sim, fecha o outro", "sim, fecha?", "pode ser que não", "sim, cancela",
                 "sim, apaga tudo", *extra_no]:
        check(not answer(said)[1], f"NAO confirma {said!r} em {question!r}")
    got, did = answer("não")
    check(got == "Certo, cancelado." and not did, f"nao em {question!r}: {got}")


q = pcm["run"]("close_app", {"name": "calculadora"}, "")["confirm"]
check("CalculatorApp" in q and q.startswith("Vou fechar"), q)
cycle(q, ["sim, fecha", "sim, pode fechar", "sim, fecha a calculadora", "isso, fecha o CalculatorApp"],
      ["sim, fecha o chrome", "sim, desliga", "sim, fecha o trabalho"])
cycle(asm["run"]("power", {"action": "shutdown"}, "")["confirm"], ["sim, desliga", "sim, pode desligar o computador"],
      ["sim, reinicia"])
cycle(asm["run"]("power", {"action": "restart"}, "")["confirm"], ["sim, reinicia"], ["sim, desliga"])
q = asm["run"]("move_file", {"number": 1, "to_folder": "documents"}, "")["confirm"]
check("relatorio.pdf" in q and "Documents" in q, q)
cycle(q, ["sim, move", "sim, mova o arquivo relatorio"], ["sim, move o contrato", "sim, abre"])
cycle(pcm["run"]("clean_temp_files", {}, "")["confirm"], ["sim, apaga", "sim, pode apagar os arquivos"], ["sim, abre"])
cycle(pcm["run"]("set_startup_app", {"name": "spotify", "enabled": False}, "")["confirm"], ["sim, desativa"],
      ["sim, ativa", "sim, desliga"])
cycle("Vou clicar em “Enviar” em Gmail. Isso pode apagar. Diga sim, clica, para clicar, ou cancela.",
      ["sim, clica", "sim, envia", "sim, pode enviar"], ["sim, clica em excluir"])

spoken = ns["_spoken_result"]
check(spoken("Clicked “OK” in Chrome; the page changed. If that was all the user asked, stop and say so.")
      == "Cliquei em “OK” em Chrome, e a página mudou.", "clicked changed")
check(spoken("Clicked “OK” in Chrome, but nothing on the page changed.").endswith("nada mudou na página."), "clicked same")
check(spoken("Pressed ctrl+w in Edge.") == "Apertei ctrl+w em Edge.", "pressed")
os.environ.pop("ULTRON_REPLY_LANGUAGE")

# portao: recusado antes de tudo e nas ferramentas que clicam e digitam
sys.modules["httpx"] = types.ModuleType("httpx")  # sem rede no teste
haiku = load_server("home_assistant_brain")
os.environ.pop("ASSISTANT_LOCKS", None)  # o padrao: bloqueado
sys.modules["ultron.server"].portao = load_server("portao")
sys.modules["ultron.server.assistant_tools"] = sys.modules["ultron.server"].assistant_tools = (
    types.SimpleNamespace(is_own_echo=lambda t: False))
sys.modules["ultron"].owner_lock = types.SimpleNamespace(allowed=lambda n: True)
dc = types.SimpleNamespace(shown_name=lambda app, n: "Abrir portão" if n == 3 else "Salvar")
sys.modules["ultron.server.desktop_control"] = sys.modules["ultron.server"].desktop_control = dc
for n in body:
    if any(x in ("reply_events", "_reply_events", "_sem_frase_do_portao", "_run_tool_raw", "_HANDS", "_fix_heard", "_HEARD_FIXES", "PENDING_SECONDS") for x in names(n)):
        one = ast.Module([ast.ImportFrom("__future__", [ast.alias("annotations")], 0), n], [])
        exec(compile(ast.fix_missing_locations(one), "brain", "exec"), ns)


# Regra: frase de portao nunca vai a sistema real. Ferramenta e Haiku sao simulados
# e tem de ficar sem nenhuma chamada.
CALLS: list = []
haiku.ask = lambda *a: CALLS.append(("haiku.ask", a))
ns["_run_tool"] = lambda *a: CALLS.append(("_run_tool", a)) or "x"


def said_to(said: str, draft: dict | None = None):
    ran = []
    CALLS.clear()
    ns["_modules"] = lambda: (types.SimpleNamespace(__name__="m", execute=lambda a, k: ran.append(a) or "ok"),)
    ns["_DRAFTS"].clear()
    if draft:
        ns["_DRAFTS"]["t"] = {"ts": time.time(), "kind": "pc", "mod": "m", "action": "a", **draft}
    out = list(ns["reply_events"]("t", [{"role": "user", "content": said}]))
    return out, ran, ns["_DRAFTS"]


GATE = {"say": "Vou clicar em “Portão” em Chrome. Diga sim, clica, para clicar, ou cancela.", "args": {"name": "Portão"}}
OTHER = {"say": "Vou fechar o chrome. Diga sim, fecha, para fechar, ou cancela.", "args": {"name": "chrome"}}
for t in ("abre o portão", "fecha os portões", "clica no botão do portão", "Ultron, abre o portao", "destranca o cadeado"):
    for draft in (None, OTHER):
        out, ran, left = said_to(t, draft)
        assert not CALLS, (t, CALLS)
        check(len(out) == 1 and "portão eu não opero" in out[0] and not ran and not left, f"portao {t!r}: {out}")
out, ran, left = said_to("sim", GATE)
assert not CALLS and not ran, CALLS
check("portão eu não opero" in out[0] and not ran and not left, f"sim com rascunho de portao: {out}")
out, ran, left = said_to("sim, fecha", OTHER)
check(out == ["ok"] and ran, f"sim sem portao: {out}")

raw = ns["_run_tool_raw"]
ns["_modules"] = lambda: ()
for name, args in (("desktop_click", {"name": "Abrir portão"}), ("desktop_type", {"text": "abre o portao"}),
                   ("desktop_point", {"target": "botão do portão"}), ("desktop_keys", {"keys": "enter", "app": "Portão"}),
                   ("browser_click", {"text": "Portões"}), ("browser_type", {"field": "portão", "text": "x"}),
                   ("desktop_click", {"id": 3, "app": "Edge"})):
    check("portão eu não opero" in raw("t", name, args), f"ferramenta {name} {args}")
for name, args in (("desktop_click", {"id": 1}), ("desktop_click", {"name": "Salvar"})):
    check("portão" not in raw("t", name, args), f"ferramenta livre {name} {args}")

# os asserts antigos em ingles: o bloco __main__ do proprio arquivo
main = next(n for n in body if isinstance(n, ast.If) and "__main__" in ast.unparse(n.test))
exec(compile(ast.Module(main.body, []), "selftest", "exec"), ns)

for f in failures:
    print("FALHOU:", f)
print(f"{total - len(failures)}/{total} frases em portugues ok; autoteste em ingles ok")
sys.exit(1 if failures else 0)
