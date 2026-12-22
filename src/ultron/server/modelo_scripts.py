"""Qual modelo monta os scripts: a pessoa escolhe na aba. Só texto, nunca com ferramentas nem aparelhos.

"" = automático; "comum" = o cérebro principal; "ha:<ai_task...>" = uma tarefa de IA do Home Assistant;
"nuvem:<provedor>" = um provedor cuja chave já está nas configurações.
"""

from __future__ import annotations

import json
import os
import re
from pathlib import Path
from typing import Any

import httpx

NOMES = {
    "claude": "Claude", "gemini": "Gemini", "openai": "OpenAI", "openrouter": "OpenRouter", "nvidia": "NVIDIA", "deepseek": "DeepSeek", "glm": "GLM",
}
_NO_HA: dict[str, str] = {}  # entidade -> nome, lido quando a pessoa abre a lista
USADO = {"nome": "", "reserva": False}


def _arquivo() -> Path:
    from ultron.core.paths import get_config_dir

    return Path(get_config_dir()) / "scripts_modelo.json"


def escolhido() -> dict[str, str]:
    try:
        d = json.loads(_arquivo().read_text(encoding="utf-8"))
        return {k: str(d.get(k) or "") for k in ("id", "nome", "modelo")}
    except (OSError, ValueError, AttributeError):
        return {"id": "", "nome": "Automático", "modelo": ""}


def _provedor(nome: str) -> tuple[str, str, str]:
    """(endereço, chave, modelo padrão); a chave nunca sai daqui para a tela."""
    from ultron.server.cloud_router import _load_keys
    from ultron.server.ultron_brain import PROVIDERS

    base, var, padrao = PROVIDERS[nome]
    return base, os.environ.get(var) or _load_keys().get(var, ""), padrao


def opcoes() -> list[dict[str, Any]]:
    """O que dá para escolher; provedor sem chave aparece desligado, para a pessoa saber que existe."""
    out: list[dict[str, Any]] = [
        {"id": "", "nome": "Automático", "pronta": True},
        {"id": "comum", "nome": "O mesmo da conversa", "pronta": True},
    ]
    out += [{"id": f"ha:{e}", "nome": f"{n} (Home Assistant)", "pronta": True} for e, n in sorted(_NO_HA.items())]
    for p, nome in NOMES.items():
        try:
            _, chave, padrao = _provedor(p)
        except KeyError:
            continue
        out.append({"id": f"nuvem:{p}", "nome": nome, "pronta": bool(chave), "padrao": padrao})
    return out


def atualiza_ha(acesso: tuple[str, str] | None) -> None:
    if acesso is None:
        return
    r = httpx.get(f"{acesso[0]}/api/states", headers={"Authorization": f"Bearer {acesso[1]}"}, timeout=5)
    r.raise_for_status()
    novo = {
        s["entity_id"]: str((s.get("attributes") or {}).get("friendly_name") or s["entity_id"])[:60]
        for s in r.json() if s["entity_id"].startswith("ai_task.") and s["state"] != "unavailable"
    }
    _NO_HA.clear()
    _NO_HA.update(novo)


def estado() -> dict[str, Any]:
    return {**escolhido(), "opcoes": opcoes(), "usado": dict(USADO)}


def escolher(qual: str, modelo: str = "") -> str:
    o = next((o for o in opcoes() if o["id"] == qual), None)
    if o is None:
        return "Não achei esse modelo."
    if not o["pronta"]:
        return f"Falta a chave do {o['nome']}. Coloque em Configurações e escolha de novo."
    modelo = modelo.strip() if qual.startswith("nuvem:") else ""
    if modelo and not re.fullmatch(r"[\w.:/@-]{2,100}", modelo):
        return "Esse nome de modelo não é válido."
    path = _arquivo()
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps({"id": qual, "nome": o["nome"], "modelo": modelo}, ensure_ascii=False), encoding="utf-8")
    os.replace(tmp, path)
    USADO.update(nome="", reserva=False)
    return f"Agora quem monta os scripts é: {o['nome']}{f' ({modelo})' if modelo else ''}."


def pela_nuvem(provedor: str, modelo: str, prompt: str) -> str:
    """Uma resposta de texto do provedor escolhido. Erro sobe: quem chama usa a reserva."""
    base, chave, padrao = _provedor(provedor)
    if not chave:
        raise LookupError("sem chave")
    url, auth = f"{base}/chat/completions", {"Authorization": f"Bearer {chave}"}
    corpo: dict[str, Any] = {"model": modelo or padrao, "messages": [{"role": "user", "content": prompt}]}
    corpo["max_completion_tokens" if provedor == "openai" else "max_tokens"] = 2000
    try:
        from ultron.server import model_guard
    except ImportError:  # instalação antiga, sem o filtro de privacidade
        model_guard = None  # type: ignore[assignment]
    if model_guard is None:
        r = httpx.post(url, json=corpo, headers=auth, timeout=httpx.Timeout(20, connect=4))
        r.raise_for_status()
    else:
        with model_guard.begin(url, corpo["messages"], corpo["model"], auth) as guarda:  # filtro e orçamento
            corpo["messages"] = guarda.messages
            r = httpx.post(url, json=corpo, headers={**auth, **model_guard.HEADERS}, timeout=httpx.Timeout(20, connect=4))
            r.raise_for_status()
            guarda.count(r.text)
    return str(r.json()["choices"][0]["message"].get("content") or "")
