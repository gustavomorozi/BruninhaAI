"""Diario da escuta: por que ela ouviu e nao respondeu. Fica so neste PC.

Uma linha por decisao, em escuta.log na pasta de configuracao. Conversa da casa que nao
era com ela entra sem o texto, so com o motivo; o texto so vem quando a fala foi logo
depois de uma resposta dela ou parece ter o nome. Portao nunca entra com texto.
"""

from __future__ import annotations

import json
import os
import re
import threading
import time
from typing import Any

from ultron.core.paths import get_config_dir

_LIMITE = 1_000_000  # passou disso, o atual vira escuta.antigo.log e outro comeca
_NUMEROS = ("falta_ms", "falou_ms", "palavras", "prazo_s")
_TRAVA = threading.Lock()


def ligado() -> bool:
    from ultron.server import brand

    return brand.setting("ASSISTANT_DEBUG_TRANSCRIPTS").lower() in ("1", "true", "sim", "on")


def _portao(texto: str) -> bool:
    from ultron.server import home_assistant_brain

    return home_assistant_brain._do_portao(texto)


def anota(dados: dict[str, Any]) -> bool:
    """Grava uma decisao da tela. Campos desconhecidos sao ignorados."""
    if not ligado():
        return False
    evento = re.sub(r"[^a-z_]", "", str(dados.get("evento", ""))[:30])
    if not evento:
        return False
    linha: dict[str, Any] = {"hora": time.strftime("%Y-%m-%d %H:%M:%S"), "evento": evento}
    if dados.get("motivo"):
        linha["motivo"] = str(dados["motivo"])[:80]
    for campo in _NUMEROS:
        if isinstance(dados.get(campo), (int, float)):
            linha[campo] = int(dados[campo])
    texto = str(dados.get("texto") or "")[:300]
    if texto:
        linha["texto"] = "(portao)" if _portao(texto) else texto
    arquivo = get_config_dir() / "escuta.log"
    try:
        with _TRAVA:
            arquivo.parent.mkdir(parents=True, exist_ok=True)
            if arquivo.exists() and arquivo.stat().st_size > _LIMITE:
                os.replace(arquivo, arquivo.with_name("escuta.antigo.log"))
            with arquivo.open("a", encoding="utf-8") as f:
                f.write(json.dumps(linha, ensure_ascii=False) + "\n")
    except OSError:
        return False
    return True
