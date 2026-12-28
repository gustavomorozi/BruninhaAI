"""O arquivo de configurações só é lido de novo quando muda: a bandeja pergunta muitas vezes por segundo."""

from __future__ import annotations

import os
import time
from pathlib import Path

from ultron.server import brand


def _grava(arq: Path, cor: str, idade: float) -> None:
    arq.write_text(f"ASSISTANT_COLOR={cor}\n", encoding="utf-8")
    os.utime(arq, (time.time() - idade,) * 2)


def test_le_uma_vez_e_percebe_a_mudanca(isolado, monkeypatch):
    lidas = []
    original = Path.read_text
    monkeypatch.setattr(Path, "read_text", lambda self, *a, **k: lidas.append(self.name) or original(self, *a, **k))
    arq = isolado / "cloud-keys.env"
    _grava(arq, "#111111", 60)
    assert {brand._from_file("ASSISTANT_COLOR") for _ in range(50)} == {"#111111"}
    assert lidas.count("cloud-keys.env") == 1
    _grava(arq, "#222222", 30)  # mesmo tamanho, outra hora
    assert brand._from_file("ASSISTANT_COLOR") == "#222222"
    arq.unlink()
    assert brand._from_file("ASSISTANT_COLOR") == ""


def test_recem_gravado_nao_fica_na_memoria(isolado):
    arq = isolado / "cloud-keys.env"
    agora = time.time()
    for cor in ("#111111", "#222222"):  # duas gravações no mesmo instante do relógio
        arq.write_text(f"ASSISTANT_COLOR={cor}\n", encoding="utf-8")
        os.utime(arq, (agora, agora))
        assert brand._from_file("ASSISTANT_COLOR") == cor
