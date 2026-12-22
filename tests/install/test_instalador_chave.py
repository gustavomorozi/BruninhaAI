"""install.ps1: a chave salva do Home Assistant nunca vai a um endereço novo."""

import os
import shutil
import subprocess
from pathlib import Path

import pytest

INSTALADOR = Path(__file__).resolve().parents[2] / "install.ps1"
VELHA, NOVA = "chave-velha-inventada", "chave-nova-inventada"
pytestmark = pytest.mark.skipif(shutil.which("powershell") is None, reason="precisa do Windows PowerShell")


def _simula(tmp_path, url, chave=""):
    """Simulação de verdade (-DryRun) sobre um arquivo inventado: nada é gravado nem instalado."""
    arquivo = tmp_path / "cloud-keys.env"
    arquivo.write_text(f"HOME_ASSISTANT_URL=http://casa.exemplo:8123\nHOME_ASSISTANT_TOKEN={VELHA}\n", "utf-8")
    # um perfil inventado: o instalador consulta a pasta do menu Iniciar
    (tmp_path / "AppData/Roaming/Microsoft/Windows/Start Menu/Programs").mkdir(parents=True, exist_ok=True)
    ambiente = os.environ | {"USERPROFILE": str(tmp_path), "OPENJARVIS_HOME": str(tmp_path), "HOME_ASSISTANT_TOKEN": chave}
    r = subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(INSTALADOR),
         "-NonInteractive", "-DryRun", "-HomeAssistantUrl", url],
        env=ambiente, capture_output=True, timeout=60, stdin=subprocess.DEVNULL,
    )
    saida = (r.stdout + r.stderr).decode("utf-8", "replace")
    assert r.returncode == 0, saida
    assert VELHA not in saida and NOVA not in saida
    return saida


@pytest.mark.parametrize("url", ["http://nova.exemplo:8123", "https://casa.exemplo:8123", "http://casa.exemplo:81"])
def test_endereco_novo_apaga_a_chave_velha(tmp_path, url):
    assert "HOME_ASSISTANT_TOKEN = (apagado)" in _simula(tmp_path, url)
    assert "HOME_ASSISTANT_TOKEN = (apagado)" in _simula(tmp_path, url, VELHA)  # a velha, vinda do ambiente
    assert "HOME_ASSISTANT_TOKEN = (grav" in _simula(tmp_path, url, NOVA)


def test_mesmo_endereco_mantem_a_chave(tmp_path):
    assert "HOME_ASSISTANT_TOKEN =" not in _simula(tmp_path, "http://CASA.exemplo:8123/")
