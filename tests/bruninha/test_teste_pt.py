"""Roda o tests/teste_pt.py (regras em português) num processo à parte, também sem rede."""

from __future__ import annotations

import subprocess
import sys
from pathlib import Path

AQUI = Path(__file__).parent
_Popen = subprocess.Popen  # guardado antes da trava: este é o único processo permitido
TRAVA = (
    "import sys, runpy; sys.path.insert(0, sys.argv[1]); import rede_proibida as r; r.instalar();"
    "\ntry: runpy.run_path(sys.argv[1] + '/../teste_pt.py', run_name='__main__')"
    "\nfinally: assert not r.TENTATIVAS, r.TENTATIVAS"
)


def test_regras_em_portugues(monkeypatch):
    monkeypatch.setattr(subprocess, "Popen", _Popen)
    r = subprocess.run(
        [sys.executable, "-X", "utf8", "-c", TRAVA, str(AQUI)], capture_output=True, text=True,
        encoding="utf-8", timeout=60,
    )
    assert r.returncode == 0, r.stdout[-3000:] + r.stderr[-3000:]
