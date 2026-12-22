"""As skills da pessoa (pastas com SKILL.md): notas que o agente de scripts consulta para entender a casa.

- A fonte é uma pasta deste PC ou um repositório do GitHub; nada é lido sem a pessoa apontar.
- Cada skill começa desligada; só as ligadas são lidas, e só o trecho que tem a ver com o pedido vai para a IA.
- Skill de senha, credencial ou portão não pode ser ligada; e de qualquer trecho saem senhas, chaves, IPs e e-mails.
- É texto para consulta: nada aqui executa comando, e as travas dos scripts continuam valendo.
"""

from __future__ import annotations

import json
import logging
import math
import os
import re
import shutil
import subprocess
import threading
import time
import unicodedata
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

_GITHUB = re.compile(r"https://github\.com/([A-Za-z0-9][\w.-]{0,38})/([\w.-]{1,100}?)(?:\.git)?/?")
_TRANCADA = re.compile(r"credenc|senha|password|token|secret|\benv\b|portao|fechadura|cofre|\blogin\b")
_LINHA_FORA = re.compile(r"senha|password|token|secret|segredo|api[ _-]?key|chave d|credenc|private key|portao|portoes|fechadura|garagem|alarme", re.I)
_OMITE = re.compile(
    r"\b\d{1,3}(?:\.\d{1,3}){3}(?::\d+)?\b|\b[0-9A-Fa-f]{2}(?:[:-][0-9A-Fa-f]{2}){5}\b|[\w.+-]+@[\w-]+\.[\w.]+|https?://\S+|\b(?=\w*\d)[A-Za-z0-9_+/=-]{28,}\b"
)
MAX_SKILLS, MAX_ARQUIVO = 200, 300_000
_TRAVA = threading.Lock()
_CACHE: dict[str, Any] = {"ate": -1e9, "skills": {}}
ATUALIZA = 3600.0  # o link é relido sozinho de hora em hora, quando ela é usada
_GIT: dict[str, Any] = {"em": -1e9, "situacao": ""}


def _pasta_config() -> Path:
    from ultron.core.paths import get_config_dir

    return Path(get_config_dir())


def _le() -> dict[str, Any]:
    try:
        d = json.loads((_pasta_config() / "skills_da_pessoa.json").read_text(encoding="utf-8"))
        return {"fonte": str(d.get("fonte") or ""), "ligadas": [str(x) for x in d.get("ligadas") or []]}
    except (OSError, ValueError, AttributeError, TypeError):
        return {"fonte": "", "ligadas": []}


def _grava(d: dict[str, Any]) -> None:
    path = _pasta_config() / "skills_da_pessoa.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(d, ensure_ascii=False, indent=1), encoding="utf-8")
    os.replace(tmp, path)
    _CACHE["ate"] = -1e9


def _plano(text: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", text) if not unicodedata.combining(c)).lower()


def _raiz(fonte: str) -> Path | None:
    if not fonte:
        return None
    return _pasta_config() / "skills_repo" if _GITHUB.fullmatch(fonte) else Path(fonte)


def _todas() -> dict[str, dict[str, Any]]:
    """{nome: descrição, arquivo, trancada} de cada SKILL.md da fonte. Vale 5 minutos."""
    if time.monotonic() < _CACHE["ate"]:
        return _CACHE["skills"]
    raiz, out = _raiz(_le()["fonte"]), {}
    if raiz and raiz.is_dir():
        base = raiz.resolve()
        for f in sorted([*raiz.glob("SKILL.md"), *raiz.glob("*/SKILL.md"), *raiz.glob("*/*/SKILL.md"), *raiz.glob("*/*/*/SKILL.md")])[: MAX_SKILLS]:
            try:
                if not f.resolve().is_relative_to(base):  # atalho que aponta para fora da pasta
                    continue
                cabeca = f.read_text(encoding="utf-8", errors="replace")[:4000]
            except OSError:
                continue
            m = re.match(r"\s*---\s*\n(.*?)\n---", cabeca, re.S)
            campos = dict(re.findall(r"^(name|description):\s*(.+)$", m[1], re.M)) if m else {}
            nome = (campos.get("name") or f.parent.name).strip(" \"'")[:80]
            sobre = campos.get("description", "").strip(" \"'>|")[:300]
            out[nome] = {"sobre": sobre, "arquivo": f, "trancada": bool(_TRANCADA.search(_plano(nome.replace("-", " "))))}
    _CACHE.update(ate=time.monotonic() + 300, skills=out)
    return out


def estado() -> dict[str, Any]:
    d = _le()
    _rele()
    return {
        "fonte": d["fonte"],
        "situacao": _GIT["situacao"],
        "lista": [
            {"nome": n, "sobre": s["sobre"], "ligada": n in d["ligadas"] and not s["trancada"], "trancada": s["trancada"]}
            for n, s in _todas().items()
        ],
    }


def _sem_git() -> bool:
    return not _git_exe()


def _git_exe() -> str:
    """O Git do PATH, ou o recém-instalado que este processo ainda não enxerga."""
    achado = shutil.which("git")
    pasta = Path(os.environ.get("ProgramFiles", "C:/Program Files")) / "Git" / "cmd" / "git.exe"
    return achado or (str(pasta) if pasta.is_file() else "")


def _entra_e_baixa(fonte: str) -> None:
    """Repositório privado: o próprio Git abre a janela de login do GitHub. A senha não passa por aqui."""
    _GIT["situacao"] = "Abri o login do GitHub neste PC. Entre na sua conta, e eu baixo sozinha."
    with _TRAVA:
        erro = _baixa(fonte, janela=True)
    _GIT.update(em=time.monotonic(), situacao=erro)
    if not erro:
        _grava({"fonte": fonte, "ligadas": _le()["ligadas"]})


def _rele() -> None:
    fonte = _le()["fonte"]
    if not _GITHUB.fullmatch(fonte) or time.monotonic() - _GIT["em"] < ATUALIZA:
        return
    _GIT["em"] = time.monotonic()

    def vai() -> None:
        with _TRAVA:
            _GIT["situacao"] = _baixa(fonte)
        _CACHE.update(ate=-1e9, trechos_ate=-1e9)

    threading.Thread(target=vai, daemon=True, name="skills").start()


def _baixa(fonte: str, janela: bool = False) -> str:
    """Clona ou atualiza o repositório com o login do Git deste PC; nunca pede nem guarda senha."""
    alvo = _pasta_config() / "skills_repo"
    git = _git_exe() or "git"
    env = {**os.environ, "GIT_TERMINAL_PROMPT": "0", "GCM_INTERACTIVE": "auto" if janela else "never"}
    kw: dict[str, Any] = {"env": env, "timeout": 600 if janela else 60, "capture_output": True, "creationflags": getattr(subprocess, "CREATE_NO_WINDOW", 0)}
    try:
        if (alvo / ".git").is_dir():
            atual = subprocess.run([git, "-C", str(alvo), "remote", "get-url", "origin"], **kw).stdout.decode().strip()
            if atual == fonte:
                r = subprocess.run([git, "-C", str(alvo), "pull", "--ff-only", "--quiet"], **kw)
                return "" if r.returncode == 0 else "Não consegui atualizar o repositório. Usei a cópia que já estava aqui."
            return "Já há outro repositório de skills aqui. Apague a pasta skills_repo da configuração antes de trocar."
        r = subprocess.run([git, "clone", "--depth", "1", "--quiet", "--", fonte, str(alvo)], **kw)
        return "" if r.returncode == 0 else "Não consegui baixar. Confira o link e se a sua conta do GitHub vê esse repositório."
    except FileNotFoundError:
        return "O Git não está instalado neste PC. Aponte para uma pasta."
    except subprocess.TimeoutExpired:
        return "O repositório demorou demais para baixar. Tente de novo."


def apontar(fonte: str) -> str:
    """Guarda de onde vêm as skills. "" desliga tudo."""
    fonte = fonte.strip().strip('"')
    if not fonte:
        _grava({"fonte": "", "ligadas": []})
        return "Tirei as skills."
    if m := _GITHUB.fullmatch(fonte):
        fonte = f"https://github.com/{m[1]}/{m[2]}"
        if _sem_git():
            return "Falta o Git neste PC. Instale com: winget install Git.Git"
        with _TRAVA:
            erro = _baixa(fonte)
        if erro.startswith("Não consegui baixar"):
            _GIT["situacao"] = "Abrindo o login do GitHub..."
            threading.Thread(target=_entra_e_baixa, args=(fonte,), daemon=True, name="skills").start()
            return "Abri o login do GitHub neste PC. Entre na sua conta, e eu baixo sozinha."
        if erro and not erro.startswith("Não consegui atualizar"):
            return erro
        _GIT.update(em=time.monotonic(), situacao=erro)
    elif not Path(fonte).is_absolute() or fonte.startswith(("\\\\", "//")) or not Path(fonte).is_dir():
        return "Não achei essa pasta. Use o caminho inteiro de uma pasta deste PC, ou um link do GitHub."
    d = _le()
    _grava({"fonte": fonte, "ligadas": d["ligadas"]})
    n = len(_todas())
    return f"Achei {n} skills. Ligue as que eu posso consultar." if n else "Não achei nenhum SKILL.md aí."


def ligar(nome: str, sim: bool) -> str:
    s = _todas().get(nome)
    if not s:
        return "Não achei essa skill."
    if s["trancada"]:
        return "Essa skill fala de senha ou de portão, então eu não leio."
    d = _le()
    d["ligadas"] = sorted({*d["ligadas"], nome} if sim else {*d["ligadas"]} - {nome})
    _grava(d)
    return f"{'Posso' if sim else 'Não vou'} consultar {nome}."


def limpo(text: str) -> str:
    """Sem linhas de senha ou portão, e sem endereços, chaves e e-mails."""
    linhas = [x for x in text.splitlines() if not _LINHA_FORA.search(_plano(x))]
    return _OMITE.sub("[omitido]", "\n".join(linhas))


_VAZIAS = set("para pelo pela você voce como quando fazer coloca colocar quero preciso esse essa isso aqui depois agora tudo mais muito ligar liga abrir abre script scripts temporario casa".split())


def _radicais(text: str) -> set[str]:
    return {w[:6] for w in re.findall(r"[a-z0-9]{3,}", _plano(text)) if w not in _VAZIAS}


def _trechos() -> list[tuple[str, str, set[str]]]:
    if "trechos" in _CACHE and time.monotonic() < _CACHE.get("trechos_ate", -1e9):
        return _CACHE["trechos"]
    d, out = _le(), []
    for nome, s in _todas().items():
        if nome not in d["ligadas"] or s["trancada"]:
            continue
        pasta = s["arquivo"].parent
        for f in [s["arquivo"], *sorted(pasta.glob("references/*.md"))[:20]]:
            try:
                if f.stat().st_size > MAX_ARQUIVO or not f.resolve().is_relative_to(pasta.resolve()):
                    continue
                texto = limpo(re.sub(r"\A\s*---.*?\n---", "", f.read_text(encoding="utf-8", errors="replace"), flags=re.S))
            except OSError:
                continue
            for parte in re.split(r"\n(?=#{1,4} )", texto):
                for i in range(0, len(parte), 1100):
                    if len(x := parte[i:i + 1100].strip()) > 60:
                        out.append((nome, x, _radicais(f"{nome} {x}")))
    _CACHE.update(trechos=out, trechos_ate=time.monotonic() + 300, trechos_de=d)
    return out


def consultar(pedido: str, maximo: int = 4) -> tuple[str, list[str]]:
    """(trechos que têm a ver com o pedido, nomes das skills usadas)."""
    if not _le()["ligadas"]:
        return "", []
    _rele()
    if _CACHE.get("trechos_de") != _le():
        _CACHE["trechos_ate"] = -1e9
    trechos, quer = _trechos(), _radicais(pedido)
    if not trechos or not quer:
        return "", []
    peso = {w: math.log(1 + len(trechos) / n) for w in quer if (n := sum(w in r for _, _, r in trechos))}
    notas = sorted(((sum(peso.get(w, 0) for w in quer & r), nome, x) for nome, x, r in trechos), key=lambda t: -t[0])
    bons = [n for n in notas[:maximo] if n[0] > 0 and n[0] >= 0.5 * notas[0][0]]
    return "\n---\n".join(f"[{nome}] {x}" for _, nome, x in bons), list(dict.fromkeys(nome for _, nome, _ in bons))
