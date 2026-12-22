"""O caminho do ultimo pedido, para o desenho da tela: quem tentou, quem resolveu e em quanto tempo.

So nomes, tempos e resultado. Nunca o que foi dito nem o que foi respondido.
"""

from __future__ import annotations

import threading
import time
from contextlib import contextmanager
from typing import Any

_LOCK = threading.Lock()
_NOW: dict[str, Any] = {"id": 0, "running": False, "steps": []}
MAX = 8


def comeca() -> int:
    with _LOCK:
        _NOW.update(id=_NOW["id"] + 1, running=True, steps=[])
        return _NOW["id"]


def fim(turno: int) -> None:
    """Fecha o pedido; um mais novo que ja comecou nao e mexido."""
    with _LOCK:
        if turno != _NOW["id"]:
            return
        if not _NOW["steps"]:
            _NOW["steps"].append(_novo("regra", "Resposta pronta", "ok"))
        for p in _NOW["steps"]:
            if p["state"] == "agora":
                _fecha(p, "ok")
        _NOW["running"] = False


def _novo(kind: str, name: str, state: str) -> dict[str, Any]:
    return {"kind": kind, "name": str(name)[:60], "state": state, "ms": 0, "_t": time.monotonic()}


def _fecha(p: dict[str, Any], state: str) -> None:
    p.update(state=state, ms=int((time.monotonic() - p["_t"]) * 1000))


def abre(kind: str, name: str) -> dict[str, Any]:
    """Uma etapa comecando. kind: casa, modelo, pc, regra ou trava."""
    p = _novo(kind, name, "agora")
    with _LOCK:
        if _NOW["running"] and len(_NOW["steps"]) < MAX:
            _NOW["steps"].append(p)
    return p


def fecha(p: dict[str, Any], state: str = "ok", name: str = "") -> None:
    """state: ok (resolveu), passou (nao era com ele) ou erro. A primeira resposta vale."""
    with _LOCK:
        if p["state"] == "agora":
            _fecha(p, state)
            if name:
                p["name"] = name[:60]


def pronto(kind: str, name: str, desde: float) -> None:
    """Uma etapa que so se conhece depois de resolvida."""
    p = abre(kind, name)
    p["_t"] = desde
    fecha(p)


@contextmanager
def etapa(kind: str, name: str):
    p = abre(kind, name)
    try:
        yield p
    except BaseException:
        fecha(p, "erro")
        raise
    fecha(p)


def estado() -> dict[str, Any]:
    with _LOCK:
        steps = [{k: v for k, v in p.items() if k != "_t"} for p in _NOW["steps"]]
        for p, s in zip(_NOW["steps"], steps):
            if s["state"] == "agora":
                s["ms"] = int((time.monotonic() - p["_t"]) * 1000)
        return {"id": _NOW["id"], "running": _NOW["running"], "steps": steps}
