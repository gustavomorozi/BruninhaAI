"""Ultron's look: the orb, or the humanoid 3D hologram (Sentinel mode).

The choice is saved here; the Ultron window reads it and draws the hologram in place of
the orb. The desktop app reports its voice state so the hologram also reacts to
wake-word conversations.
"""

from __future__ import annotations

from ultron.server import brand

import json
import os
import time
from typing import Any

from ultron.core.paths import get_config_dir

TOOLS = [
    {
        "type": "function",
        "function": {
            "name": "sentinel_mode",
            "description": (
                brand.label("Switch Ultron's look between the humanoid 3D hologram (Sentinel "
                "mode; also called humanoid, human version, hologram, avatar) and "
                "the usual orb. on=true shows the humanoid, on=false the orb.")
            ),
            "parameters": {
                "type": "object",
                "properties": {"on": {"type": "boolean"}},
            },
        },
    },
]
NAMES = {t["function"]["name"] for t in TOOLS}

_FILE = get_config_dir() / "ultron-look.json"
_presence = {"state": "idle", "at": 0.0}


def look() -> str:
    try:
        return json.loads(_FILE.read_text())["look"]
    except Exception:
        return "orb"


def set_look(value: str) -> None:
    _FILE.parent.mkdir(parents=True, exist_ok=True)
    _FILE.write_text(json.dumps({"look": value}))


def set_presence(state: str) -> None:
    _presence.update(state=state, at=time.time())


def presence() -> dict[str, Any]:
    # A desktop app that stopped reporting is treated as idle.
    fresh = time.time() - _presence["at"] < 120
    return {"state": _presence["state"] if fresh else "idle", "look": look()}


def _pt(pt: str, en: str) -> str:
    """A spoken line: Portuguese when ULTRON_REPLY_LANGUAGE asks for it."""
    lang = os.environ.get("ULTRON_REPLY_LANGUAGE", "").lower()
    return pt if "portuguese" in lang else en


def run(name: str, args: dict[str, Any], said: str) -> str:
    on = args.get("on") is not False
    set_look("humanoid" if on else "orb")
    return _pt("Mudando para a minha forma humanoide.", "Switching to my humanoid form.") if on else _pt("Voltando para a esfera.", "Back to the orb.")
