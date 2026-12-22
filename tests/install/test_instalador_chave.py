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


def _roda(tmp_path, *args, **extra):
    (tmp_path / "AppData/Roaming/Microsoft/Windows/Start Menu/Programs").mkdir(parents=True, exist_ok=True)
    ambiente = os.environ | {"USERPROFILE": str(tmp_path), "OPENJARVIS_HOME": str(tmp_path), "HOME_ASSISTANT_TOKEN": ""} | extra
    r = subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(INSTALADOR), *args],
        env=ambiente, capture_output=True, timeout=60, stdin=subprocess.DEVNULL,
    )
    return r.returncode, (r.stdout + r.stderr).decode("utf-8", "replace")


def test_levar_para_outro_pc_nao_leva_chaves(tmp_path):
    velho, novo, arquivo = tmp_path / "velho", tmp_path / "novo", tmp_path / "ajustes.json"
    velho.mkdir(), novo.mkdir()
    (velho / "cloud-keys.env").write_text(
        f"ASSISTANT_NAME=Luna\nHOME_ASSISTANT_URL=http://casa.exemplo:8123\nHOME_ASSISTANT_TOKEN={VELHA}\nGEMINI_API_KEY={NOVA}\nULTRON_PROVIDER=gemini\n", "utf-8")
    (velho / "scripts_temporarios.json").write_text('{"scripts": {"cinema": {"nome": "cinema", "passos": ["liga a TV"]}}}', "utf-8")
    codigo, saida = _roda(velho, "-ExportTo", str(arquivo))
    assert codigo == 0, saida
    levado = arquivo.read_text("utf-8")
    assert VELHA not in levado and NOVA not in levado and "Luna" in levado and "liga a TV" in levado
    assert _roda(velho, "-ExportTo", str(arquivo))[0] != 0  # nunca escreve por cima
    codigo, saida = _roda(novo, "-NonInteractive", "-DryRun", "-ImportFrom", str(arquivo))
    assert codigo == 0, saida
    assert "ASSISTANT_NAME = Luna" in saida and "ULTRON_PROVIDER = gemini" in saida and "scripts_temporarios.json vem" in saida
    assert not (novo / "cloud-keys.env").exists() and not (novo / "scripts_temporarios.json").exists()


def test_provedor_e_skills_sem_mostrar_a_chave(tmp_path):
    base = ("-NonInteractive", "-DryRun", "-Provider", "claude")
    codigo, saida = _roda(tmp_path, *base, "-SkillsSource", "https://github.com/dono/skills", ANTHROPIC_API_KEY=NOVA)
    assert codigo == 0, saida
    assert "ANTHROPIC_API_KEY = (grav" in saida and NOVA not in saida and "skills = https://github.com/dono/skills" in saida
    assert _roda(tmp_path, *base, "-SkillsSource", "http://outro.exemplo/x")[0] != 0


def test_instalador_da_internet_e_valido_e_sem_acentos():
    web = INSTALADOR.with_name("instalar-web.ps1")
    web.read_bytes().decode("ascii")
    for f in (web, INSTALADOR):
        r = subprocess.run(
            ["powershell", "-NoProfile", "-Command", "$e=$null;[void][Management.Automation.Language.Parser]::ParseFile($env:ALVO,[ref]$null,[ref]$e);$e.Count"],
            env=os.environ | {"ALVO": str(f)}, capture_output=True, timeout=60,
        )
        assert r.stdout.strip() == b"0", f.name
